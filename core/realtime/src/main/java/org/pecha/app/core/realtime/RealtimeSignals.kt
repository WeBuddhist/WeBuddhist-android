package org.pecha.app.core.realtime

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * A Firestore document read as a signal: fields are server timestamps that
 * say when something changed, never what. Timestamps arrive as
 * [java.time.Instant]. Ported from Flutter `lib/core/realtime/realtime_signals.dart`.
 */
data class SignalSnapshot(val exists: Boolean, val fields: Map<String, Any?> = emptyMap()) {
    operator fun get(field: String): Any? = fields[field]
}

/** One watched field that moved between two snapshots of the same document. */
data class SignalChange(val path: String, val field: String, val previous: Any?, val current: Any?) {
    override fun toString() = "SignalChange($path.$field: $previous -> $current)"
}

/** Why a signal document could not be read. */
sealed class SignalException(message: String) : Exception(message) {
    abstract val path: String
}

/**
 * Firestore refused the read: not a member of the room, or a space whose
 * access flag has not been written yet.
 */
class SignalPermissionDenied(override val path: String) : SignalException("SignalPermissionDenied($path)")

class SignalFailure(override val path: String, val code: String, detail: String? = null) :
    SignalException("SignalFailure($path, $code${detail?.let { ": $it" } ?: ""})")

/** Live document reads, with Firestore kept behind this seam so the rest of the app, and every test, never imports it. */
fun interface RealtimeSignals {
    /** A snapshot now and on every change, until collection stops. Fails with a [SignalException]. */
    fun watchDoc(path: String): Flow<SignalSnapshot>
}

/**
 * Whether Firebase Auth holds the backend user's session. Firestore refuses
 * every read before that. Bound by `:feature:auth` from its live-updates
 * session (Flutter `firebaseSignedInProvider`).
 */
interface RealtimeSession {
    val signedIn: StateFlow<Boolean>
}

/** Document paths the backend writes signals to. Nothing can be listed, so every listener names its document. */
object SignalPaths {
    fun chatRoom(roomId: String) = "chat_rooms/$roomId"

    fun group(groupId: String) = "groups/$groupId"

    fun groupPost(groupId: String, postId: String) = "groups/$groupId/posts/$postId"

    const val FEATURED_EVENTS = "app/events"
}

object SignalFields {
    const val MESSAGES_CHANGED_AT = "messages_changed_at"
    const val REACTIONS_CHANGED_AT = "reactions_changed_at"
    const val PRAYERS_CHANGED_AT = "prayers_changed_at"
    const val CLOSED_AT = "closed_at"
    const val POSTS_CHANGED_AT = "posts_changed_at"
    const val EVENTS_CHANGED_AT = "events_changed_at"
    const val COMMENTS_CHANGED_AT = "comments_changed_at"
    const val FEATURED_CHANGED_AT = "featured_changed_at"
}
