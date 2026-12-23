package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = PosMawarPrimaryBlue,
    onPrimary = PosMawarWhite,
    primaryContainer = PosMawarLightBlue,
    onPrimaryContainer = PosMawarDarkText,
    secondary = PosMawarSuccessGreen,
    onSecondary = PosMawarWhite,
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
    outlineVariant = PosMawarBorder,
)

private val DarkColorScheme = darkColorScheme(
    primary = SkyBlueDarkPrimary,
    onPrimary = SkyBlueDarkOnPrimary,
    primaryContainer = SkyBlueDarkContainer,
    onPrimaryContainer = SkyBlueDarkOnContainer,
    secondary = AzureDarkTertiary,
    onSecondary = AzureDarkOnTertiary,
    secondaryContainer = AzureDarkContainer,
    onSecondaryContainer = AzureDarkOnContainer,
    tertiary = IceBlueDarkSecondary,
    onTertiary = IceBlueDarkOnSecondary,
    tertiaryContainer = IceBlueDarkContainer,
    onTertiaryContainer = IceBlueDarkOnContainer,
    error = PosMawarErrorRed,
    onError = PosMawarWhite,
    errorContainer = PosMawarOnErrorContainer,
    onErrorContainer = PosMawarErrorContainer,
    background = DarkSkyCanvas,
    onBackground = DarkSkyOnSurface,
    surface = DarkSkySurface,
    onSurface = DarkSkyOnSurface,
    surfaceVariant = DarkSkySurfaceVariant,
    onSurfaceVariant = DarkSkyOnSurfaceMuted,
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

@Composable
fun PosMawarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PosMawarTypography,
        shapes = PosMawarShapes,
        content = content,
    )
}
