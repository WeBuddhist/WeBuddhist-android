package org.pecha.app.feature.auth.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.pecha.app.core.auth.PhoneResendToken
import org.pecha.app.core.auth.SignInHost

/** The sign-in calls the screens make, so [SignInController] can be tested without Firebase. */
interface SignInBackend {
    suspend fun signInWithGoogle(host: SignInHost)

    suspend fun requestPhoneCode(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken?): PhoneCodeStart

    suspend fun verifyPhoneCode(verificationId: String, code: String)

    fun cancelPhoneSignIn()

    suspend fun startGuestAccount(name: String?)

    suspend fun continueAsGuest()

    suspend fun lastSignInMethod(): String?

    /** Whether the last sign-in was a guest's into an account that already existed; true once. */
    fun takeGuestMergedIntoAccount(): Boolean
}

/** How a phone sign-in goes on once the number was sent. */
sealed interface PhoneCodeStart {
    /** A code went out. [autoSignIn] completes true when Android read the SMS and signed in by itself. */
    class CodeSent(val verificationId: String, val resendToken: PhoneResendToken?, val autoSignIn: Deferred<Boolean>?) : PhoneCodeStart

    /** Android verified the number without a code: signed in. */
    data object SignedIn : PhoneCodeStart
}

/**
 * The state the sign-in screens share: whether a sign-in is running, why the
 * last Google sign-in failed, and the method last used here. The sign-in
 * parts of Flutter `AuthNotifier` (`login`, `startGuestAccount`,
 * `requestPhoneCode`, `verifyPhoneCode`, `continueAsGuest`).
 *
 * Signing in changes the session, and the route guard moves the app along;
 * nothing here navigates.
 */
class SignInController(private val backend: SignInBackend, private val scope: CoroutineScope) {
    private val _signingIn = MutableStateFlow(false)

    /** A Google or guest sign-in is running: the login page and drawer show a spinner. */
    val signingIn: StateFlow<Boolean> = _signingIn.asStateFlow()

    private val _loginError = MutableStateFlow<LoginFailureReason?>(null)

    /** Why the last Google sign-in failed, shown above the buttons. */
    val loginError: StateFlow<LoginFailureReason?> = _loginError.asStateFlow()

    private val _lastSignInMethod = MutableStateFlow<String?>(null)

    /** `google` or `phone`, or null before the first sign-in on this phone. */
    val lastSignInMethod: StateFlow<String?> = _lastSignInMethod.asStateFlow()

    private val _guestMerged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** A guest signed in to an account that already existed: say that their activity was added to it. */
    val guestMerged: SharedFlow<Unit> = _guestMerged.asSharedFlow()

    /** Bumped by each sign-in, so a late answer to an older one leaves the state alone. */
    private var attempt = 0

    init {
        scope.launch { refreshLastUsed() }
    }

    suspend fun signInWithGoogle(host: SignInHost) {
        val mine = ++attempt
        _signingIn.value = true
        _loginError.value = null
        val failure = try {
            attemptStep { backend.signInWithGoogle(host) }
        } finally {
            // Also when cancelled: a spinner must never outlive its sign-in.
            if (mine == attempt) _signingIn.value = false
        }
        if (mine != attempt) return
        _loginError.value = failure?.takeUnless { it == LoginFailureReason.Cancelled }
        if (failure == null) signedIn()
    }

    /** Sends a code; a failure is the screen's to show. */
    suspend fun requestPhoneCode(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken? = null): Result<PhoneCodeStart> {
        val start = try {
            backend.requestPhoneCode(host, phoneNumber, resendToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(e)
        }
        when (start) {
            PhoneCodeStart.SignedIn -> signedIn()
            is PhoneCodeStart.CodeSent -> start.autoSignIn?.let { auto -> scope.launch { if (runCatching { auto.await() }.getOrDefault(false)) signedIn() } }
        }
        return Result.success(start)
    }

    /** Null once signed in. */
    suspend fun verifyPhoneCode(verificationId: String, code: String): LoginFailureReason? {
        ++attempt
        return attemptStep { backend.verifyPhoneCode(verificationId, code) }.also { if (it == null) signedIn() }
    }

    fun cancelPhoneSignIn() = backend.cancelPhoneSignIn()

    /** Signs this device's guest in, or makes one with [name]. Null once signed in. */
    suspend fun startGuestAccount(name: String? = null): LoginFailureReason? {
        val mine = ++attempt
        _signingIn.value = true
        try {
            return attemptStep { backend.startGuestAccount(name) }
        } finally {
            if (mine == attempt) _signingIn.value = false
        }
    }

    /** Goes on as a guest without an account. */
    suspend fun continueAsGuest() {
        ++attempt
        _signingIn.value = false
        backend.continueAsGuest()
    }

    private suspend fun signedIn() {
        refreshLastUsed()
        if (backend.takeGuestMergedIntoAccount()) _guestMerged.tryEmit(Unit)
    }

    private suspend fun refreshLastUsed() {
        _lastSignInMethod.value = runCatching { backend.lastSignInMethod() }.getOrNull()
    }

    /** Runs [block]: null when it finished, else why it failed. */
    private inline fun attemptStep(block: () -> Unit): LoginFailureReason? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LoginFailureReason.of(e)
    }
}
