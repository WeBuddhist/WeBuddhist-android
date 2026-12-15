package org.pecha.app.core.navigation

/**
 * Who is using the app, as the guard needs it. Mirrors the fields of Flutter
 * `AuthState` that `RouteGuard` reads.
 */
data class GuardState(
    /** The session is not known yet: the splash stays. */
    val loading: Boolean,
    /** Signed in to a full account, or to a guest account (Flutter's `isLoggedIn && !isGuest`). */
    val loggedIn: Boolean,
    /** A guest account rather than a full one. It skips onboarding. */
    val guestAccount: Boolean,
    /** A guest without an account (guest mode only). */
    val guest: Boolean,
    /** Whether the account has been through onboarding; null when not known yet. */
    val onboarded: Boolean?,
)

/**
 * The route guard: where to send someone who is about to see [path], or
 * null to let them. Ported from Flutter `RouteGuard.redirect`, branch for
 * branch; [path] is a route pattern ([AppRoutes.Route.pattern]).
 *
 * [pending] is the route to resume after sign-in: [setPending] stores it
 * when a signed-out person is sent to login, and clears it when used.
 *
 * [spaceEntryLocation] is the event page of a space entry link waiting for
 * sign-in or setup (Flutter `pendingSpaceEntryProvider`, #1274), or null.
 *
 * Not ported yet: the launch splash hold, which comes with the splash intro.
 */
object RouteGuard {
    fun redirect(
        path: String,
        state: GuardState,
        pending: () -> String?,
        setPending: (String?) -> Unit,
        location: String = path,
        spaceEntryLocation: String? = null,
    ): String? {
        if (state.loading) return AppRoutes.SPLASH
        if (state.loggedIn && !state.guest) {
            // A space entry link still being set up: a new account skips
            // onboarding, so the event page stays open while the app joins
            // the space and event, and login or onboarding lead to it.
            if (spaceEntryLocation != null && path in leadsToSpaceEntry) {
                return if (path == AppRoutes.GROUP_EVENT) null else spaceEntryLocation
            }
            // Guests skip onboarding, with or without an account.
            return authenticated(path, if (state.guestAccount) true else state.onboarded, pending, setPending)
        }
        if (state.guest) return guest(path)
        // Signed out with a space entry link: the event page shows, with the
        // sign-in prompt over it, instead of the login page.
        if (spaceEntryLocation != null && path == AppRoutes.GROUP_EVENT) return null
        return unauthenticated(path, location, setPending)
    }

    /** Where a signed-in user with a space entry link being set up stays on, or is sent to, its event page. */
    private val leadsToSpaceEntry = setOf(AppRoutes.GROUP_EVENT, AppRoutes.LOGIN, AppRoutes.SPLASH, AppRoutes.ONBOARDING)

    private fun authenticated(path: String, onboarded: Boolean?, pending: () -> String?, setPending: (String?) -> Unit): String? {
        // Only a status that was fetched and says "not yet" forces onboarding;
        // unknown (offline, fetch failed) fails open until it is known.
        if (onboarded == false && path != AppRoutes.ONBOARDING && path != AppRoutes.LOGIN) return AppRoutes.ONBOARDING
        if (onboarded != false && path == AppRoutes.ONBOARDING) return AppRoutes.HOME
        if (path == AppRoutes.LOGIN || path == AppRoutes.SPLASH) {
            val resume = pending()
            setPending(null)
            return resume ?: AppRoutes.HOME
        }
        return null
    }

    private fun guest(path: String): String? {
        if (path == AppRoutes.ONBOARDING || path == AppRoutes.LOGIN || path == AppRoutes.SPLASH) return AppRoutes.HOME
        if (!AppRoutes.isGuestAccessible(path)) return AppRoutes.HOME
        return null
    }

    private fun unauthenticated(path: String, location: String, setPending: (String?) -> Unit): String? {
        if (AppRoutes.isPublic(path)) return if (path == AppRoutes.SPLASH) AppRoutes.LOGIN else null
        if (path != AppRoutes.LOGIN && path != AppRoutes.ONBOARDING && path != AppRoutes.SPLASH) setPending(location)
        return AppRoutes.LOGIN
    }
}
