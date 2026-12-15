package org.pecha.app.feature.auth.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.auth.SignInHost
import org.pecha.app.core.l10n.WbStrings
import org.pecha.app.core.navigation.SignInPrompt
import org.pecha.app.feature.auth.domain.LoginFailureReason
import org.pecha.app.feature.auth.domain.SignInController
import org.pecha.app.feature.auth.domain.text

/** Where a sign-in started, as Flutter's `AuthSource`. */
enum class AuthSource { LoginPage, LoginDrawer }

/**
 * The sign-in sheets and screens that open over the whole app, and what they
 * need. One per activity, provided through [LocalSignInUi]; drawn by
 * [SignInOverlays].
 *
 * - [showLoginDrawer]: Flutter `LoginDrawer.show`, the sheet a guest gets
 *   when something needs an account.
 * - [openPhoneLogin]: Flutter `PhoneLoginScreen.open`, pushed above
 *   everything, the drawer included.
 * - The guest-name sheet, from [continueAsGuest].
 */
@Stable
class SignInUi(
    val controller: SignInController,
    val session: StateFlow<SessionState>,
    val host: SignInHost,
    val snackbar: SnackbarHostState,
    /**
     * Where sign-ins run: the app's screen, not the button that started
     * one. A running sign-in swaps the login page's buttons for a spinner,
     * which would cancel a sign-in started in the buttons' own scope.
     */
    val scope: CoroutineScope,
) : SignInPrompt {
    /** What asked for the drawer, while it is open. */
    var drawerFeature: String? by mutableStateOf(null)
        private set

    var phoneSource: AuthSource? by mutableStateOf(null)
        private set

    /** The guest-name sheet, while open. */
    var guestName: GuestNameRequest? by mutableStateOf(null)
        private set

    override fun showLoginDrawer(feature: String) {
        drawerFeature = feature
    }

    fun closeLoginDrawer() {
        drawerFeature = null
    }

    fun openPhoneLogin(source: AuthSource) {
        phoneSource = source
    }

    fun closePhoneLogin() {
        phoneSource = null
    }

    fun closeGuestName() {
        guestName = null
    }

    /**
     * Continues as a guest with an account (Flutter `continueAsGuestAccount`).
     * This device's guest comes back without a question when it has one;
     * otherwise the name sheet asks for a name, which makes one.
     *
     * [fallBackToLocalGuest]: when the account cannot be had (offline, too
     * many guests from this network, a server error), go on as a guest
     * without one, as the login page always let people. Closing the name
     * sheet still stays put. Returns true once signed in.
     */
    suspend fun continueAsGuest(source: AuthSource, strings: () -> WbStrings, fallBackToLocalGuest: Boolean = false): Boolean {
        val failure = controller.startGuestAccount() ?: return true
        // The drawer was closed meanwhile: nothing more is asked.
        if (source == AuthSource.LoginDrawer && drawerFeature == null) return false
        if (failure == LoginFailureReason.GuestNameRequired) {
            guestName = GuestNameRequest(source, fallBackToLocalGuest)
            return false
        }
        if (fallBackToLocalGuest && failure != LoginFailureReason.Cancelled) {
            controller.continueAsGuest()
            return true
        }
        failure.text(strings())?.let { snackbar.showSnackbar(it) }
        return false
    }

    /** The name sheet's Continue. Null once signed in, else the error to show under the field. */
    suspend fun submitGuestName(request: GuestNameRequest, name: String): LoginFailureReason? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return LoginFailureReason.GuestNameRequired
        val failure = controller.startGuestAccount(trimmed)
        if (failure == null) {
            guestName = null
            if (request.source == AuthSource.LoginDrawer) closeLoginDrawer()
            return null
        }
        if (request.fallBackToLocalGuest && failure != LoginFailureReason.GuestNameRequired) {
            // Closed first: becoming a guest moves the login page away.
            guestName = null
            controller.continueAsGuest()
            return null
        }
        return failure
    }
}

/** Asked for a guest's name, from [source]. */
data class GuestNameRequest(val source: AuthSource, val fallBackToLocalGuest: Boolean)

val LocalSignInUi = staticCompositionLocalOf<SignInUi> { error("No SignInUi: the app's NavHost provides it") }

/** A full account (Flutter `hasFullAccount`): a guest account is not one. */
fun SessionState.isFullAccount() = this is SessionState.SignedIn
