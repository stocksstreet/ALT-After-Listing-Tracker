package com.stocksstreet.alt

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Navy = Color(0xFF071232)
val Indigo = Color(0xFF2C3896)
val Amber = Color(0xFFFFB020)
val GainGreen = Color(0xFF16A34A)
val LossRed = Color(0xFFDC2626)

private val LightScheme = lightColorScheme(
    primary = Indigo, onPrimary = Color.White,
    primaryContainer = Color(0xFFE1E5FA), onPrimaryContainer = Navy,
    secondary = Amber, background = Color(0xFFF4F6FB), surface = Color.White, onSurface = Navy,
    surfaceVariant = Color(0xFFEDEFF7)
)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFF9AA7F5), onPrimary = Navy,
    primaryContainer = Color(0xFF232F73), onPrimaryContainer = Color(0xFFE1E5FA),
    secondary = Amber, background = Color(0xFF0A1022), surface = Color(0xFF121A33),
    onSurface = Color(0xFFE6EAF7), surfaceVariant = Color(0xFF1A2342)
)

/** mode: 0 = follow system, 1 = light, 2 = dark */
@Composable
fun AltTheme(mode: Int = 0, content: @Composable () -> Unit) {
    val dark = when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, content = content)
}
