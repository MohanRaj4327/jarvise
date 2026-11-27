package com.jarvisassistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val JarvisVoid = Color(0xFF030811)
val JarvisBackground = Color(0xFF050B14)
val JarvisSurface = Color(0xFF091526)
val JarvisSurfaceElevated = Color(0xFF0E213B)
val JarvisBorder = Color(0xFF15426E)
val JarvisCyan = Color(0xFF00E5FF)
val JarvisCyanGlow = Color(0xFF54F2FF)
val JarvisBlue = Color(0xFF2979FF)
val JarvisNominal = Color(0xFF00FFB3)
val JarvisAmber = Color(0xFFFFB300)
val JarvisAlert = Color(0xFFFF3D71)
val JarvisText = Color(0xFFE6F7FF)
val JarvisTextMuted = Color(0xFF8AA8C7)

private val JarvisColorScheme = darkColorScheme(
    primary = JarvisCyan,
    secondary = JarvisBlue,
    tertiary = JarvisNominal,
    background = JarvisVoid,
    surface = JarvisSurface,
    surfaceVariant = JarvisSurfaceElevated,
    outline = JarvisBorder,
    error = JarvisAlert,
    onPrimary = Color(0xFF00141A),
    onSecondary = Color.White,
    onBackground = JarvisText,
    onSurface = JarvisText,
    onSurfaceVariant = JarvisTextMuted,
)

private val JarvisTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        letterSpacing = 2.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = 1.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.6.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 1.sp,
    ),
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        typography = JarvisTypography,
        content = content,
    )
}
