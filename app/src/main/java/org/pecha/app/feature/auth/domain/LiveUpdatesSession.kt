package org.pecha.app.feature.auth.domain

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Firebase Auth as the live-updates session sees it. */
interface FirebaseAuthGateway {
    val currentUid: String?

    /** The signed-in Firebase uid, or null, on every change. */
    val uidChanges: Flow<String?>

    /** Returns the uid signed in. */
    suspend fun signInWithCustomToken(token: String): String

    suspend fun signOut()
}

data class CustomToken(val token: String, val uid: String)

/** The backend's Firebase custom token for the signed-in user. */
fun interface CustomTokenSource {
    /** Throws [LiveUpdatesDisabled] when the backend has Firebase off (503); any other failure is retried. */
    suspend fun fetch(): CustomToken
}

class LiveUpdatesDisabled : Exception("Firebase not configured on this backend")

data class LiveUpdatesState(
    val signedIn: Boolean = false,
    /** The backend answered 503: Firebase is off there until the next sign-in. */
    val disabled: Boolean = false,
    val uid: String? = null,
)

/** Exponential backoff from 2 s, capped at 60 s. */
fun liveUpdatesRetryDelayMillis(attempt: Int): Long = minOf(60, 2 shl (attempt - 1).coerceIn(0, 5)) * 1000L

/**
 * Keeps Firebase Auth signed in as the backend user for as long as the app
 * is, so Firestore change signals can be read. The SDK refreshes its own
 * session; the token endpoint is called only when there is no Firebase user.
 * Ported from Flutter `FirebaseSessionNotifier`.
 */
class LiveUpdatesSession(
    private val tokens: CustomTokenSource,
    private val gateway: FirebaseAuthGateway,
    private val scope: CoroutineScope,
    private val backoffMillis: (Int) -> Long = ::liveUpdatesRetryDelayMillis,
    private val maxAttempts: Int = 6,
) {
    private val _state = MutableStateFlow(LiveUpdatesState())
    val state: StateFlow<LiveUpdatesState> = _state.asStateFlow()

    private var retryJob: Job? = null
    private var attempt = 0
    private var wantSignedIn = false
    private var signingOut = false

    /** Bumped on every sign-in and sign-out; work begun in one session is dropped when it finishes in another. */
    private var session = 0
    private var signingInFor: Int? = null

    /** The Firebase user this session may use. Any other is a previous account's. */
    private var sessionUid: String? = null

    private val signingIn get() = signingInFor == session

    init {
        scope.launch { gateway.uidChanges.collect(::onFirebaseUser) }
    }

    /** Call on the main thread whenever who is signed in may have changed (not while startup is loading). */
    fun onAuthChanged(loggedIn: Boolean) {
        if (loggedIn == wantSignedIn) {
            // Opening signed out: a Firebase user kept from an earlier launch
            // belongs to whoever left, and must not carry into the next sign-in.
            if (!loggedIn && session == 0) {
                session++
                if (gateway.currentUid != null) scope.launch { signOut() }
            }
            return
        }
        wantSignedIn = loggedIn
        val firstSession = session == 0
        session++
        retryJob?.cancel()
        attempt = 0
        if (loggedIn) {
            _state.value = _state.value.copy(disabled = false)
            // Only a user kept from an earlier launch is trusted; after a sign-out
            // here, one left over belongs to the account that left.
            val leftover = gateway.currentUid
            if (firstSession && leftover != null) {
                sessionUid = leftover
                setSignedIn(true, leftover)
            } else {
                scope.launch { signIn() }
            }
        } else {
            sessionUid = null
            scope.launch { signOut() }
        }
    }

    /** Retries a sign-in that gave up, on return to the foreground. */
    fun resume() {
        val s = _state.value
        if (!wantSignedIn || s.signedIn || s.disabled || signingIn) return
        retryJob?.cancel()
        attempt = 0
        scope.launch { signIn() }
    }

    private suspend fun signIn() {
        if (signingIn || !wantSignedIn || _state.value.disabled) return
        val mine = session
        signingInFor = mine
        try {
            val token = try {
                tokens.fetch()
            } catch (e: LiveUpdatesDisabled) {
                if (mine == session) {
                    Log.i(TAG, "Firebase disabled on this backend; no live updates")
                    _state.value = _state.value.copy(disabled = true)
                }
                return
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (mine == session) scheduleRetry(e.javaClass.simpleName)
                return
            }
            if (mine != session) return
            try {
                val uid = gateway.signInWithCustomToken(token.token)
                if (mine != session) {
                    dropStaleUser(uid)
                    return
                }
                if (uid != token.uid) Log.w(TAG, "Firebase uid differs from the backend's")
                attempt = 0
                sessionUid = uid
                setSignedIn(true, uid)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (mine == session) scheduleRetry(e.javaClass.simpleName)
            }
        } finally {
            if (signingInFor == mine) signingInFor = null
        }
    }

    /** A sign-in for an ended session landed: sign it out unless a newer one replaced it or it is this session's own user. */
    private suspend fun dropStaleUser(uid: String) {
        if (gateway.currentUid != uid || uid == sessionUid) return
        runCatching { gateway.signOut() }.onFailure { Log.w(TAG, "Firebase sign-out of a stale user failed: $it") }
    }

    private fun scheduleRetry(reason: String) {
        attempt++
        if (attempt > maxAttempts) {
            Log.w(TAG, "Firebase sign-in gave up: $reason")
            return
        }
        retryJob?.cancel()
        val wait = backoffMillis(attempt)
        retryJob = scope.launch {
            delay(wait)
            signIn()
        }
    }

    /** Flips the flag first so listeners stop before Firestore refuses them. */
    private suspend fun signOut() {
        signingOut = true
        setSignedIn(false, null)
        try {
            gateway.signOut()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Firebase sign-out failed: $e")
        } finally {
            signingOut = false
        }
    }

    private fun onFirebaseUser(uid: String?) {
        if (uid == null) {
            if (_state.value.signedIn) setSignedIn(false, null)
            if (wantSignedIn && !signingOut && !signingIn) scope.launch { signIn() }
            return
        }
        if (wantSignedIn && !_state.value.signedIn && uid == sessionUid) setSignedIn(true, uid)
    }

    private fun setSignedIn(signedIn: Boolean, uid: String?) {
        val s = _state.value
        if (s.signedIn == signedIn && s.uid == uid) return
        _state.value = LiveUpdatesState(signedIn, s.disabled, uid)
    }

    private companion object {
        const val TAG = "LiveUpdates"
    }
}
