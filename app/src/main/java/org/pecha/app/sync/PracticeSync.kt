package org.pecha.app.sync

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps what the phone recorded offline moving to the server for the whole
 * app session, off the practice screens too. Flutter does this with the
 * `malaSyncManagerProvider`, `plansSyncBootstrapProvider`,
 * `homeSyncBootstrapProvider` and `timerSyncBootstrapProvider` kept alive in
 * `main.dart`.
 *
 * - Once [ready] says who is using the app, the mala sync starts and the
 *   queued plan actions, series enrolments and timer stops are sent: before
 *   that there is no user id, and a send would go out with nothing.
 *   Flutter only sent these queues on a reconnect; here they also go at
 *   launch, since the first launch fills them from Flutter's boxes, and a
 *   session spent online would otherwise leave them unsent.
 * - Each time the device is [backOnline], the queues are sent again. Each
 *   queue is sent on its own, so one failing does not hold up the others.
 *   (The mala sync follows connectivity itself.)
 * - [onAppBackground] sends the mala counts while the process still runs.
 * - [installGuestSignInHook] has the counts of a guest who signs in sent
 *   first, while the guest's session still works (Flutter
 *   `sendGuestDataBeforeSignIn`).
 */
class PracticeSync(
    private val ready: Flow<Boolean>,
    private val backOnline: Flow<Unit>,
    private val startMala: () -> Unit,
    private val malaToBackground: () -> Unit,
    private val queues: List<Pair<String, suspend () -> Unit>>,
    private val installGuestSignInHook: () -> Unit,
    private val scope: CoroutineScope,
) {
    private var started = false

    /** Call once, at app start. */
    fun start() {
        if (started) return
        started = true
        installGuestSignInHook()
        scope.launch {
            ready.first { it }
            startMala()
            sendQueues()
        }
        scope.launch { backOnline.collect { sendQueues() } }
    }

    private fun sendQueues() {
        for ((name, flush) in queues) scope.launch { send(name, flush) }
    }

    fun onAppBackground() = malaToBackground()

    private suspend fun send(name: String, flush: suspend () -> Unit) {
        try {
            flush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sending queued $name failed; kept for later: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "PracticeSync"
    }
}
