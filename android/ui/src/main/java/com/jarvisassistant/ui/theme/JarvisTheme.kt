package com.jarvisassistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val JarvisBackground = Color(0xFF050B14)
val JarvisSurface = Color(0xFF0A1628)
val JarvisCyan = Color(0xFF00E5FF)
val JarvisBlue = Color(0xFF2979FF)
val JarvisText = Color(0xFFE6F7FF)

private val JarvisColorScheme = darkColorScheme(
    primary = JarvisCyan,
    secondary = JarvisBlue,
    background = JarvisBackground,
    surface = JarvisSurface,
    onPrimary = Color(0xFF00141A),
    onBackground = JarvisText,
    onSurface = JarvisText,
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        content = content,
    )
}
