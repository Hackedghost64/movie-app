package com.kinobox.movie.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val KinoColorScheme = darkColorScheme(
    primary = KinoGold,
    onPrimary = KinoVoid,
    primaryContainer = KinoGoldDim,
    onPrimaryContainer = KinoIvory,
    secondary = KinoSlate,
    onSecondary = KinoVoid,
    background = KinoVoid,
    onBackground = KinoIvory,
    surface = KinoSurface,
    onSurface = KinoIvory,
    surfaceVariant = KinoElevated,
    onSurfaceVariant = KinoSlate,
    error = KinoSignal,
    onError = KinoIvory,
    outline = KinoBorder
)

@Composable
fun KinoBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KinoColorScheme,
        typography = KinoTypography,
        content = content
    )
}
