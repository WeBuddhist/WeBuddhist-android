package org.pecha.app.core.ui

import org.pecha.app.core.error.LoadErrorKind
import org.pecha.app.core.error.loadErrorKindOf
import org.pecha.app.core.l10n.WbStrings

/*
 * What a person reads when something fails (Flutter `user_error_text.dart`):
 * always the app's own translated text, chosen by the cause. Nothing from
 * the error itself (a status code, an exception name, the server's
 * sentence) is ever shown; that belongs in the log.
 */

/** The heading over a failed load of [kind]; null when nothing is there, for the caller's own "no content" heading. */
fun loadErrorKindTitle(strings: WbStrings, kind: LoadErrorKind): String? = when (kind) {
    LoadErrorKind.Connection -> strings.error_offline_title
    LoadErrorKind.Missing -> null
    LoadErrorKind.Server, LoadErrorKind.SignedOut, LoadErrorKind.Forbidden, LoadErrorKind.RateLimited -> strings.error_server_title
}

/** The message for a list, panel or page that failed to load with [kind]. */
fun loadErrorKindText(strings: WbStrings, kind: LoadErrorKind): String = when (kind) {
    LoadErrorKind.Connection -> strings.unableToLoad
    // A refused session or key is not something signing in fixes: the service's fault.
    LoadErrorKind.Server, LoadErrorKind.SignedOut -> strings.error_server_message
    LoadErrorKind.Missing -> strings.noContentAvailable
    LoadErrorKind.Forbidden -> strings.error_no_permission
    LoadErrorKind.RateLimited -> strings.error_too_many_requests
}

/** [loadErrorKindText] for anything thrown or returned as a failure. */
fun loadErrorText(strings: WbStrings, error: Any?): String = loadErrorKindText(strings, loadErrorKindOf(error))
