package org.pecha.app.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat

/**
 * The app's language as a BCP 47 tag (`bo`, `zh-Hans`). Text helpers read it
 * to pick fonts and Tibetan line heights. `ProvideL10n` sets it from the
 * app language; outside it (previews) the theme uses the phone's locale.
 */
val LocalWbLanguage = staticCompositionLocalOf<String?> { null }

/**
 * WeBuddhist theme: Material 3 colours and type in the right fonts for
 * [languageTag], plus [WbColors] for colours Material has no role for.
 * Flutter: `AppTheme.lightTheme` / `darkTheme`.
 */
@Composable
fun WeBuddhistTheme(
    themeMode: ThemeMode = ThemeMode.System,
    languageTag: String? = LocalWbLanguage.current ?: ConfigurationCompat.getLocales(LocalConfiguration.current)[0]?.toLanguageTag(),
    content: @Composable () -> Unit,
) {
    val dark = themeMode.isDark(isSystemInDarkTheme())
    val typography = remember(languageTag) { wbTypography(languageTag) }
    CompositionLocalProvider(
        LocalWbColors provides if (dark) WbColors.Dark else WbColors.Light,
        LocalWbLanguage provides languageTag,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = typography,
            content = content,
        )
    }
}
