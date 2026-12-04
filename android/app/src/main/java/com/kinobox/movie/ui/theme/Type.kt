package com.kinobox.movie.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val KinoDisplayFont = FontFamily.Serif
val KinoBodyFont = FontFamily.SansSerif
val KinoMonoFont = FontFamily.Monospace

/**
 * Tabular monospace style for technical & playback badges:
 * `S01·E04`, `1080p`, `14:32`, `12.4 MB/s`.
 */
val KinoTechMono = TextStyle(
    fontFamily = KinoMonoFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 11.sp,
    lineHeight = 14.sp,
    letterSpacing = 0.6.sp,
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
        letterSpacing = (-0.25).sp,
        color = KinoIvory
    ),
    headlineSmall = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = KinoIvory
    ),
    titleMedium = TextStyle(
        fontFamily = KinoBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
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
    labelMedium = TextStyle(
        fontFamily = KinoMonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp,
        fontFeatureSettings = "tnum",
        color = KinoSlate
    )
)
