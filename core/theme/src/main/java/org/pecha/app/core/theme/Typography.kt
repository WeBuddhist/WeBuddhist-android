package org.pecha.app.core.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Text sizes and Tibetan line metrics, ported from Flutter
 * `lib/core/theme/font_config.dart` (`AppFontConfig`).
 */
object WbText {
    val caption = 12.sp
    val label = 14.sp
    val body = 16.sp
    val bodyLarge = 18.sp
    val title = 20.sp
    val titleLarge = 22.sp
    val content = 20.sp
    val contentLarge = 22.sp
    val display = 24.sp

    /**
     * Tibetan line heights, as multiples of the font size. With the rewritten
     * font metrics, 1.9 encloses vowel signs over a superscript and ordinary
     * stacks; compact (1.5) is for single-line labels and titles that may
     * clip slightly. See Flutter `lib/core/theme/FONT_SYSTEM_GUIDE.md`.
     */
    const val TIBETAN_UI_LINE_HEIGHT = 1.9f
    const val TIBETAN_COMPACT_LINE_HEIGHT = 1.5f
    const val TIBETAN_CONTENT_LINE_HEIGHT = 1.9f

    /** Line height for content text in [languageCode] (Flutter `getLineHeight`). */
    fun lineHeight(languageCode: String?, compact: Boolean = false): Float = when {
        !isTibetanLanguage(languageCode) -> 1.5f
        compact -> TIBETAN_COMPACT_LINE_HEIGHT
        else -> TIBETAN_CONTENT_LINE_HEIGHT
    }

    /**
     * Compose's equivalent of Flutter's `TextLeadingDistribution.even`: the
     * extra line height is split equally above and below the font's box, and
     * the first and last lines keep theirs.
     */
    val evenLeading = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None,
    )

    /** Lets the font's own ascent and descent size the line, not Android's padding. */
    internal val noFontPadding = PlatformTextStyle(includeFontPadding = false)
}

/**
 * [this] with Tibetan line metrics when [languageCode] is Tibetan, else
 * unchanged. Flutter `AppFontConfig.applyTibetanMetrics`.
 */
fun TextStyle.withTibetanMetrics(languageCode: String?, compact: Boolean = false): TextStyle {
    if (!isTibetanLanguage(languageCode)) return this
    return merge(
        TextStyle(
            lineHeight = (if (compact) WbText.TIBETAN_COMPACT_LINE_HEIGHT else WbText.TIBETAN_UI_LINE_HEIGHT).em,
            lineHeightStyle = WbText.evenLeading,
            platformStyle = WbText.noFontPadding,
        ),
    )
}

/**
 * [this] in the content font for [languageCode], and [text] when known so
 * Simplified Chinese gets its own font. Flutter `getContentTextStyle`.
 */
fun TextStyle.inContentFont(languageCode: String?, text: String? = null): TextStyle =
    copy(fontFamily = WbFonts.family(languageCode, FontType.Content, text))

/**
 * The Material type scale in the system font for [localeTag], as Flutter's
 * `AppTheme` builds its text theme. Compose's default sizes and line heights
 * are the Material 3 ones Flutter uses too. For Tibetan (`bo`) every style
 * also gets the UI line height with even leading, as Flutter's
 * `applyTibetanTextTheme` does.
 */
fun wbTypography(localeTag: String?): Typography {
    val family = WbFonts.family(localeTag, FontType.System)
    val tibetan = localeTag?.substringBefore('-')?.lowercase() == TIBETAN_LANGUAGE_CODE
    fun TextStyle.adapt(): TextStyle {
        val styled = copy(fontFamily = family, platformStyle = WbText.noFontPadding)
        return if (tibetan) styled.withTibetanMetrics(TIBETAN_LANGUAGE_CODE) else styled
    }
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.adapt(),
        displayMedium = base.displayMedium.adapt(),
        displaySmall = base.displaySmall.adapt(),
        headlineLarge = base.headlineLarge.adapt(),
        headlineMedium = base.headlineMedium.adapt(),
        headlineSmall = base.headlineSmall.adapt(),
        titleLarge = base.titleLarge.adapt(),
        titleMedium = base.titleMedium.adapt(),
        titleSmall = base.titleSmall.adapt(),
        bodyLarge = base.bodyLarge.adapt(),
        bodyMedium = base.bodyMedium.adapt(),
        bodySmall = base.bodySmall.adapt(),
        labelLarge = base.labelLarge.adapt(),
        labelMedium = base.labelMedium.adapt(),
        labelSmall = base.labelSmall.adapt(),
    )
}
