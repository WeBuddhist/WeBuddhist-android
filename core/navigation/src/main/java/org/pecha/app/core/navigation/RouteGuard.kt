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
 * Not ported yet: the space-entry link branch (#1274), which comes with deep
 * links, and the launch splash hold, which comes with the splash intro.
 */
object RouteGuard {
    fun redirect(
        path: String,
        state: GuardState,
        pending: () -> String?,
        setPending: (String?) -> Unit,
        location: String = path,
    ): String? {
        if (state.loading) return AppRoutes.SPLASH
        if (state.loggedIn && !state.guest) {
            // Guests skip onboarding, with or without an account.
            return authenticated(path, if (state.guestAccount) true else state.onboarded, pending, setPending)
        }
        if (state.guest) return guest(path)
        return unauthenticated(path, location, setPending)
    }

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
