package org.pecha.app.core.notifications.reminders

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.notifications.NotificationIdScheme
import org.pecha.app.core.notifications.NotificationToggles
import org.pecha.app.core.notifications.permission.NotificationStatus

/** Why a sync ran; for the log only, the work is the same (Flutter `SyncTrigger`). */
enum class SyncTrigger {
    COLD_START, APP_RESUME, ROUTINE_SAVED, BLOCK_DELETED,
    MASTER_TOGGLE, ROUTINE_TOGGLE, RECITATION_TOGGLE, PRACTICE_TOGGLE, TIMER_TOGGLE,
    PERMISSION_CHANGED, LOGGED_IN, LOGGED_OUT,
}

/**
 * The reminders the routine wants, given the toggles. Filled by the Practice
 * port, which owns the routine and the per-kind rules (Flutter
 * `computeForRecitationBlock` and the others); until then there is none.
 */
fun interface RoutineReminderSource {
    /**
     * Every reminder to have, already filtered by [toggles] (master is on when
     * this is asked). Null when the routine could not be read: unknown is not
     * empty, and an empty answer would cancel a schedule that is still right.
     */
    suspend fun reminders(toggles: NotificationToggles): List<Reminder>?
}

data class SyncReport(val scheduled: Int, val cancelled: Int, val skipped: Int, val ranFully: Boolean) {
    companion object {
        val NotRun = SyncReport(0, 0, 0, ranFully = false)
    }
}

/**
 * The single place that decides which reminders have alarms. Ported from
 * Flutter `NotificationSyncEngine`: read the session, the toggles, the OS
 * permission and the routine; work out the wanted set; cancel what is ours
 * and no longer wanted; set every wanted one again (replacing by id, so a
 * changed time or zone is picked up and a dropped alarm comes back).
 *
 * - While the session is still loading nothing is touched: the bootstrap
 *   syncs again once it settles.
 * - Signed out, a guest, master off or no OS permission: nothing is wanted,
 *   so everything of ours is cancelled.
 * - A routine that could not be read: nothing is touched.
 *
 * Syncs run one at a time. A trigger arriving while one is waiting to start
 * shares that one, since it will read the newest state anyway.
 */
class NotificationSyncEngine(
    private val session: StateFlow<SessionState>,
    private val toggles: Flow<NotificationToggles>,
    private val status: NotificationStatus,
    private val source: RoutineReminderSource,
    private val alarms: ReminderAlarms,
    private val scope: CoroutineScope,
    private val nonFatals: NonFatals = NonFatals.Log,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val running = Mutex()
    private val lock = Any()
    private var queued: CompletableDeferred<SyncReport>? = null

    suspend fun sync(trigger: SyncTrigger): SyncReport = request(trigger).await()

    /** Starts (or joins) a sync without waiting for it. */
    fun request(trigger: SyncTrigger): CompletableDeferred<SyncReport> = synchronized(lock) {
        queued?.let { return it }
        val result = CompletableDeferred<SyncReport>()
        queued = result
        scope.launch {
            running.withLock {
                // From here on a new trigger must queue a fresh pass: it may follow a change this one has not read.
                synchronized(lock) { if (queued === result) queued = null }
                try {
                    result.complete(withContext(io) { run(trigger) })
                } catch (e: CancellationException) {
                    result.cancel(e)
                    throw e
                } catch (e: Exception) {
                    nonFatals.record(e, "notifications: sync ${trigger.name}")
                    result.complete(SyncReport.NotRun)
                }
            }
        }
        result
    }

    private suspend fun run(trigger: SyncTrigger): SyncReport {
        val state = session.value
        if (state == SessionState.Loading) {
            Log.i(TAG, "$trigger: skipped, session loading")
            return SyncReport.NotRun
        }
        // Guests cannot have routines: for reminders a guest is signed out.
        val signedIn = state is SessionState.SignedIn
        val wanted = toggles.first()
        val osAllowed = status.notificationsEnabled()

        val desired: Map<Int, Reminder> = if (!signedIn || !wanted.master || !osAllowed) {
            emptyMap()
        } else {
            val reminders = source.reminders(wanted) ?: run {
                Log.w(TAG, "$trigger: skipped, routine unreadable")
                return SyncReport.NotRun
            }
            reminders.associateBy { it.id }
        }

        var cancelled = 0
        var scheduled = 0
        var skipped = 0
        for (id in alarms.scheduled().keys) {
            if (id == NotificationIdScheme.DIAGNOSTIC_TEST_ID || id in desired) continue
            if (!NotificationIdScheme.isOurs(id)) continue
            try {
                alarms.cancel(id)
                cancelled++
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "cancel $id failed: ${e.javaClass.simpleName}")
            }
        }
        for (reminder in desired.values) {
            if (!NotificationIdScheme.isRoutineDailyRepeat(reminder.id)) {
                Log.w(TAG, "not a daily-repeat id, skipped: ${reminder.id}")
                skipped++
                continue
            }
            try {
                alarms.schedule(reminder)
                scheduled++
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "schedule ${reminder.id} failed: ${e.javaClass.simpleName}")
                skipped++
            }
        }
        Log.i(TAG, "$trigger: scheduled=$scheduled cancelled=$cancelled skipped=$skipped")
        return SyncReport(scheduled, cancelled, skipped, ranFully = true)
    }

    private companion object {
        const val TAG = "NotificationSync"
    }
}
