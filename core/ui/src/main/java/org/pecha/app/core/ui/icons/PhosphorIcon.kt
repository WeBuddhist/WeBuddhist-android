package org.pecha.app.core.ui.icons

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.pecha.app.core.ui.R

/** A Phosphor glyph: its codepoint in the icon fonts. */
@JvmInline
value class PhIcon(val codepoint: Int)

/** The weights the Flutter app uses (it uses no thin, light or duotone). */
enum class PhWeight(internal val family: FontFamily) {
    Regular(FontFamily(Font(R.font.phosphor_regular))),
    Fill(FontFamily(Font(R.font.phosphor_fill))),
    Bold(FontFamily(Font(R.font.phosphor_bold))),
}

/**
 * Draws [icon] from the Phosphor icon fonts, as Flutter's `Icon(IconData)`
 * does: the same font files, so the same glyphs. The glyph fills a [size]
 * box whatever the phone's text size, like a Material `Icon`.
 *
 * [contentDescription] null marks it decorative.
 */
@Composable
fun PhosphorIcon(
    icon: PhIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    weight: PhWeight = PhWeight.Regular,
    size: Dp = 24.dp,
    tint: Color = LocalContentColor.current,
) {
    // Dp → sp without the text-size setting, so icons do not grow with it.
    val fontSize = (size.value / LocalDensity.current.fontScale).sp
    val semantics = if (contentDescription != null) {
        Modifier.semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    } else {
        Modifier
    }
    Box(modifier.then(semantics).size(size), contentAlignment = Alignment.Center) {
        BasicText(
            text = String(Character.toChars(icon.codepoint)),
            style = TextStyle(
                color = tint,
                fontFamily = weight.family,
                fontSize = fontSize,
                lineHeight = fontSize,
                textAlign = TextAlign.Center,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
            softWrap = false,
            maxLines = 1,
        )
    }
}
