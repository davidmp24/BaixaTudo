package com.baixatube.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val PrimaryRed = Color(0xFFFF2E54)
val SecondaryAmber = Color(0xFFFFB300)
val AccentTeal = Color(0xFF00D4AA)
val BgDark = Color(0xFF0D0E14)
val SurfaceDark = Color(0xFF171923)
val SurfaceVariantDark = Color(0xFF222533)
val TextPrimary = Color(0xFFF5F6FA)
val TextSecondary = Color(0xFF9EA4B8)

private val BaixaTubeDarkColors = darkColorScheme(
    primary = PrimaryRed,
    onPrimary = Color.White,
    secondary = SecondaryAmber,
    onSecondary = Color.Black,
    tertiary = AccentTeal,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = TextSecondary
)

@Composable
fun BaixaTubeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BaixaTubeDarkColors,
        content = content
    )
}
