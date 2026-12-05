package com.kinobox.movie.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val KinoDisplayFont = FontFamily.SansSerif
val KinoBodyFont = FontFamily.SansSerif
val KinoMonoFont = FontFamily.Monospace

/**
 * Tabular monospace style reserved for live playback timecodes and transfer speeds.
 */
val KinoTechMono = TextStyle(
    fontFamily = KinoMonoFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 11.sp,
    lineHeight = 14.sp,
    letterSpacing = 0.4.sp,
    fontFeatureSettings = "tnum"
)

val KinoTimerMono = TextStyle(
    fontFamily = KinoMonoFont,
    fontWeight = FontWeight.Medium,
    fontSize = 13.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.4.sp,
    fontFeatureSettings = "tnum"
)

val KinoTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = KinoDisplayFont,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp,
        color = KinoIvory
    ),
    headlineMedium = TextStyle(
        fontFamily = KinoDisplayFont,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp,
        color = KinoIvory
    ),
    headlineSmall = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
        color = KinoIvory
    ),
    titleLarge = TextStyle(
        fontFamily = KinoDisplayFont,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
        color = KinoIvory
    ),
    titleMedium = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        color = KinoIvory
    ),
    titleSmall = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        color = KinoIvory
    ),
    bodyMedium = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = KinoIvory
    ),
    bodySmall = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = KinoSlate
    ),
    labelLarge = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = KinoIvory
    ),
    labelMedium = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = KinoSlate
    ),
    labelSmall = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = KinoSlate
    )
)
