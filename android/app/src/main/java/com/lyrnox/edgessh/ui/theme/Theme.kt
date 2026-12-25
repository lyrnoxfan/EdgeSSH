package com.lyrnox.edgessh.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Color(0xFF00685C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFACF3DF),
    onPrimaryContainer = Color(0xFF00382F),
    inversePrimary = Color(0xFF70DDC3),
    secondary = Color(0xFF415F59),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD4EDE6),
    onSecondaryContainer = Color(0xFF173D37),
    tertiary = Color(0xFF3A607B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD0E7FC),
    onTertiaryContainer = Color(0xFF17374D),
    background = Color(0xFFF3F8F6),
    onBackground = Color(0xFF102420),
    surface = Color(0xFFF3F8F6),
    onSurface = Color(0xFF102420),
    surfaceTint = Color(0xFF00685C),
    surfaceDim = Color(0xFFD4DEDA),
    surfaceBright = Color(0xFFF8FCFA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEDF4F1),
    surfaceContainer = Color(0xFFE7EFEB),
    surfaceContainerHigh = Color(0xFFE0EAE6),
    surfaceContainerHighest = Color(0xFFDAE5E1),
    surfaceVariant = Color(0xFFDAE5E1),
    onSurfaceVariant = Color(0xFF405751),
    inverseSurface = Color(0xFF203632),
    inverseOnSurface = Color(0xFFE9F6F1),
    outline = Color(0xFF697F79),
    outlineVariant = Color(0xFFC7D8D1),
    error = Color(0xFFB32431),
    onError = Color.White,
    errorContainer = Color(0xFFFFDADD),
    onErrorContainer = Color(0xFF701520),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF70DDC3),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF075046),
    onPrimaryContainer = Color(0xFFACF3DF),
    inversePrimary = Color(0xFF00685C),
    secondary = Color(0xFFB0CFC7),
    onSecondary = Color(0xFF183731),
    secondaryContainer = Color(0xFF2B4B44),
    onSecondaryContainer = Color(0xFFD4EDE6),
    tertiary = Color(0xFFA5CCEC),
    onTertiary = Color(0xFF082F48),
    tertiaryContainer = Color(0xFF22485F),
    onTertiaryContainer = Color(0xFFD0E7FC),
    background = Color(0xFF0C1615),
    onBackground = Color(0xFFE0EFEB),
    surface = Color(0xFF0C1615),
    onSurface = Color(0xFFE0EFEB),
    surfaceTint = Color(0xFF70DDC3),
    surfaceDim = Color(0xFF0C1615),
    surfaceBright = Color(0xFF334440),
    surfaceContainerLowest = Color(0xFF08110F),
    surfaceContainerLow = Color(0xFF14211F),
    surfaceContainer = Color(0xFF182925),
    surfaceContainerHigh = Color(0xFF21332F),
    surfaceContainerHighest = Color(0xFF2B3D39),
    surfaceVariant = Color(0xFF2B3D39),
    onSurfaceVariant = Color(0xFFB3CBC4),
    inverseSurface = Color(0xFFE0EFEB),
    inverseOnSurface = Color(0xFF203632),
    outline = Color(0xFF8BA49B),
    outlineVariant = Color(0xFF394D47),
    error = Color(0xFFFFB3BB),
    onError = Color(0xFF650E1B),
    errorContainer = Color(0xFF841E2B),
    onErrorContainer = Color(0xFFFFDADD),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun EdgeSshTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = AppShapes,
        content = content,
    )
}
