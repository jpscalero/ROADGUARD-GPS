package com.roadguard.gps.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalRoadGuardPalette = staticCompositionLocalOf { DarkRoadGuardPalette }
val LocalRoadGuardTypography = staticCompositionLocalOf { DefaultRoadGuardTypography }

object RoadGuardTheme {
    val palette: RoadGuardPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalRoadGuardPalette.current

    val typography: RoadGuardTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalRoadGuardTypography.current
}

@Composable
fun RoadGuardTheme(
    darkTheme: Boolean = true,
    nightDim: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = when {
        darkTheme && nightDim -> NightDimRoadGuardPalette
        darkTheme -> DarkRoadGuardPalette
        else -> LightRoadGuardPalette
    }
    val typography = DefaultRoadGuardTypography

    val materialColors = if (palette.isDark) {
        darkColorScheme(
            primary = palette.brandAccent,
            onPrimary = palette.textOnAccent,
            secondary = palette.confirmed,
            onSecondary = palette.textOnAccent,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.surface1,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surface2,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.dangerText,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = palette.brandAccent,
            onPrimary = palette.textOnAccent,
            secondary = palette.confirmed,
            onSecondary = Color.White,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.surface1,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surface2,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.dangerText,
            onError = Color.White
        )
    }

    CompositionLocalProvider(
        LocalRoadGuardPalette provides palette,
        LocalRoadGuardTypography provides typography
    ) {
        MaterialTheme(
            colorScheme = materialColors,
            typography = roadGuardMaterialTypography(typography),
            content = content
        )
    }
}
