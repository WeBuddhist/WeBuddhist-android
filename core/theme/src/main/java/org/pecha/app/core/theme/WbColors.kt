package org.pecha.app.core.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * WeBuddhist colours that have no Material 3 role, resolved for the current
 * light or dark theme. Read them as `MaterialTheme.wb.<name>`.
 *
 * Each pair is the one the Flutter screens pick between with
 * `isDark ? AppColors.xDark : AppColors.x`.
 */
@Immutable
data class WbColors(
    val isDark: Boolean,
    /** Page background: cream in light mode, black in dark mode. */
    val pageBackground: Color,
    val card: Color,
    val cardBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val inputFill: Color,
    val chipBackground: Color,
    val link: Color,
    val success: Color,
    val unreadBadge: Color,
    val planProgress: Color,
    val seekBubble: Color,
    val seekBubbleText: Color,
    val malaMantraBand: Color,
    val malaMantraAccent: Color,
    val chatOutgoingBubble: Color,
    val chatSenderColors: List<Color>,
    val eventInPersonChip: Color,
    val eventOnlineChip: Color,
    val liveSegmentHighlight: Color,
    val readerYigchung: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
) {
    /** The colour for a group chat sender, stable for the same [senderKey]. */
    fun chatSenderColor(senderKey: String): Color =
        chatSenderColors[Math.floorMod(senderKey.hashCode(), chatSenderColors.size)]

    companion object {
        val Light = WbColors(
            isDark = false,
            pageBackground = AppColors.surfaceLight,
            card = AppColors.surfaceWhite,
            cardBorder = AppColors.greyLight,
            textPrimary = AppColors.textPrimary,
            textSecondary = AppColors.textSecondary,
            inputFill = AppColors.primarySurface,
            chipBackground = AppColors.primaryContainer,
            link = AppColors.blue,
            success = AppColors.success,
            unreadBadge = AppColors.unreadBadge,
            planProgress = AppColors.planProgress,
            seekBubble = AppColors.seekBubble,
            seekBubbleText = AppColors.seekBubbleText,
            malaMantraBand = AppColors.malaMantraBand,
            malaMantraAccent = AppColors.malaMantraAccent,
            chatOutgoingBubble = AppColors.chatOutgoingBubble,
            chatSenderColors = AppColors.chatSenderColors,
            eventInPersonChip = AppColors.eventInPersonChip,
            eventOnlineChip = AppColors.eventOnlineChip,
            liveSegmentHighlight = AppColors.liveSegmentHighlight,
            readerYigchung = AppColors.readerYigchung,
            shimmerBase = AppColors.shimmerBase,
            shimmerHighlight = AppColors.shimmerHighlight,
        )

        val Dark = WbColors(
            isDark = true,
            pageBackground = AppColors.backgroundDark,
            card = AppColors.cardDark,
            cardBorder = AppColors.cardBorderDark,
            textPrimary = AppColors.textPrimaryDark,
            textSecondary = AppColors.textSubtleDark,
            inputFill = AppColors.surfaceVariantDark,
            chipBackground = AppColors.surfaceVariantDark,
            link = AppColors.blueDark,
            success = AppColors.successDark,
            unreadBadge = AppColors.unreadBadgeDark,
            planProgress = AppColors.planProgress,
            seekBubble = AppColors.seekBubbleDark,
            seekBubbleText = AppColors.seekBubbleTextDark,
            malaMantraBand = AppColors.malaMantraBandDark,
            malaMantraAccent = AppColors.malaMantraAccentDark,
            chatOutgoingBubble = AppColors.chatOutgoingBubbleDark,
            chatSenderColors = AppColors.chatSenderColorsDark,
            eventInPersonChip = AppColors.eventInPersonChipDark,
            eventOnlineChip = AppColors.eventOnlineChipDark,
            liveSegmentHighlight = AppColors.liveSegmentHighlightDark,
            readerYigchung = AppColors.readerYigchungDark,
            shimmerBase = AppColors.shimmerBaseDark,
            shimmerHighlight = AppColors.shimmerHighlightDark,
        )
    }
}

internal val LocalWbColors = staticCompositionLocalOf { WbColors.Light }

/** WeBuddhist colours for the current theme. */
val MaterialTheme.wb: WbColors
    @Composable
    @ReadOnlyComposable
    get() = LocalWbColors.current
