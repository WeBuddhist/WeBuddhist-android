package org.pecha.app.analytics

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.pecha.app.core.analytics.AnalyticsEvents
import org.pecha.app.core.analytics.AnalyticsProperties
import org.pecha.app.core.analytics.AnalyticsService
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.l10n.L10nController

/** What a session change does to analytics. */
sealed interface SessionAnalyticsAction {
    /** Tie later events to [userId]. Person properties go out only with a real [login], not a restored session. */
    data class Identify(val userId: String, val isGuest: Boolean, val login: Boolean) : SessionAnalyticsAction

    /** Signed out: forget the person. */
    data object Reset : SessionAnalyticsAction

    /** A guest without an account: every later event says so. */
    data object MarkGuest : SessionAnalyticsAction
}

/**
 * Ported from Flutter `AuthNotifier`'s `_identifyAuthenticatedUser`,
 * `_resetAnalyticsIdentity` and `_markGuestSession`, driven here by the
 * session state rather than by each auth flow.
 *
 * Android's session has no "this was a login" signal: a change from
 * [SessionState.Loading] is the launch restore; any other change into an
 * account is taken as a login. A restore re-run on reconnect after an
 * offline start therefore counts as one; it only re-sends person properties
 * and the set-once `first_app_version`, so nothing is overwritten.
 */
fun sessionAnalyticsActions(previous: SessionState?, next: SessionState): List<SessionAnalyticsAction> {
    val wasAccount = previous.isAccount()
    return when (next) {
        is SessionState.SignedIn, is SessionState.GuestAccount -> {
            val userId = next.userId() ?: return emptyList()
            if (previous != null && previous::class == next::class && previous.userId() == userId) return emptyList()
            val restore = previous == null || previous == SessionState.Loading
            val identify = SessionAnalyticsAction.Identify(userId, isGuest = next is SessionState.GuestAccount, login = !restore)
            // PostHog ignores identify with a new id once it has one: forget the old account first.
            val otherAccount = wasAccount && previous.userId() != null && previous.userId() != userId
            if (otherAccount) listOf(SessionAnalyticsAction.Reset, identify) else listOf(identify)
        }
        SessionState.LocalGuest -> buildList {
            if (wasAccount) add(SessionAnalyticsAction.Reset)
            if (previous != SessionState.LocalGuest) add(SessionAnalyticsAction.MarkGuest)
        }
        SessionState.SignedOut -> if (wasAccount) listOf(SessionAnalyticsAction.Reset) else emptyList()
        SessionState.Loading -> emptyList()
    }
}

private fun SessionState?.isAccount() = this is SessionState.SignedIn || this is SessionState.GuestAccount

private fun SessionState?.userId() = (this as? SessionState.SignedIn)?.userId ?: (this as? SessionState.GuestAccount)?.userId

/**
 * Keeps analytics in step with who is signed in and which language the app
 * shows: identify and reset, `is_guest` and `ui_language` on every event,
 * and `ui_language_changed` when the person changes it (Flutter
 * `ContentLanguageAnalytics`). There is no content-language setting on
 * Android yet, so `content_language` is not sent.
 */
@Singleton
class AnalyticsSession @Inject constructor(
    private val analytics: AnalyticsService,
    private val auth: AuthService,
    private val l10n: L10nController,
    @AppScope private val scope: CoroutineScope,
) {
    /** Call once, at app start. */
    fun start() {
        follow(auth.state)
        scope.launch {
            // The first launch after the update moves Flutter's language over:
            // read it after that, as MainActivity does.
            auth.initialize()
            l10n.ensureInitialized()
            var previous: String? = null
            l10n.language.collect { language ->
                analytics.setSuperProperties(mapOf(AnalyticsProperties.UI_LANGUAGE to language))
                // The first value is the saved language; later ones are real changes.
                if (previous != null && previous != language) {
                    analytics.track(
                        AnalyticsEvents.UI_LANGUAGE_CHANGED,
                        mapOf(
                            AnalyticsProperties.FROM to previous,
                            AnalyticsProperties.TO to language,
                            AnalyticsProperties.PERSON_SET to mapOf(AnalyticsProperties.UI_LANGUAGE to language),
                        ),
                    )
                }
                previous = language
            }
        }
    }

    private fun follow(state: StateFlow<SessionState>) = scope.launch {
        var previous: SessionState? = null
        // One coroutine, so an identify and the reset after it never swap places.
        state.collect { next ->
            for (action in sessionAnalyticsActions(previous, next)) apply(action)
            previous = next
        }
    }

    private suspend fun apply(action: SessionAnalyticsAction) {
        when (action) {
            is SessionAnalyticsAction.Identify -> {
                val guestFlag = mapOf(AnalyticsProperties.IS_GUEST to action.isGuest)
                // Person properties go out once, at login. A restored session already has
                // them, and re-sending makes the SDK emit `$set` every start.
                analytics.identify(
                    action.userId,
                    if (action.login) guestFlag + (AnalyticsProperties.UI_LANGUAGE to l10n.language.value) else null,
                )
                // Replaces the flag a guest session left on every event.
                analytics.setSuperProperties(guestFlag)
            }
            SessionAnalyticsAction.Reset -> analytics.reset()
            SessionAnalyticsAction.MarkGuest -> analytics.setSuperProperties(mapOf(AnalyticsProperties.IS_GUEST to true))
        }
    }
}
