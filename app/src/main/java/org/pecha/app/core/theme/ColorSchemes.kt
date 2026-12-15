package org.pecha.app.core.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Flutter app_theme.dart: ColorScheme.light / ColorScheme.dark. Roles Flutter
// leaves unset keep Material's defaults here too, except surfaceTint, which
// Flutter makes transparent so raised surfaces are not tinted red.

internal val LightColors = lightColorScheme(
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
)

internal val DarkColors = darkColorScheme(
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
)
