package org.pecha.app.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.pecha.app.core.error.AppException
import org.pecha.app.core.error.Failure
import org.pecha.app.core.error.LoadErrorKind
import org.pecha.app.core.error.loadErrorKindOf
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.theme.WbButton
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon
import retrofit2.HttpException

/**
 * A failed load: an icon, a title and a message chosen by the cause (no
 * connection, the server, nothing there, …), never the error's own text,
 * and Try again when there is [onRetry]. Ported from Flutter
 * `ErrorStateWidget`.
 *
 * [customMessage] replaces the message; with it and no [customTitle] the
 * title is the plain "Error", since a title by cause could contradict it.
 */
@Composable
fun ErrorState(
    error: Any,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    customMessage: String? = null,
    customTitle: String? = null,
) {
    val strings = LocalWbStrings.current
    val kind = ErrorStates.kindOf(error)
    val message = customMessage ?: loadErrorKindText(strings, kind)
    val title = customTitle ?: (if (customMessage == null) loadErrorKindTitle(strings, kind) else null) ?: strings.error
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PhosphorIcon(Ph.warningCircle, contentDescription = null, size = 64.dp, tint = MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        if (onRetry != null) {
            Spacer(Modifier.height(24.dp))
            WbButton(onClick = onRetry) {
                PhosphorIcon(Ph.arrowClockwise, contentDescription = null, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(strings.tryAgain)
            }
        }
    }
}

object ErrorStates {
    /**
     * The cause of [error]. A typed error says it by its type. Many callers
     * keep only an error's text (a `String`, or a plain exception built from
     * a failure's message): that text is read for the fixed wording of a
     * failed connection, a 401, 403, 404 or 429. Any other text is the
     * server's or the app's fault, never the person's connection.
     */
    fun kindOf(error: Any): LoadErrorKind {
        if (error is AppException || error is Failure || error is HttpException) return loadErrorKindOf(error)
        val kind = if (error is String) null else loadErrorKindOf(error)
        // A socket or timeout error is typed too; only "server" may be a guess.
        if (kind != null && kind != LoadErrorKind.Server) return kind
        val text = error.toString().lowercase()
        return when {
            OFFLINE.any { it in text } -> LoadErrorKind.Connection
            "404" in text || "not found" in text -> LoadErrorKind.Missing
            "401" in text || "unauthorized" in text -> LoadErrorKind.SignedOut
            "403" in text || "forbidden" in text -> LoadErrorKind.Forbidden
            "429" in text || "too many requests" in text -> LoadErrorKind.RateLimited
            else -> LoadErrorKind.Server
        }
    }

    private val OFFLINE = listOf(
        "no internet", "network error", "network is unreachable", "socketexception",
        "failed host lookup", "connection error", "timeout", "timed out",
    )
}
