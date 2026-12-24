package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalPosMawarSemanticColors = staticCompositionLocalOf { LightPosMawarSemanticColors }

private val LightColorScheme = lightColorScheme(
    primary = PosMawarPrimaryBlue,
    onPrimary = PosMawarWhite,
    primaryContainer = PosMawarLightBlue,
    onPrimaryContainer = PosMawarDarkText,
    secondary = PosMawarSuccessGreen,
    onSecondary = PosMawarOnSuccessSolid,
    secondaryContainer = PosMawarSuccessContainer,
    onSecondaryContainer = PosMawarOnSuccessContainer,
    tertiary = PosMawarPrimaryBlueDark,
    onTertiary = PosMawarWhite,
    tertiaryContainer = PosMawarLightBlue,
    onTertiaryContainer = PosMawarDarkText,
    error = PosMawarErrorRed,
    onError = PosMawarWhite,
    errorContainer = PosMawarErrorContainer,
    onErrorContainer = PosMawarOnErrorContainer,
    background = PosMawarWhite,
    onBackground = PosMawarDarkText,
    surface = PosMawarWhite,
    onSurface = PosMawarDarkText,
    surfaceVariant = PosMawarSurfaceSubtle,
    onSurfaceVariant = PosMawarMutedText,
    surfaceContainerLowest = PosMawarWhite,
    surfaceContainerLow = PosMawarWhite,
    surfaceContainer = PosMawarWhite,
    surfaceContainerHigh = PosMawarSurfaceSubtle,
    surfaceContainerHighest = PosMawarNeutralContainer,
    outline = PosMawarBorder,
    outlineVariant = PosMawarBorderStrong,
)

private val DarkColorScheme = darkColorScheme(
    primary = SkyBlueDarkPrimary,
    onPrimary = SkyBlueDarkOnPrimary,
    primaryContainer = SkyBlueDarkContainer,
    onPrimaryContainer = SkyBlueDarkOnContainer,
    secondary = AzureDarkTertiary,
    onSecondary = AzureDarkOnTertiary,
    secondaryContainer = PosMawarDarkSuccessContainer,
    onSecondaryContainer = PosMawarDarkOnSuccessContainer,
    tertiary = IceBlueDarkSecondary,
    onTertiary = IceBlueDarkOnSecondary,
    tertiaryContainer = IceBlueDarkContainer,
    onTertiaryContainer = IceBlueDarkOnContainer,
    error = PosMawarDarkErrorSolid,
    onError = PosMawarDarkOnErrorSolid,
    errorContainer = PosMawarDarkErrorContainer,
    onErrorContainer = PosMawarDarkOnErrorContainer,
    background = DarkSkyCanvas,
    onBackground = DarkSkyOnSurface,
    surface = DarkSkySurface,
    onSurface = DarkSkyOnSurface,
    surfaceVariant = DarkSkySurfaceVariant,
    onSurfaceVariant = DarkSkyOnSurfaceMuted,
    surfaceContainerLowest = DarkSkyCanvas,
    surfaceContainerLow = DarkSkySurface,
    surfaceContainer = DarkSkySurface,
    surfaceContainerHigh = DarkSkySurfaceVariant,
    surfaceContainerHighest = PosMawarDarkNeutralContainer,
    outline = DarkSkyOutline,
    outlineVariant = DarkSkyOutline,
)

val PosMawarShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

object PosMawarSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val screenHorizontal = 20.dp
    val cardPadding = 16.dp
    val minTouchTarget = 48.dp
    val buttonHeight = 52.dp
}

object PosMawarRadius {
    val chip = 10.dp
    val button = 14.dp
    val card = 16.dp
    val cardLarge = 20.dp
    val dialog = 20.dp
    val pill = 50.dp
}

object PosMawarThemeTokens {
    val semantic: PosMawarSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalPosMawarSemanticColors.current
}

@Composable
fun PosMawarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkPosMawarSemanticColors else LightPosMawarSemanticColors

    CompositionLocalProvider(LocalPosMawarSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PosMawarTypography,
            shapes = PosMawarShapes,
            content = content,
        )
    }
}
