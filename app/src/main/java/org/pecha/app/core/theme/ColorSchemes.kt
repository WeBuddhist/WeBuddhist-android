package org.pecha.app.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Flutter app_theme.dart: ColorScheme.light / ColorScheme.dark. Flutter fills
// every role it is not given from the ones it is (a container from its base
// colour, the surface family from `surface`, `outlineVariant` from
// `onBackground`...); Compose fills them with Material's purple baseline,
// which then shows on sheets, menus, chips and text fields. So each role is
// spelled out here, with Flutter's fallback. `background` stays the scaffold
// colour, as Flutter's `scaffoldBackgroundColor`; nothing reads it directly.

/**
 * A scheme with Flutter's fallbacks. [base] is what `app_theme.dart` sets;
 * [onError], [onBackground] are Flutter's constructor defaults.
 */
private fun flutterScheme(base: ColorScheme, onError: Color, onBackground: Color): ColorScheme = base.copy(
    onPrimaryContainer = base.onPrimary,
    secondaryContainer = base.secondary,
    onSecondaryContainer = base.onSecondary,
    tertiary = base.secondary,
    onTertiary = base.onSecondary,
    tertiaryContainer = base.secondary,
    onTertiaryContainer = base.onSecondary,
    onError = onError,
    errorContainer = base.error,
    onErrorContainer = onError,
    surfaceVariant = base.surface,
    onSurfaceVariant = base.onSurface,
    surfaceDim = base.surface,
    surfaceBright = base.surface,
    surfaceContainerLowest = base.surface,
    surfaceContainerLow = base.surface,
    surfaceContainerHigh = base.surface,
    surfaceContainerHighest = base.surface,
    outlineVariant = onBackground,
    inverseSurface = base.onSurface,
    inverseOnSurface = base.surface,
    inversePrimary = base.onPrimary,
    scrim = Color.Black,
    primaryFixed = base.primary,
    primaryFixedDim = base.primary,
    onPrimaryFixed = base.onPrimary,
    onPrimaryFixedVariant = base.onPrimary,
    secondaryFixed = base.secondary,
    secondaryFixedDim = base.secondary,
    onSecondaryFixed = base.onSecondary,
    onSecondaryFixedVariant = base.onSecondary,
    tertiaryFixed = base.secondary,
    tertiaryFixedDim = base.secondary,
    onTertiaryFixed = base.onSecondary,
    onTertiaryFixedVariant = base.onSecondary,
)

internal val LightColors = flutterScheme(
    lightColorScheme(
        primary = AppColors.primary,
        onPrimary = AppColors.onPrimary,
        primaryContainer = AppColors.primaryContainer,
        secondary = AppColors.primary,
        onSecondary = AppColors.onPrimary,
        error = AppColors.error,
        surface = AppColors.surfaceWhite,
        onSurface = AppColors.textPrimary,
        surfaceContainer = AppColors.surfaceWhite,
        outline = AppColors.greyLight,
        surfaceTint = Color.Transparent,
        background = AppColors.surfaceLight,
        onBackground = AppColors.textPrimary,
    ),
    onError = Color.White,
    onBackground = Color.Black,
)

internal val DarkColors = flutterScheme(
    darkColorScheme(
        primary = AppColors.primaryDark,
        onPrimary = AppColors.onPrimary,
        primaryContainer = AppColors.primaryDarkest,
        secondary = AppColors.primaryDark,
        onSecondary = AppColors.onPrimary,
        error = AppColors.error,
        surface = AppColors.surfaceDark,
        onSurface = AppColors.textPrimaryDark,
        surfaceContainer = AppColors.cardBorderDark,
        outline = AppColors.cardBorderDark,
        surfaceTint = Color.Transparent,
        background = AppColors.backgroundDark,
        onBackground = AppColors.textPrimaryDark,
    ),
    onError = Color.Black,
    onBackground = Color.White,
)
