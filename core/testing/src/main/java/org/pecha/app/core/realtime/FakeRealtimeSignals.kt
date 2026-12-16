package org.pecha.app.core.realtime

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow

/** In-memory stand-in for Firestore signal documents. Ported from Flutter `test/helpers/fake_realtime_signals.dart`. */
class FakeRealtimeSignals : RealtimeSignals {
    private val open = mutableMapOf<String, MutableList<Channel<Result<SignalSnapshot>>>>()
    private val denyRemaining = mutableMapOf<String, Int>()

    /** The next [n] subscriptions to [path] fail with [SignalPermissionDenied]. */
    fun permissionDeniedUntil(path: String, n: Int) {
        denyRemaining[path] = n
    }

    fun listeners(path: String): Int = synchronized(open) { open[path]?.size ?: 0 }

    val totalListeners: Int get() = synchronized(open) { open.values.sumOf { it.size } }

    fun emit(path: String, fields: Map<String, Any?>, exists: Boolean = true) =
        send(path, Result.success(SignalSnapshot(exists, fields)))

    fun fail(path: String, error: SignalException) = send(path, Result.failure(error))

    private fun send(path: String, item: Result<SignalSnapshot>) =
        synchronized(open) { open[path].orEmpty().toList() }.forEach { it.trySend(item) }

    override fun watchDoc(path: String): Flow<SignalSnapshot> = flow {
        val remaining = denyRemaining[path] ?: 0
        if (remaining > 0) {
            denyRemaining[path] = remaining - 1
            throw SignalPermissionDenied(path)
        }
        val channel = Channel<Result<SignalSnapshot>>(Channel.UNLIMITED)
        synchronized(open) { open.getOrPut(path) { mutableListOf() }.add(channel) }
        try {
            for (item in channel) emit(item.getOrThrow())
        } finally {
            synchronized(open) { open[path]?.remove(channel) }
        }
    }
}

/** A [RealtimeSession] the test flips by hand. */
class FakeRealtimeSession(signedIn: Boolean = true) : RealtimeSession {
    val flag = MutableStateFlow(signedIn)
    override val signedIn: StateFlow<Boolean> = flag
}
