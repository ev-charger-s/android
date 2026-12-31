package com.mobulum.evchargers.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Emerald = Color(0xFF10B981)
private val EmeraldDark = Color(0xFF059669)
private val CyanAccent = Color(0xFF06B6D4)
private val DeepSlate = Color(0xFF0B1220)
private val CardSlate = Color(0xFF131C31)

private val DarkColors = darkColorScheme(
    primary = Emerald,
    onPrimary = Color(0xFF032318),
    secondary = CyanAccent,
    onSecondary = Color(0xFF02242B),
    background = DeepSlate,
    onBackground = Color(0xFFE5EDF9),
    surface = DeepSlate,
    onSurface = Color(0xFFE5EDF9),
    surfaceVariant = CardSlate,
    onSurfaceVariant = Color(0xFF9FB0CC),
)

private val LightColors = lightColorScheme(
    primary = EmeraldDark,
    onPrimary = Color.White,
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EEF5),
    onSurfaceVariant = Color(0xFF475569),
)

@Composable
fun EvChargersTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
