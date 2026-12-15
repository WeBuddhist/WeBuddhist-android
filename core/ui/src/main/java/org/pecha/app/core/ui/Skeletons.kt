package org.pecha.app.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import org.pecha.app.core.theme.wb

/*
 * Loading placeholders that shimmer, ported from Flutter's skeletonizer
 * skeletons (`core/widgets/skeletons`). A [SkeletonZone] runs one shimmer
 * that every [Bone] in it shares, so they move together.
 */

private val LocalShimmer = staticCompositionLocalOf<Brush?> { null }

/** Shares one shimmer with the [Bone]s in [content]. */
@Composable
fun SkeletonZone(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.wb
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer-x",
    )
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth.takeIf { it != Int.MAX_VALUE }?.toFloat() ?: 1000f
        val brush = Brush.linearGradient(
            colors = listOf(colors.shimmerBase, colors.shimmerHighlight, colors.shimmerBase),
            start = Offset(x * width - width / 2, 0f),
            end = Offset(x * width + width / 2, 0f),
        )
        CompositionLocalProvider(LocalShimmer provides brush) { content() }
    }
}

/** One placeholder shape. [width] null fills the width. Outside a [SkeletonZone] it is plain. */
@Composable
fun Bone(width: Dp?, height: Dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(4.dp)) =
    BoneFill((if (width == null) modifier.fillMaxWidth() else modifier.width(width)).height(height), shape)

/** A placeholder as large as [modifier] makes it (a cover, a card's background). */
@Composable
fun BoneFill(modifier: Modifier, shape: Shape = RectangleShape) {
    val brush = LocalShimmer.current
    val clipped = modifier.clip(shape)
    Box(if (brush != null) clipped.background(brush) else clipped.background(MaterialTheme.wb.shimmerBase))
}

/** A round placeholder. */
@Composable
fun BoneCircle(size: Dp, modifier: Modifier = Modifier) = Bone(size, size, modifier, CircleShape)

/** The plan list: a featured card, then as many rows as fill the screen. Flutter `PlanListSkeleton`. */
@Composable
fun PlanListSkeleton(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val rows = Skeletons.planListRows(maxWidth.value, maxHeight.value.takeIf { constraints.hasBoundedHeight })
        SkeletonZone {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Column(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.wb.card)) {
                    BoneFill(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp)) {
                        Bone(180.dp, 20.dp)
                        Spacer(Modifier.height(8.dp))
                        Bone(240.dp, 14.dp)
                        Spacer(Modifier.height(14.dp))
                        Bone(null, 46.dp, shape = RoundedCornerShape(12.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                repeat(rows) {
                    Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Bone(86.dp, 86.dp, shape = RoundedCornerShape(12.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Spacer(Modifier.height(4.dp))
                            Bone(160.dp, 18.dp)
                            Spacer(Modifier.height(8.dp))
                            Bone(200.dp, 14.dp)
                        }
                    }
                }
            }
        }
    }
}

/** The day carousel of a plan's preview or details. Flutter `DayCarouselSkeleton`. */
@Composable
fun DayCarouselSkeleton(modifier: Modifier = Modifier) {
    SkeletonZone(modifier.height(80.dp).padding(horizontal = 12.dp)) {
        Row {
            repeat(7) {
                Column(
                    Modifier.padding(horizontal = 4.dp).width(80.dp).height(80.dp)
                        .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.wb.card),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Bone(24.dp, 18.dp, shape = RoundedCornerShape(6.dp))
                    Spacer(Modifier.height(4.dp))
                    Bone(40.dp, 15.dp)
                }
            }
        }
    }
}

/** A day's activities. Flutter `DayContentSkeleton`. */
@Composable
fun DayContentSkeleton(modifier: Modifier = Modifier, itemCount: Int = 4) {
    SkeletonZone(modifier) {
        Column {
            repeat(itemCount) {
                Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    BoneCircle(24.dp)
                    Spacer(Modifier.width(10.dp))
                    Bone(null, 20.dp, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    BoneCircle(40.dp)
                }
            }
        }
    }
}

/** A plan preview's body: cover, day carousel, the day's activities. Flutter `PlanPreviewBodySkeleton`. */
@Composable
fun PlanPreviewBodySkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SkeletonZone(Modifier.padding(bottom = 16.dp)) { Bone(null, 200.dp, shape = RectangleShape) }
        DayCarouselSkeleton()
        Spacer(Modifier.height(16.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            SkeletonZone { Bone(120.dp, 20.dp) }
            Spacer(Modifier.height(12.dp))
            DayContentSkeleton()
        }
    }
}

/** The tag grid on Home: two columns of cards, as many as fill the screen. Flutter `TagGridSkeleton`. */
@Composable
fun TagGridSkeleton(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val count = Skeletons.tagGridCards(maxWidth.value, maxHeight.value)
        SkeletonZone(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (0 until count).chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { _ ->
                            Box(Modifier.weight(1f).aspectRatio(1.4f).clip(RoundedCornerShape(16.dp))) {
                                BoneFill(Modifier.fillMaxSize())
                                Box(Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
                                    Bone(80.dp, 16.dp)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** How many placeholders fill a screen, as Flutter counts them. Sizes in dp. */
object Skeletons {
    /** Plan list rows under the featured card: enough to fill [height], 3 to 8; 4 when the height is unbounded. */
    fun planListRows(width: Float, height: Float?): Int {
        if (height == null || !height.isFinite()) return 4
        val cardWidth = (width - 32).coerceAtLeast(0f)
        val featured = cardWidth / (16f / 9f) + (12 + 20 + 8 + 14 + 14 + 46 + 16)
        val available = height - featured - 16 - 24
        return ceil(available / (86 + 12.0)).toInt().coerceIn(3, 8)
    }

    /** Tag cards: two a row at 1.4 aspect, enough rows to fill [height], 4 to 10. */
    fun tagGridCards(width: Float, height: Float): Int {
        val cardWidth = (width - 32 - 8) / 2
        val rowHeight = cardWidth / 1.4f + 8
        val rows = ceil(height / rowHeight).toInt()
        return (rows * 2).coerceIn(4, 10)
    }
}
