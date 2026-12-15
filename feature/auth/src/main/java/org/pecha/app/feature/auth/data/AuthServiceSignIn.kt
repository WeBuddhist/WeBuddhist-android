package org.pecha.app.feature.auth.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.pecha.app.core.auth.AuthPrefs
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.PhoneResendToken
import org.pecha.app.core.auth.SignInHost
import org.pecha.app.feature.auth.domain.PhoneCodeStart
import org.pecha.app.feature.auth.domain.SignInBackend

/** [SignInBackend] over [AuthService]. */
class AuthServiceSignIn(
    private val auth: AuthService,
    private val prefs: AuthPrefs,
    private val scope: CoroutineScope,
) : SignInBackend {
    override suspend fun signInWithGoogle(host: SignInHost) {
        auth.loginWithGoogle(host)
    }

    override suspend fun requestPhoneCode(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken?): PhoneCodeStart =
        when (val start = auth.requestPhoneCode(host, phoneNumber, resendToken)) {
            is AuthService.PhoneLoginStart.SignedIn -> PhoneCodeStart.SignedIn
            is AuthService.PhoneLoginStart.CodeSent ->
                PhoneCodeStart.CodeSent(start.verificationId, start.resendToken, start.autoSignIn?.let { auto -> scope.async { auto.await() != null } })
        }

    override suspend fun verifyPhoneCode(verificationId: String, code: String) {
        auth.loginWithPhoneCode(verificationId, code)
    }

    override fun cancelPhoneSignIn() = auth.cancelPhoneSignIn()

    override suspend fun startGuestAccount(name: String?) {
        auth.loginAsGuest(name)
    }

    override suspend fun continueAsGuest() = auth.continueAsGuest()

    override suspend fun lastSignInMethod(): String? = withContext(Dispatchers.IO) { prefs.string(AuthPrefs.LAST_SIGN_IN_METHOD) }

    override fun takeGuestMergedIntoAccount() = auth.takeGuestMergedIntoAccount()
}
