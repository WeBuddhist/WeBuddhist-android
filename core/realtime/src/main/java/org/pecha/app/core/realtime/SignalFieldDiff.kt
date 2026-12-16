package org.pecha.app.core.realtime

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emitAll

/**
 * Turns a run of snapshots into the watched fields that moved. The first
 * snapshot is the current state, not a change, so it only sets the baseline.
 * Ported from Flutter `signal_field_diff.dart`.
 */
class SignalFieldDiff(private val fields: Set<String>) {
    private var baseline: Map<String, Any?>? = null

    val hasBaseline get() = baseline != null

    fun update(path: String, snapshot: SignalSnapshot): List<SignalChange> {
        val current = fields.associateWith { snapshot[it] }
        val previous = baseline
        baseline = current
        if (previous == null) return emptyList()
        return fields.filter { previous[it] != current[it] }
            .map { SignalChange(path, it, previous[it], current[it]) }
    }
}

/** Watches [path] and emits one [SignalChange] per watched field that moved. Errors pass through. */
fun RealtimeSignals.watchFieldChanges(path: String, fields: Set<String>): Flow<SignalChange> = flow {
    val diff = SignalFieldDiff(fields)
    watchDoc(path).collect { snapshot -> diff.update(path, snapshot).forEach { emit(it) } }
}

/**
 * Reopens [open] after a [SignalPermissionDenied], up to [attempts] times,
 * [delayMillis] apart. A chat room's reader document is written after the
 * join commits, so a listener started straight after opening the room can be
 * refused for a moment. Other errors, and the last refusal, reach the
 * collector. Cancelling stops a pending retry.
 */
fun <T> retryPermissionDenied(attempts: Int = 5, delayMillis: Long = 2_000, open: () -> Flow<T>): Flow<T> =
    flow { emitAll(open()) }.retryWhen { cause, attempt ->
        (cause is SignalPermissionDenied && attempt < attempts).also { if (it) delay(delayMillis) }
    }
