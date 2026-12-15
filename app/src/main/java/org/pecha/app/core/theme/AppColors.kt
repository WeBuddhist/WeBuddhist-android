package org.pecha.app.core.theme

import androidx.compose.ui.graphics.Color

/**
 * The raw WeBuddhist palette, ported value for value from the Flutter app's
 * `lib/core/theme/app_colors.dart` with the same names.
 *
 * Screens should not pick from here by checking dark mode: use
 * `MaterialTheme.colorScheme` for Material roles and `MaterialTheme.wb`
 * ([WbColors]) for everything else.
 *
 * Figma file 0TE5qdViUvrisFZfNqODpX (WeBuddhist-App), design system Monlam
 * Colors, primary Temple Red #E94043 (Brand Guidelines v1.0).
 */
object AppColors {
    // ============ Primary (Temple Red) ============
    val primary = Color(0xFFE94043)
    val primaryLight = Color(0xFFED6669) // 20% white
    val primaryDark = Color(0xFFAF3032) // 25% black
    val primaryDarkest = Color(0xFF872527) // 42% black
    val primaryContainer = Color(0xFFFDECEC) // 90% white
    val primarySurface = Color(0xFFFEF5F6) // 95% white

    /** Unread count pill and dot for chats: logo red in both themes. */
    val unreadBadge = primary
    val unreadBadgeDark = primary

    // ============ Legacy gold (AI + onboarding only) ============
    val accentGold = Color(0xFFDEAD2D)
    val accentGoldDark = Color(0xFFB3861C)
    val accentGoldDarkest = Color(0xFF805700)
    val accentGoldContainer = Color(0xFFFAE6E6)
    val accentGoldSurface = Color(0xFFFCF2F2)

    /** Poem author name accent. */
    val poemAuthor = Color(0xFFC17600)

    // ============ Surfaces ============
    val surfaceLight = Color(0xFFFBF9F4)
    val surfaceWhite = Color(0xFFFFFFFF)
    val backgroundDark = Color(0xFF000000)
    val surfaceDark = Color(0xFF222222)
    val surfaceVariantDark = Color(0xFF252525) // search bar, inputs
    val cardDark = Color(0xFF222222)
    val cardBorderDark = Color(0xFF353535)

    /** Chips on top of [surfaceVariantDark] inputs, one step lighter. */
    val chipBackgroundDark = Color(0xFF353535)

    // ============ Gold / accent ============
    val goldLight = Color(0xFFFBF9F4) // MG 50
    val goldAccent = Color(0xFFF6F3E9) // MG 100

    /** Plan progress bar fill (plan cards, day-complete sheet). */
    val planProgress = Color(0xFFFFBB47)

    /** Time bubble over the audio seek bar while held (Flutter #1246). */
    val seekBubble = Color(0xFF1B1B1B)
    val seekBubbleDark = Color(0xFFEDEDED)
    val seekBubbleText = Color(0xFFFFFFFF)
    val seekBubbleTextDark = Color(0xFF1B1B1B)

    // ============ Grey scale ============
    val greyLight = Color(0xFFEDEDED) // MGS 100
    val greyMedium = Color(0xFF707070) // MGS 800
    val greyDark = Color(0xFF454545) // MGS 900
    val grey00 = Color(0xFFFFFFFF)
    val grey50 = Color(0xFFF2F2F2)
    val grey100 = Color(0xFFEDEDED)
    val grey300 = Color(0xFFDADADA)
    val grey400 = Color(0xFFC4C4C4)
    val grey500 = Color(0xFFB3B3B3)
    val grey600 = Color(0xFFA1A1A1)
    val grey800 = Color(0xFF707070)
    val grey900 = Color(0xFF454545)

    // ============ Text ============
    val textPrimary = Color(0xFF000000)
    val textPrimaryLight = Color(0xFF707070)
    val textSecondary = Color(0xFF707070)
    val textPrimaryDark = Color(0xFFFFFFFF)
    val textSecondaryDark = Color(0xFFE4E4E4)
    val textTertiaryDark = Color(0xFFB3B3B3)
    val textMutedDark = Color(0xFFC4C4C4)
    val textSubtleDark = Color(0xFFA1A1A1)
    val textLabelDark = Color(0xFFDADADA)

    // ============ Blue ============
    val blue = Color(0xFF0C53C5)
    val blueDark = Color(0xFF8CB5F8)
    val brandBlue = Color(0xFF3382FD)

    /** My Practices card: deep plum (Figma `buttons/active-secondary`). */
    val myPracticesBackground = Color(0xFF4D183B)

    // ============ Semantic ============
    val onPrimary = Color(0xFFFFFFFF)
    val error = Color(0xFFD32F2F)
    val success = Color(0xFF008000)
    val successDark = Color(0xFF4ADE80)
    val warning = Color(0xFFFFA500)
    val info = Color(0xFF0000FF)
    val danger = Color(0xFFD32F2F)

    // ============ Backgrounds ============
    val scaffoldBackgroundLight = Color(0xFFFBF9F4)
    val scaffoldBackgroundDark = Color(0xFF000000)
    val cardBackgroundLight = Color(0xFFFFFFFF)
    val cardBackgroundDark = Color(0xFF232121)

    // Onboarding rings
    val outerCircleColor = Color(0xFFAD2424)
    val middleCircleColor = Color(0xFF871C1C)
    val innerCircleColor = Color(0xFF611414)

    // ============ Mala mantra band ============
    val malaMantraBand = Color(0x1AFDAE33) // #FDAE33 at 10%
    val malaMantraBandDark = Color(0x33FDAE33) // 20% so it reads over black
    val malaMantraAccent = Color(0xFFFBA216)
    val malaMantraAccentDark = Color(0xFFFDAE33)

    // ============ Group chat ============
    val chatOutgoingBubble = Color(0x1ADC8600) // #DC8600 at 10%
    val chatOutgoingBubbleDark = Color(0x4DFDAE33) // #FDAE33 at 30%

    /** One colour per sender, picked by a stable hash of the sender. */
    val chatSenderColors = listOf(
        Color(0xFFC2410C), // orange
        Color(0xFFB45309), // amber
        Color(0xFF15803D), // green
        Color(0xFF0F766E), // teal
        Color(0xFF0C53C5), // blue
        Color(0xFF6D28D9), // violet
        Color(0xFFA21CAF), // fuchsia
        Color(0xFFBE123C), // rose
        Color(0xFF4D7C0F), // lime
        Color(0xFF0369A1), // sky
    )
    val chatSenderColorsDark = listOf(
        Color(0xFFFB923C),
        Color(0xFFF59E0B),
        Color(0xFF4ADE80),
        Color(0xFF2DD4BF),
        Color(0xFF8CB5F8),
        Color(0xFFA78BFA),
        Color(0xFFE879F9),
        Color(0xFFFB7185),
        Color(0xFFA3E635),
        Color(0xFF38BDF8),
    )

    // ============ Event chips ============
    val eventInPersonChip = Color(0xFFB45309)
    val eventInPersonChipDark = Color(0xFFF59E0B)
    val eventOnlineChip = Color(0xFF15803D)
    val eventOnlineChipDark = Color(0xFF4ADE80)

    // ============ Live recitation ============
    val liveSegmentHighlight = Color(0x17DC8600) // 9% over the page
    val liveSegmentHighlightDark = Color(0x26FDAE33) // 15% over black

    // ============ Reader ============
    /** Yigchung (small text) inside a verse. */
    val readerYigchung = Color(0xFF1F4E9C)
    val readerYigchungDark = Color(0xFF8CB5F8)

    // Skeleton shimmer (Flutter app_theme.dart SkeletonizerConfigData)
    val shimmerBase = greyLight
    val shimmerHighlight = grey50
    val shimmerBaseDark = Color(0xFF3A3A3A)
    val shimmerHighlightDark = Color(0xFF4A4A4A)
}
