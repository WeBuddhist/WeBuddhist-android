package org.pecha.app.core.auth

import kotlinx.coroutines.Deferred

/** What a Firebase sign-in proves to the backend: a fresh ID token, plus the name the provider shared (used only for a new account). */
data class FirebaseProof(val idToken: String, val firstName: String? = null, val lastName: String? = null) {
    override fun toString() = "FirebaseProof(…, $firstName, $lastName)"
}

/** A Firebase sign-in that did not produce a proof. */
class FirebaseSignInException(val code: String, message: String? = null) : Exception(message ?: code) {
    val isCancelled get() = code == CANCELLED

    companion object {
        /** The person closed the sheet. Not an error to show. */
        const val CANCELLED = "cancelled"

        /** Firebase is not set up in this build. */
        const val NOT_CONFIGURED = "not-configured"
    }
}

/** What sign-in screens hand down: the activity Credential Manager and phone verification need. Opaque here. */
interface SignInHost

/** Pass back to resend a code to the same number. */
class PhoneResendToken(val raw: Any)

/** How a phone verification started. */
sealed interface PhoneVerificationStart {
    /** An SMS went out; the person types the code in. */
    class CodeSent(
        val verificationId: String,
        val resendToken: PhoneResendToken?,
        /** Completes with the proof when Android reads the SMS itself; with null when the wait ran out. */
        val autoVerified: Deferred<FirebaseProof?>?,
    ) : PhoneVerificationStart

    /** Android verified the number without a code. */
    class AutoVerified(val proof: FirebaseProof) : PhoneVerificationStart
}

/**
 * Google and phone sign-in through Firebase Authentication (Apple is iOS
 * only). Firebase only proves who the person is: each method signs in, takes
 * the ID token and signs Firebase out again, since the backend's tokens are
 * the session and the app's Firebase user belongs to the live-updates
 * session. Ported from Flutter `FirebaseSignIn`.
 */
interface FirebaseSignIn {
    suspend fun signInWithGoogle(host: SignInHost): FirebaseProof

    /** Sends an SMS code to [phoneNumber] (E.164). */
    suspend fun verifyPhoneNumber(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken? = null): PhoneVerificationStart

    suspend fun signInWithSmsCode(verificationId: String, smsCode: String): FirebaseProof

    /** Forgets the Google account so the next sign-in asks which one to use. */
    suspend fun signOutProviders()

    /** For builds and tests without Firebase. */
    object Unavailable : FirebaseSignIn {
        private fun fail(): Nothing = throw FirebaseSignInException(FirebaseSignInException.NOT_CONFIGURED)

        override suspend fun signInWithGoogle(host: SignInHost) = fail()

        override suspend fun verifyPhoneNumber(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken?) = fail()

        override suspend fun signInWithSmsCode(verificationId: String, smsCode: String) = fail()

        override suspend fun signOutProviders() = Unit
    }
}

/** The first and last name a new account is created with. Ported from Flutter `AccountNames`. */
data class AccountNames(val first: String, val last: String) {
    companion object {
        /** What an account is called until its owner says otherwise. */
        val PLACEHOLDER = AccountNames("WeBuddhist", "User")

        /** Whatever is missing filled in: a single name stands for both, no name at all is the [PLACEHOLDER]. */
        fun complete(first: String?, last: String?): AccountNames {
            val given = tidy(first)
            val family = tidy(last)
            if (given == null && family == null) return PLACEHOLDER
            return AccountNames(given ?: family!!, family ?: given!!)
        }

        /** "Pema Lhamo Dolkar" is first "Pema", last "Lhamo Dolkar". Null when there is nothing to go on. */
        fun fromDisplayName(displayName: String?): AccountNames? {
            val name = tidy(displayName) ?: return null
            val space = name.indexOf(' ')
            return if (space == -1) complete(name, null) else complete(name.substring(0, space), name.substring(space + 1))
        }

        fun isPlaceholder(first: String?, last: String?) = tidy(first) == PLACEHOLDER.first && tidy(last) == PLACEHOLDER.last

        private fun tidy(value: String?): String? = value?.trim()?.replace(Regex("\\s+"), " ")?.ifEmpty { null }
    }
}

/** "Tenzin Dolma Lhamo" is first "Tenzin", last "Dolma Lhamo". */
fun splitDisplayName(displayName: String?): Pair<String?, String?> {
    val name = displayName?.trim().orEmpty()
    if (name.isEmpty()) return null to null
    val space = name.indexOfFirst { it.isWhitespace() }
    if (space == -1) return name to null
    return name.substring(0, space) to name.substring(space + 1).trim().ifEmpty { null }
}
