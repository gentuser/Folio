package io.github.gentuser.folio.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ColorIndigoOnContainerLight = Color(0xFF1B2A6B)

private val LightColorScheme = lightColorScheme(
    primary = IndigoLight,
    onPrimary = PaperWhite,
    primaryContainer = IndigoContainerLight,
    onPrimaryContainer = ColorIndigoOnContainerLight,
    secondary = Color(0xFF5F6368),
    onSecondary = PaperWhite,
    secondaryContainer = SurfaceVariantLight,
    onSecondaryContainer = OnSurfaceLight,
    tertiary = IndigoLight,
    background = BackgroundLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    surfaceContainerLowest = PaperWhite,
    surfaceContainerLow = Color(0xFFFBFBFC),
    surfaceContainer = BackgroundLight,
    surfaceContainerHigh = SurfaceVariantLight,
    surfaceContainerHighest = Color(0xFFDCDDE0),
    outline = OutlineLight,
    outlineVariant = Color(0xFFE3E4E7),
    error = ErrorRed,
    onError = PaperWhite
)

private val DarkColorScheme = darkColorScheme(
    primary = IndigoDark,
    onPrimary = Anthracite,
    primaryContainer = IndigoContainerDark,
    onPrimaryContainer = IndigoContainerLight,
    secondary = OnSurfaceVariantDark,
    onSecondary = Anthracite,
    secondaryContainer = SurfaceVariantDark,
    onSecondaryContainer = OnSurfaceDark,
    tertiary = IndigoDark,
    background = Anthracite,
    onBackground = OnSurfaceDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    surfaceContainerLowest = Anthracite,
    surfaceContainerLow = SurfaceDark,
    surfaceContainer = Color(0xFF23262C),
    surfaceContainerHigh = SurfaceVariantDark,
    surfaceContainerHighest = Color(0xFF353A42),
    outline = OutlineDark,
    outlineVariant = Color(0xFF2E333B),
    error = Color(0xFFFF8A80),
    onError = Anthracite
)

@Composable
fun FolioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color disattivato di proposito: la palette neutra + indigo
    // deve restare coerente su ogni dispositivo (Material You via schemi
    // light/dark, non via colori casuali del wallpaper).
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
