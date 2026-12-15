package org.pecha.app.feature.auth.domain

import org.pecha.app.core.auth.AuthException
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.l10n.WbStrings

/** Why a sign-in step failed, as the screens put it to the person. Flutter `LoginFailureReason`. */
enum class LoginFailureReason {
    /** The person closed the sign-in sheet. Nothing to show. */
    Cancelled,
    InvalidPhoneNumber,
    InvalidCode,

    /** The SMS code is too old; a new one has to be sent. */
    CodeExpired,
    TooManyRequests,
    Network,

    /** The provider has not verified this account's email address. */
    EmailNotVerified,

    /** Sign-in is not set up in this build. */
    NotConfigured,

    /** Continuing as a guest: this device has no guest yet, so it needs a name. */
    GuestNameRequired,

    /** Continuing as a guest: too many guests were made from this network lately. */
    TooManyGuestSignups,
    Unknown,
    ;

    companion object {
        /**
         * The reason for what a sign-in threw. Flutter `loginFailureReasonFor`:
         * [AuthException.code] is one of [AuthService]'s codes, a Firebase
         * Authentication error code, or `http_<status>` from the exchange.
         */
        fun of(error: Throwable): LoginFailureReason = when ((error as? AuthException)?.code) {
            AuthService.CANCELLED -> Cancelled
            "invalid-phone-number", "missing-phone-number" -> InvalidPhoneNumber
            "invalid-verification-code", "missing-verification-code" -> InvalidCode
            "session-expired", "code-expired", "invalid-verification-id" -> CodeExpired
            "too-many-requests", "quota-exceeded" -> TooManyRequests
            AuthService.NETWORK, "network-request-failed" -> Network
            // The exchange answers 403 only for an email the provider has not verified.
            "http_403" -> EmailNotVerified
            AuthService.GUEST_NAME_REQUIRED_CODE -> GuestNameRequired
            AuthService.TOO_MANY_GUEST_SIGNUPS_CODE -> TooManyGuestSignups
            "not-configured" -> NotConfigured
            else -> Unknown
        }
    }
}

/** What to tell the person, or null when there is nothing to say (they cancelled). Flutter `loginFailureText`. */
fun LoginFailureReason.text(s: WbStrings): String? = when (this) {
    LoginFailureReason.Cancelled -> null
    LoginFailureReason.InvalidPhoneNumber -> s.login_error_invalid_phone
    LoginFailureReason.InvalidCode -> s.login_error_invalid_code
    LoginFailureReason.CodeExpired -> s.login_error_code_expired
    LoginFailureReason.TooManyRequests -> s.login_error_too_many_requests
    LoginFailureReason.Network -> s.login_error_network
    LoginFailureReason.EmailNotVerified -> s.login_error_email_not_verified
    LoginFailureReason.GuestNameRequired -> s.guest_name_required
    LoginFailureReason.TooManyGuestSignups -> s.login_error_guest_too_many
    LoginFailureReason.NotConfigured, LoginFailureReason.Unknown -> s.login_error_generic
}

/** The sign-in methods, as stored in `last_sign_in_method`. */
object SignInMethod {
    const val GOOGLE = AuthService.METHOD_GOOGLE
    const val PHONE = AuthService.METHOD_PHONE

    /** Whether the button for [method] is the one last used on this phone (Flutter `isLastUsedConnection`). */
    fun isLastUsed(lastUsed: String?, method: String) = lastUsed != null && lastUsed == method
}
