package org.pecha.app.core.analytics

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException

/**
 * Holds analytics calls back until the app has been shown to a person
 * (Flutter `foreground_gate.dart`).
 *
 * A push, a reminder alarm or a background job can start the process with no
 * screen. Calls made then wait here and go out in order when the UI first
 * opens; if it never does, they die with the process. Safe to call from any
 * thread.
 */
class ForegroundGate(private val maxPending: Int = 200) {
    private val lock = Any()
    private val pending = ArrayDeque<suspend () -> Unit>()
    private var opening = false

    @Volatile
    var isOpen = false
        private set

    val pendingCount: Int get() = synchronized(lock) { pending.size }

    /** Runs [call] now once open, otherwise queues it. Past [maxPending] the oldest call is dropped. */
    suspend fun run(call: suspend () -> Unit) {
        synchronized(lock) {
            if (!isOpen) {
                if (pending.size >= maxPending) pending.removeFirst()
                pending.addLast(call)
                return
            }
        }
        call()
    }

    /** Forgets queued calls, e.g. when the identity they belong to is reset. */
    fun discardPending() = synchronized(lock) { pending.clear() }

    /**
     * Sends queued calls in order, then lets later calls straight through.
     * Calls arriving while the queue drains join its end, so order holds.
     */
    suspend fun open() {
        synchronized(lock) {
            if (isOpen || opening) return
            opening = true
        }
        try {
            while (true) {
                val call = synchronized(lock) {
                    // Opened under the lock once the queue is empty, so no call can slip in between.
                    pending.removeFirstOrNull().also { if (it == null) isOpen = true }
                } ?: break
                try {
                    call()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Queued analytics call failed: ${e.javaClass.name}")
                }
            }
        } finally {
            synchronized(lock) { opening = false }
        }
    }

    private companion object {
        const val TAG = "ForegroundGate"
    }
}
