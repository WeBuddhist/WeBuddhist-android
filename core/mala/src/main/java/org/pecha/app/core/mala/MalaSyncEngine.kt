package org.pecha.app.core.mala

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.error.UnknownFailure
import org.pecha.app.core.error.ValidationException

/** Why a sync ran; for logs and the sync-failed analytics event, as Flutter's names. */
enum class SyncReason(val wire: String) {
    LAUNCH("launch"),
    TAP("tap"),
    ROUND_COMPLETE("roundComplete"),
    DEBOUNCE("debounce"),
    BACKGROUND("background"),
    RECONNECT("reconnect"),
    SCREEN_LEAVE("screenLeave"),
    LOGOUT("logout"),
    GUEST_SIGN_IN("guestSignIn"),
}

/** A count the server just confirmed, so a screen can refetch its totals. */
sealed interface SyncedCount {
    data class Personal(val presetId: String) : SyncedCount

    data class Group(val groupAccumulatorId: String) : SyncedCount
}

/**
 * Sends mala counts in the background, for the whole app. Ported from
 * Flutter `MalaSyncManager` (WeBuddhist-app d3a07e671), which lives in its
 * presentation layer.
 *
 * Each count is sent as the absolute total, never a difference: sending the
 * same total twice changes nothing on the server, so any retry is safe, and
 * taking the larger of the two sides keeps a count from going down across
 * devices. Unsent rows are read from Room, so counts are sent even after the
 * mala screen is closed.
 *
 * One sync runs at a time. A trigger that fires during one only asks it to
 * sweep again when done. A failure keeps the rows unsent and tries again
 * after 2, 4, 8 … up to 60 seconds.
 *
 * The app calls [start] once and [onAppBackground] when it goes to the
 * background (step 12 wires both).
 */
class MalaSyncEngine(
    private val counts: MalaCountStore,
    private val remote: MalaRemote,
    private val currentUserId: () -> String?,
    private val scope: CoroutineScope,
    private val backOnline: Flow<Unit> = emptyFlow(),
    /** Once per outage, with the beads not yet sent (Flutter's `mala_sync_failed`). */
    private val onSyncFailed: (reason: SyncReason, pendingDelta: Int) -> Unit = { _, _ -> },
) {
    private val running = Mutex()

    /** A trigger fired while a sync ran: sweep again after it. Only read and written under [running] or right after it. */
    @Volatile private var sweepAgain = false

    private var debounce: Job? = null
    private var retry: Job? = null
    private var retryAttempt = 0
    private var started = false

    private val syncedEvents = MutableSharedFlow<SyncedCount>(extraBufferCapacity = 64)

    /** Each count the server confirmed. */
    val synced: SharedFlow<SyncedCount> = syncedEvents.asSharedFlow()

    private fun userId(): String? = currentUserId()?.ifEmpty { null }

    /** Sends whatever was left unsent, and again each time the device comes back online. */
    fun start() {
        if (started) return
        started = true
        scope.launch { backOnline.collect { flush(SyncReason.RECONNECT) } }
        scope.launch { flush(SyncReason.LAUNCH) }
    }

    /** After each tap: a finished round sends at once; otherwise after 5 quiet seconds. */
    fun onTap(roundComplete: Boolean) {
        debounce?.cancel()
        debounce = if (roundComplete) {
            scope.launch { flush(SyncReason.ROUND_COMPLETE) }
        } else {
            scope.launch {
                delay(DEBOUNCE_MS)
                flush(SyncReason.DEBOUNCE)
            }
        }
    }

    /** The app went to the background: send now, while the process is still running. */
    fun onAppBackground() {
        scope.launch { flush(SyncReason.BACKGROUND) }
    }

    /**
     * Sends every unsent count of the current account. Returns false when a
     * sync was already running, so this one only asked it to sweep again and
     * sent nothing itself. Signed out it sends nothing.
     */
    suspend fun flush(reason: SyncReason): Boolean {
        val userId = userId() ?: return true
        if (!running.tryLock()) {
            sweepAgain = true
            return false
        }
        cancelDebounce()
        try {
            sweepOrScheduleRetry(userId, reason)
        } finally {
            running.unlock()
        }
        if (sweepAgain) {
            sweepAgain = false
            scope.launch { flush(reason) } // taps that landed during this sync
        }
        return true
    }

    /**
     * Sends everything, after any sync already running: for a caller about to
     * lose the session (a guest signing in, a sign-out), which cannot leave
     * what that sync missed unsent. Taps that land while it sends only ask
     * for another sweep ([flush] returns false), so it sweeps again before
     * returning, while the session still works. Gives up after 30 seconds.
     */
    suspend fun flushAfterIdle(reason: SyncReason) {
        withTimeoutOrNull(IDLE_TIMEOUT_MS) {
            val userId = userId() ?: return@withTimeoutOrNull
            running.withLock {
                do {
                    sweepAgain = false
                    sweepOrScheduleRetry(userId, reason)
                } while (sweepAgain)
            }
        }
    }

    /** Sends, then waits for any sync running, so the caller can refetch the server's totals. Gives up after 30 seconds. */
    suspend fun flushAndSettle(reason: SyncReason) {
        flush(reason)
        withTimeoutOrNull(IDLE_TIMEOUT_MS) { running.withLock { } }
    }

    /**
     * Resets the count on [presetId]: what is unsent goes to the current
     * accumulator first, so the server keeps it in the lifetime total, then
     * the accumulator is deleted (the server keeps its history) and the row
     * goes back to zero. The next sync creates a new accumulator.
     */
    suspend fun resetAccumulator(presetId: String): Outcome<Unit> = exclusive("reset mala") { userId ->
        val before = counts.read(userId, presetId)
        if (before.isDirty) pushTotal(userId, presetId, before.total)
        counts.read(userId, presetId).accumulatorId?.ifEmpty { null }?.let { remote.deleteUserAccumulator(it) }
        counts.clearSession(userId, presetId)
    }

    /** Resets the user's count in a space accumulation, sending what is unsent first. The user stays joined. */
    suspend fun resetGroupAccumulator(groupAccumulatorId: String): Outcome<Unit> = exclusive("reset group mala") { userId ->
        val before = counts.readGroup(userId, groupAccumulatorId)
        if (before.isDirty) pushGroupTotal(userId, groupAccumulatorId, before.total)
        remote.deleteGroupAccumulator(groupAccumulatorId)
        counts.clearGroupSession(userId, groupAccumulatorId)
    }

    /**
     * Drops a pending timed send, as this sync covers it. Not when this sync
     * *is* that timed send: cancelling itself would stop it at its first
     * database call, and nothing would go out.
     */
    private suspend fun cancelDebounce() {
        val pending = debounce ?: return
        if (pending !== currentCoroutineContext()[Job]) pending.cancel()
    }

    /**
     * Runs [block] as the only sync, after the one running. Unlike [flush],
     * a trigger during it does not sweep again: the session was cleared, and
     * a tap that landed meanwhile creates a new accumulator on the next sync.
     */
    private suspend fun exclusive(what: String, block: suspend (userId: String) -> Unit): Outcome<Unit> {
        val userId = userId() ?: return Outcome.Error(AuthenticationFailure("Cannot $what while signed out"))
        if (withTimeoutOrNull(IDLE_TIMEOUT_MS) { running.lock() } == null) {
            return Outcome.Error(UnknownFailure("Timed out waiting for the mala sync before $what"))
        }
        cancelDebounce()
        return try {
            block(userId)
            Outcome.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to $what", e)
            Outcome.Error(ExceptionMapper.map(e, "Failed to $what"))
        } finally {
            sweepAgain = false
            running.unlock()
        }
    }

    /**
     * Under [running]. Sends each unsent count on its own: one the server
     * refuses for good ([isRefusedForGood]) is kept, since dropping it would
     * lose beads, and the rest still go; it is tried again on the next tap,
     * launch or reconnect, not on the quick retry, which would only ask
     * again for what the server refuses. A failure that may pass (offline,
     * the session, the server) stops the sweep and schedules the retry.
     * Flutter sent them all in one go, so the first refusal blocked them all.
     */
    private suspend fun sweepOrScheduleRetry(userId: String, reason: SyncReason) {
        try {
            for (presetId in counts.dirtyPresetIds(userId)) {
                sendUnlessRefused("mala count $presetId") {
                    val row = counts.read(userId, presetId)
                    if (row.isDirty) pushTotal(userId, presetId, row.total)
                }
            }
            for (id in counts.dirtyGroupIds(userId)) {
                sendUnlessRefused("space mala count $id") {
                    val row = counts.readGroup(userId, id)
                    if (row.isDirty) pushGroupTotal(userId, id, row.total)
                }
            }
            retryAttempt = 0
            retry?.cancel()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Mala sync failed (${reason.wire})", e)
            // Once per outage: retries stay quiet until a sync works again.
            if (retryAttempt == 0) onSyncFailed(reason, pendingDelta(userId))
            scheduleRetry()
        }
    }

    /** Runs [send]; a refusal for good is logged and swallowed, anything else is thrown. */
    private suspend fun sendUnlessRefused(what: String, send: suspend () -> Unit) {
        try {
            send()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isRefusedForGood(e)) throw e
            Log.w(TAG, "The server refuses the $what; kept for later: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun pushTotal(userId: String, presetId: String, sending: Int, recreated: Boolean = false) {
        val before = counts.read(userId, presetId)
        // The first time only: create the accumulator; it starts at 0 and the update below sends the total.
        val accumulatorId = before.accumulatorId ?: run {
            val created = remote.createUserAccumulator(presetId).accumulatorId?.ifEmpty { null }
                ?: throw ServerException("Creating the mala accumulator returned no id")
            counts.edit(userId, presetId) { it.copy(accumulatorId = created) }
            created
        }
        val answer = try {
            remote.updateUserAccumulator(accumulatorId, sending)
        } catch (e: NotFoundException) {
            // Deleted elsewhere (a reset on another device): as when the
            // seed finds none, everything counted here is unsent, and the
            // next accumulator gets it. Once, so a second 404 is a refusal.
            if (recreated || before.accumulatorId == null) throw e
            counts.edit(userId, presetId) { it.copy(accumulatorId = null, syncedTotal = 0) }
            return pushTotal(userId, presetId, counts.read(userId, presetId).total, recreated = true)
        }
        val confirmed = maxOf(answer.total, sending)
        val newlySynced = confirmed - before.syncedTotal
        // Re-read under the lock: taps may have landed during the request.
        counts.edit(userId, presetId) { now ->
            now.copy(
                total = maxOf(now.total, answer.total),
                syncedTotal = confirmed,
                totalCounted = if (newlySynced > 0) before.totalCounted + newlySynced else before.totalCounted,
                accumulatorId = answer.accumulatorId?.ifEmpty { null } ?: accumulatorId,
            )
        }
        syncedEvents.tryEmit(SyncedCount.Personal(presetId))
    }

    private suspend fun pushGroupTotal(userId: String, groupAccumulatorId: String, sending: Int) {
        remote.submitGroupCount(groupAccumulatorId, sending)
        counts.editGroup(userId, groupAccumulatorId) { now ->
            now.copy(total = maxOf(now.total, sending), syncedTotal = maxOf(now.syncedTotal, sending))
        }
        syncedEvents.tryEmit(SyncedCount.Group(groupAccumulatorId))
    }

    /** Beads not yet sent, across the account's personal and space counts. */
    private suspend fun pendingDelta(userId: String): Int =
        counts.dirtyPresetIds(userId).sumOf { counts.read(userId, it).let { row -> maxOf(0, row.total - row.syncedTotal) } } +
            counts.dirtyGroupIds(userId).sumOf { counts.readGroup(userId, it).let { row -> maxOf(0, row.total - row.syncedTotal) } }

    private fun scheduleRetry() {
        retry?.cancel()
        val seconds = minOf(MAX_BACKOFF_SECONDS, 1L shl minOf(retryAttempt + 1, 6))
        retryAttempt++
        retry = scope.launch {
            delay(seconds * 1000)
            flush(SyncReason.LAUNCH)
        }
    }

    companion object {
        /**
         * Asking again cannot help: the target is gone (404), the request is
         * invalid (400, 409, 422), or the user may not (403 with a token;
         * without one it is a session problem, which may pass).
         */
        fun isRefusedForGood(e: Exception) =
            e is NotFoundException || e is ValidationException || (e is AuthorizationException && e.sentWithBearer)

        const val DEBOUNCE_MS = 5_000L
        const val MAX_BACKOFF_SECONDS = 60L
        const val IDLE_TIMEOUT_MS = 30_000L
        private const val TAG = "MalaSyncEngine"
    }
}
