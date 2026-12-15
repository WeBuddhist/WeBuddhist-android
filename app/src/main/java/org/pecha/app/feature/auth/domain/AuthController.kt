package org.pecha.app.feature.auth.domain

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.pecha.app.core.auth.AuthPrefs
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome

/** Work a feature must do while the session still works, before it ends: send what is pending, unregister push. */
fun interface SignOutHook {
    /** [accountDeleted]: the account is gone, so there is nothing to send; clear what belongs to it. */
    suspend fun beforeSignOut(accountDeleted: Boolean)
}

/** Says when the device comes back online. */
fun interface Connectivity {
    /** Emits each time the device goes from offline to online. */
    fun backOnline(): Flow<Unit>
}

/** Deletes the signed-in account on the backend (`DELETE /users/info`); throws on failure. */
fun interface AccountDeleter {
    suspend fun delete()
}

/**
 * Who is using the app at launch, and the sign-out paths. Ported from the
 * restore, reconnect, logout and delete parts of Flutter `AuthNotifier`.
 *
 * [restore] decides the launch state in Flutter's order:
 * 1. Move the Flutter session over ([AuthService.initialize]). Before the
 *    fresh-install check, since that reads `first_launch`, which the move
 *    copies (Flutter checks it first; it had nothing to move).
 * 2. Android fresh install (no `first_launch`): clear any leftover session.
 * 3. A stored guest account: renewed from the device key, as the backend
 *    asks; one it no longer knows goes on as a local guest; offline or slow,
 *    the stored one is kept.
 * 4. A stored account: its token is renewed if need be. Only a session that
 *    is *permanently* gone falls through to the guest check; offline it is
 *    kept and renews on the next request.
 * 5. Otherwise a local guest, or signed out.
 *
 * [ready] turns true once, when the launch state is known: the splash waits
 * for it. Going back online re-runs the restore for anyone not signed in,
 * in case the launch could not read a stored session.
 */
class AuthController(
    private val auth: AuthService,
    private val prefs: AuthPrefs,
    private val deleter: AccountDeleter,
    private val hooks: Set<SignOutHook>,
    private val connectivity: Connectivity,
    private val liveUpdates: LiveUpdatesSession?,
    private val scope: CoroutineScope,
    private val stepBudgetMillis: Long = 10_000,
    private val hookBudgetMillis: Long = 5_000,
) {
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    val state: StateFlow<SessionState> get() = auth.state

    private val restoreLock = Mutex()

    /** Restores the session, then follows connectivity and feeds the live-updates session. Call once, at app start. */
    fun start() {
        scope.launch {
            restore()
            liveUpdates?.let { live -> auth.state.collect { live.onAuthChanged(it.isAccountSession()) } }
        }
        scope.launch { connectivity.backOnline().collect { reconcileOnReconnect() } }
    }

    /** On return to the foreground. */
    fun resume() {
        liveUpdates?.resume()
    }

    /** Shared, so a launch and a reconnect restore never interleave. */
    suspend fun restore() {
        if (restoreLock.isLocked) {
            restoreLock.withLock { } // wait for the one running
            return
        }
        restoreLock.withLock { runRestore() }
    }

    private suspend fun runRestore() {
        try {
            auth.initialize()
            if (io { prefs.boolean(AuthPrefs.FIRST_LAUNCH) } == null) {
                // Auto Backup is off, so a reinstall is a clean slate; this clears
                // anything left by a misconfigured backup.
                auth.localLogout()
                io { prefs.putBoolean(AuthPrefs.FIRST_LAUNCH, true) }
                Log.i(TAG, "Fresh install; cleared any residual session")
            }
            val hasCredentials = auth.hasValidCredentials()
            when {
                hasCredentials && auth.isGuestAccount() -> restoreGuestAccount()
                hasCredentials -> restoreAccount()
                else -> checkGuestMode()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Restore failed; falling back to the guest check", e)
            runCatching { checkGuestMode() }.onFailure { auth.publish(SessionState.SignedOut) }
        } finally {
            // Never leave the splash up.
            if (auth.state.value == SessionState.Loading) auth.publish(SessionState.SignedOut)
            _ready.value = true
        }
    }

    private suspend fun restoreAccount() {
        val credentials = try {
            auth.getCredentials()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (AuthService.isSessionPermanentlyLost(e)) {
                Log.i(TAG, "Stored session permanently invalid; checking guest mode")
                checkGuestMode()
            } else {
                Log.w(TAG, "Could not renew the session at launch (offline?); keeping it")
                auth.publish(SessionState.SignedIn(io { prefs.currentUserId }))
            }
            return
        }
        val userId = auth.localUserIdFor(credentials.accessToken)
        if (userId != null) io { prefs.currentUserId = userId }
        auth.publish(SessionState.SignedIn(userId ?: io { prefs.currentUserId }))
    }

    private suspend fun restoreGuestAccount() {
        val renewed = try {
            withTimeoutOrNull(stepBudgetMillis) { auth.renewGuestSession() ?: GONE } ?: KEPT
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            KEPT // offline, or the backend is unwell: the stored token still names the guest
        }
        if (renewed === GONE) {
            Log.i(TAG, "The backend no longer knows this guest")
            auth.endGuestAccount()
            return
        }
        val token = runCatching { auth.getCredentials().accessToken }.getOrNull()
        val userId = token?.let { auth.localUserIdFor(it) }
        if (userId != null) io { prefs.currentUserId = userId }
        auth.publish(SessionState.GuestAccount(userId ?: io { prefs.currentUserId }))
    }

    private suspend fun checkGuestMode() {
        auth.publish(if (auth.isGuestMode()) SessionState.LocalGuest else SessionState.SignedOut)
    }

    private suspend fun reconcileOnReconnect() {
        if (!_ready.value) return
        if (auth.state.value is SessionState.SignedIn) return // a dead session shows up as a 401 on the next request
        Log.i(TAG, "Back online; re-running the restore")
        runCatching { restore() }.onFailure { if (it is CancellationException) throw it }
    }

    /** Runs every [SignOutHook] while the token still works, then ends the session on this device. */
    suspend fun logout(accountDeleted: Boolean = false) {
        for (hook in hooks) {
            try {
                withTimeoutOrNull(hookBudgetMillis) { hook.beforeSignOut(accountDeleted) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "A sign-out step failed (ignored): ${e.javaClass.simpleName}")
            }
        }
        auth.localLogout()
    }

    /** Deletes the account for good, then signs out. The failure is for the screen to put into words. */
    suspend fun deleteAccount(): Outcome<Unit> {
        val result = outcome("deleteAccount") { deleter.delete() }
        if (result is Outcome.Success) logout(accountDeleted = true)
        return result
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val TAG = "AuthController"
        val GONE = Any()
        val KEPT = Any()
    }
}

/** Has backend tokens: an account or a guest account (a local guest has none). */
fun SessionState.isAccountSession() = this is SessionState.SignedIn || this is SessionState.GuestAccount
