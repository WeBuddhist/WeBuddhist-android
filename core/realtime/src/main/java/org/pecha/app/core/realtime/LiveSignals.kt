package org.pecha.app.core.realtime

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * The signals a repository listens to, only while Firebase is signed in
 * ([RealtimeSession]); [signals] is null where Firebase did not start.
 * Ported from Flutter `listenSignal` and `liveSignalsProvider`.
 */
class LiveSignals(private val signals: RealtimeSignals?, private val session: RealtimeSession) {
    /**
     * The changes to [fields] on [path], for as long as the flow is collected.
     * Nothing comes until Firebase is signed in; a new sign-in starts a fresh
     * baseline. A refusal that outlives [permissionRetries], or any other
     * failure, is logged once and the flow goes quiet: the screen keeps
     * fetching as it does without signals. [coalesceMillis] folds a burst
     * into one change per field. [onReady] gets the first snapshot, which is
     * a baseline rather than a change.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun changes(
        path: String,
        fields: Set<String>,
        permissionRetries: Int = 0,
        coalesceMillis: Long = 0,
        onReady: ((SignalSnapshot) -> Unit)? = null,
    ): Flow<SignalChange> {
        val source = signals ?: return emptyFlow()
        return session.signedIn.flatMapLatest { signedIn ->
            if (signedIn) source.changesWhileSignedIn(path, fields, permissionRetries, coalesceMillis, onReady) else emptyFlow()
        }
    }

    private fun RealtimeSignals.changesWhileSignedIn(
        path: String,
        fields: Set<String>,
        permissionRetries: Int,
        coalesceMillis: Long,
        onReady: ((SignalSnapshot) -> Unit)?,
    ): Flow<SignalChange> = channelFlow {
        val diff = SignalFieldDiff(fields)
        val pending = LinkedHashMap<String, SignalChange>()
        // Guarded by `pending`: whether a flush is waiting or sending. A change
        // that lands while a flush sends is picked up by that flush's next round.
        var flushing = false
        retryPermissionDenied(attempts = permissionRetries) { watchDoc(path) }
            .catch { e -> if (e !is CancellationException) Log.d(TAG, "No live updates for $path: $e") }
            .collect { snapshot ->
                val first = !diff.hasBaseline
                val changes = diff.update(path, snapshot)
                if (first) onReady?.invoke(snapshot)
                for (change in changes) {
                    if (coalesceMillis <= 0) {
                        send(change)
                        continue
                    }
                    val startFlush = synchronized(pending) {
                        pending[change.field] = change
                        !flushing.also { flushing = true }
                    }
                    if (startFlush) {
                        launch {
                            while (true) {
                                delay(coalesceMillis)
                                val due = synchronized(pending) {
                                    pending.values.toList().also {
                                        pending.clear()
                                        if (it.isEmpty()) flushing = false
                                    }
                                }
                                if (due.isEmpty()) break
                                due.forEach { send(it) }
                            }
                        }
                    }
                }
            }
        // channelFlow finishes after a pending flush has delivered.
    }

    private companion object {
        const val TAG = "LiveSignals"
    }
}

/**
 * Listens to a changing set of documents for the same fields, in [scope]. A
 * document that refuses the read is dropped quietly: there is nothing to
 * hear there. Ported from Flutter `SignalSet`.
 */
class SignalSet(
    private val signals: RealtimeSignals,
    private val fields: Set<String>,
    private val scope: CoroutineScope,
    private val maxDocuments: Int = 100,
    private val onChange: (SignalChange) -> Unit,
) {
    private val jobs = LinkedHashMap<String, Job>()

    val size: Int get() = synchronized(jobs) { jobs.size }

    /** Follows [paths]: new ones are listened to, missing ones dropped. */
    fun sync(paths: Iterable<String>) = synchronized(jobs) {
        val wanted = paths.take(maxDocuments).toSet()
        jobs.keys.filter { it !in wanted }.forEach { jobs.remove(it)?.cancel() }
        for (path in wanted) {
            if (path in jobs) continue
            lateinit var job: Job
            job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    signals.watchFieldChanges(path, fields).collect { onChange(it) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    synchronized(jobs) { if (jobs[path] === job) jobs.remove(path) }
                }
            }
            jobs[path] = job
            job.start()
        }
    }

    fun dispose() = synchronized(jobs) {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
    }
}
