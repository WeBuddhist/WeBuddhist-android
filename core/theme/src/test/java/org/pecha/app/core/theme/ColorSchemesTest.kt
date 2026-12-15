package org.pecha.app.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flutter fills unset roles from the set ones; Material's purple baseline must never show. */
class ColorSchemesTest {
    private val roles: List<Pair<String, (ColorScheme) -> Color>> = listOf(
        "primary" to { it.primary }, "onPrimary" to { it.onPrimary },
        "primaryContainer" to { it.primaryContainer }, "onPrimaryContainer" to { it.onPrimaryContainer },
        "inversePrimary" to { it.inversePrimary },
        "secondary" to { it.secondary }, "onSecondary" to { it.onSecondary },
        "secondaryContainer" to { it.secondaryContainer }, "onSecondaryContainer" to { it.onSecondaryContainer },
        "tertiary" to { it.tertiary }, "onTertiary" to { it.onTertiary },
        "tertiaryContainer" to { it.tertiaryContainer }, "onTertiaryContainer" to { it.onTertiaryContainer },
        "surface" to { it.surface }, "onSurface" to { it.onSurface },
        "surfaceVariant" to { it.surfaceVariant }, "onSurfaceVariant" to { it.onSurfaceVariant },
        "inverseSurface" to { it.inverseSurface }, "inverseOnSurface" to { it.inverseOnSurface },
        "error" to { it.error }, "errorContainer" to { it.errorContainer }, "onErrorContainer" to { it.onErrorContainer },
        "outline" to { it.outline }, "outlineVariant" to { it.outlineVariant },
        "surfaceBright" to { it.surfaceBright }, "surfaceDim" to { it.surfaceDim },
        "surfaceContainer" to { it.surfaceContainer }, "surfaceContainerHigh" to { it.surfaceContainerHigh },
        "surfaceContainerHighest" to { it.surfaceContainerHighest }, "surfaceContainerLow" to { it.surfaceContainerLow },
        "surfaceContainerLowest" to { it.surfaceContainerLowest },
    )

    /** Roles still equal to the baseline, unless that colour is one the theme sets itself (white `onPrimary`). */
    private fun baselineLeftovers(scheme: ColorScheme, baseline: ColorScheme, ours: Set<Color>) =
        roles.filter { (_, role) -> role(scheme) == role(baseline) && role(scheme) !in ours }.map { it.first }

    private val lightSet = setOf(
        AppColors.primary, AppColors.onPrimary, AppColors.primaryContainer, AppColors.error,
        AppColors.surfaceWhite, AppColors.textPrimary, AppColors.greyLight, Color.White, Color.Black,
    )
    private val darkSet = setOf(
        AppColors.primaryDark, AppColors.onPrimary, AppColors.primaryDarkest, AppColors.error,
        AppColors.surfaceDark, AppColors.textPrimaryDark, AppColors.cardBorderDark, Color.White, Color.Black,
    )

    @Test
    fun `no role keeps Material's baseline colour`() {
        assertEquals(emptyList<String>(), baselineLeftovers(LightColors, lightColorScheme(), lightSet))
        assertEquals(emptyList<String>(), baselineLeftovers(DarkColors, darkColorScheme(), darkSet))
    }

    @Test
    fun `unset roles take Flutter's fallbacks`() {
        // Sheets and menus sit on the surface family: white in light, as in Flutter.
        assertEquals(AppColors.surfaceWhite, LightColors.surfaceContainerLow)
        assertEquals(AppColors.surfaceDark, DarkColors.surfaceContainerHigh)
        assertEquals(LightColors.onSurface, LightColors.onSurfaceVariant)
        assertEquals(Color.Black, LightColors.outlineVariant)
        assertEquals(Color.White, DarkColors.outlineVariant)
        assertEquals(LightColors.primary, LightColors.tertiary)
        assertTrue(LightColors.surfaceTint == Color.Transparent && DarkColors.surfaceTint == Color.Transparent)
    }
}
