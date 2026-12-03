package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val PrimeDarkColorScheme = darkColorScheme(
    primary = CrimsonPulse,
    onPrimary = FrostWhite,
    primaryContainer = CrimsonDeep,
    onPrimaryContainer = Color(0xFFFFB3B6),
    secondary = NeonScarlet,
    onSecondary = FrostWhite,
    secondaryContainer = GunmetalSlate,
    onSecondaryContainer = FrostWhite,
    tertiary = VerifiedEmerald,
    onTertiary = ObsidianVoid,
    tertiaryContainer = EmeraldDeep,
    onTertiaryContainer = VerifiedEmerald,
    background = ObsidianVoid,
    onBackground = FrostWhite,
    surface = CarbonArmor,
    onSurface = FrostWhite,
    surfaceVariant = GunmetalSlate,
    onSurfaceVariant = SilverMuted,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = CarbonArmor,
    surfaceContainer = GunmetalSlate,
    surfaceContainerHigh = TitaniumElevated,
    outline = SteelOutline,
    outlineVariant = CrimsonGlowBorder,
    error = NeonScarlet,
    onError = FrostWhite,
    errorContainer = CrimsonDeep,
    onErrorContainer = Color(0xFFFFC9CC)
)

private val PrimeLightColorScheme = lightColorScheme(
    primary = LightCrimson,
    onPrimary = Color.White,
    primaryContainer = LightCrimsonContainer,
    onPrimaryContainer = Color(0xFF410002),
    secondary = CrimsonPulse,
    onSecondary = Color.White,
    secondaryContainer = LightSlateContainer,
    onSecondaryContainer = LightInk,
    tertiary = Color(0xFF00875E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD0F5E8),
    onTertiaryContainer = Color(0xFF003824),
    background = LightTitaniumBg,
    onBackground = LightInk,
    surface = LightCardSurface,
    onSurface = LightInk,
    surfaceVariant = LightSlateContainer,
    onSurfaceVariant = LightMutedInk,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = LightTitaniumBg,
    surfaceContainer = LightSlateContainer,
    surfaceContainerHigh = Color(0xFFE0E0EA),
    outline = LightOutline,
    outlineVariant = Color(0xFFE5B4B7),
    error = LightCrimson,
    onError = Color.White,
    errorContainer = LightCrimsonContainer,
    onErrorContainer = Color(0xFF410002)
)

val PrimeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun PrimeDownloaderTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) PrimeDarkColorScheme else PrimeLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PrimeTypography,
        shapes = PrimeShapes,
        content = content
    )
}
