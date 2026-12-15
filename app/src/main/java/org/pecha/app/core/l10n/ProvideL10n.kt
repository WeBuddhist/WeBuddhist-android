package org.pecha.app.core.l10n

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import org.pecha.app.core.theme.LocalWbLanguage

/** The UI strings in the app language: `LocalWbStrings.current.sign_in`. */
val LocalWbStrings = staticCompositionLocalOf<WbStrings> { error("No WbStrings: wrap the screen in ProvideL10n") }

/**
 * Puts [language] and its [strings] under [content]: the strings, the
 * language the theme picks fonts and Tibetan line heights by, and a
 * configuration in that language so Material's own text (date pickers,
 * accessibility labels) follows the app, not the phone. Android has no `bo`
 * resources, so those show in English there, as Flutter's
 * `MaterialLocalizationsBo` does.
 */
@Composable
fun ProvideL10n(language: String, strings: WbStrings, content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val localized = remember(configuration, language) {
        Configuration(configuration).apply { setLocale(AppLanguages.locale(language)) }
    }
    // A wrapper, not createConfigurationContext, so code that walks the
    // context chain still finds the activity.
    val localizedContext = remember(context, localized) { LocalizedContext(context, localized) }
    CompositionLocalProvider(
        LocalConfiguration provides localized,
        LocalContext provides localizedContext,
        LocalWbStrings provides strings,
        LocalWbLanguage provides language,
        content = content,
    )
}

private class LocalizedContext(base: Context, configuration: Configuration) : ContextWrapper(base) {
    private val localizedResources: Resources = base.createConfigurationContext(configuration).resources

    override fun getResources(): Resources = localizedResources
}
