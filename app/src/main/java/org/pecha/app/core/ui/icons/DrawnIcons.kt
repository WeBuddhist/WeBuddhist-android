package org.pecha.app.core.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Tab icons Phosphor does not ship, drawn on Phosphor's 256-unit grid
 * (Regular at a 16 stroke, and Fill) so they sit beside its glyphs. Ported
 * path for path from Flutter `core/widgets/meditation_icon.dart` and
 * `reels_icon.dart`.
 */

/** The Practice tab's meditation figure. [fill] for a selected tab. */
@Composable
fun MeditationIcon(fill: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current) {
    Canvas(modifier.size(size)) { onGrid { if (fill) meditationFill(tint) else meditationRegular(tint) } }
}

/** The Learn tab's reels icon: a rounded frame with a play triangle. */
@Composable
fun ReelsIcon(fill: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current) {
    // Its own layer, so the Fill's cut-out clears only the icon.
    Canvas(modifier.size(size).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        onGrid { if (fill) reelsFill(tint) else reelsRegular(tint) }
    }
}

private inline fun DrawScope.onGrid(draw: DrawScope.() -> Unit) {
    withTransform({ scale(size.width / 256f, size.height / 256f, pivot = Offset.Zero) }) { draw() }
}

private val regularStroke = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun svg(d: String, fillType: PathFillType = PathFillType.NonZero): Path =
    PathParser().parsePathString(d).toPath().apply { this.fillType = fillType }

// Torso and arms, down to the hands resting on the knees; then the crossed legs.
private val meditationBody = svg(
    "M102 130 C100 149 96 161 80 174 C68 184 55 190 50 180 C45 169 62 159 73 146 C84 133 81 119 94 106 " +
        "C109 92 147 92 162 106 C175 119 172 133 183 146 C194 159 211 169 206 180 C201 190 188 184 176 174 C160 161 156 149 154 130",
)
private val meditationLegs = svg(
    "M80 174 C99 176 113 186 128 196 M176 174 C153 175 130 195 108 209 C85 224 59 225 48 210 C40 199 45 189 53 184 " +
        "M115 205 C137 219 165 225 189 221 C210 217 216 200 203 184",
)

// The silhouette with the arm and leg lines cut out (even-odd). Flutter's
// arcToPoint(radius: 6) is clockwise: SVG sweep flag 1.
private val meditationSilhouette = svg(
    "M128 91 C93 91 78 102 70 125 C64 144 50 152 37 165 C27 175 30 188 43 193 C29 208 40 230 62 236 " +
        "C83 242 109 233 125 223 C150 238 179 243 201 235 C223 227 229 207 213 193 C226 188 229 175 219 165 " +
        "C206 152 192 144 186 125 C178 102 163 91 128 91 Z " +
        "M88 128 A6 6 0 0 1 100 128 C99 151 85 171 66 184 A6 6 0 0 1 59 174 C76 162 87 146 88 128 Z " +
        "M156 128 A6 6 0 0 1 168 128 C169 146 180 162 197 174 A6 6 0 0 1 190 184 C171 171 157 151 156 128 Z " +
        "M55 194 C77 184 99 193 120 207 L110 215 C91 201 74 198 60 205 A6 6 0 0 1 55 194 Z " +
        "M198 194 A6 6 0 0 1 201 205 C179 197 151 210 132 224 A6 6 0 0 1 125 214 C148 197 176 185 198 194 Z",
    PathFillType.EvenOdd,
)

private fun DrawScope.meditationRegular(color: Color) {
    drawCircle(color, radius = 30f, center = Offset(128f, 49f), style = regularStroke)
    drawPath(meditationBody, color, style = regularStroke)
    drawPath(meditationLegs, color, style = regularStroke)
}

private fun DrawScope.meditationFill(color: Color) {
    drawCircle(color, radius = 39f, center = Offset(128f, 47f))
    drawPath(meditationSilhouette, color)
}

private fun play(width: Float, height: Float): Path {
    val left = 128f - width / 3f
    return Path().apply {
        moveTo(left, 128f - height / 2f)
        lineTo(left, 128f + height / 2f)
        lineTo(left + width, 128f)
        close()
    }
}

private val reelsPlayRegular = play(60f, 70f)
private val reelsPlayFill = play(50f, 58f)

private fun DrawScope.reelsRegular(color: Color) {
    drawRoundRect(color, topLeft = Offset(56f, 40f), size = Size(144f, 176f), cornerRadius = CornerRadius(44f), style = regularStroke)
    drawPath(reelsPlayRegular, color, style = regularStroke)
}

private fun DrawScope.reelsFill(color: Color) {
    // The outer edge matches the outline's, so the selected icon is not smaller.
    drawRoundRect(color, topLeft = Offset(48f, 32f), size = Size(160f, 192f), cornerRadius = CornerRadius(52f))
    // The triangle's corners are rounded by stroking the hole as well.
    drawPath(reelsPlayFill, Color.Black, blendMode = BlendMode.Clear)
    drawPath(reelsPlayFill, Color.Black, style = Stroke(width = 12f, join = StrokeJoin.Round), blendMode = BlendMode.Clear)
}
