package com.kinobox.movie.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Brand-new geometric KinoBox Cinema Gate + Play Aperture mark drawn in Compose Canvas.
 */
@Composable
fun KinoLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    revealProgress: Float = 1f
) {
    val p = revealProgress.coerceIn(0f, 1f)
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.08f
        val innerW = w - pad * 2f
        val innerH = h - pad * 2f

        // Outer cinema frame
        drawRoundRect(
            color = KinoElevated,
            topLeft = Offset(pad, pad),
            size = Size(innerW, innerH),
            cornerRadius = CornerRadius(w * 0.24f, w * 0.24f)
        )
        drawRoundRect(
            color = KinoGold.copy(alpha = 0.85f * p),
            topLeft = Offset(pad, pad),
            size = Size(innerW, innerH),
            cornerRadius = CornerRadius(w * 0.24f, w * 0.24f),
            style = Stroke(width = w * 0.045f)
        )

        // Left film-gate vertical bar ("K" stem)
        val stemX = w * 0.30f
        val topY = h * 0.27f
        val botY = h * 0.73f
        val stemProgress = (p * 1.6f).coerceIn(0f, 1f)
        drawLine(
            color = KinoIvory,
            start = Offset(stemX, topY),
            end = Offset(stemX, topY + (botY - topY) * stemProgress),
            strokeWidth = w * 0.095f,
            cap = StrokeCap.Round
        )

        // Right aperture play-prism forming the "K" arms
        if (p > 0.25f) {
            val armP = ((p - 0.25f) / 0.75f).coerceIn(0f, 1f)
            val apexX = stemX + w * 0.14f
            val midY = h * 0.50f
            val tipX = w * 0.72f
            val prism = Path().apply {
                moveTo(tipX, topY + (1f - armP) * (midY - topY))
                lineTo(apexX, midY)
                lineTo(tipX, botY - (1f - armP) * (botY - midY))
            }
            drawPath(
                path = prism,
                color = KinoGold,
                style = Stroke(
                    width = w * 0.095f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            // Center tungsten dot
            drawCircle(
                color = KinoGold.copy(alpha = armP),
                radius = w * 0.045f * armP,
                center = Offset(w * 0.73f, midY)
            )
        }
    }
}

/**
 * Startup-only animated splash overlay. Runs once on cold process launch and fades out cleanly.
 */
@Composable
fun KinoSplashOverlay(
    onFinished: () -> Unit
) {
    val markProgress = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val containerAlpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        val markJob = launch {
            markProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 580, easing = FastOutSlowInEasing)
            )
        }
        delay(280L)
        wordmarkAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
        )
        markJob.join()
        delay(260L)
        containerAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        )
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = containerAlpha.value }
            .background(KinoVoid),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            KinoLogoMark(
                size = 88.dp,
                revealProgress = markProgress.value,
                modifier = Modifier.graphicsLayer {
                    val s = 0.88f + 0.12f * markProgress.value
                    scaleX = s
                    scaleY = s
                }
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = wordmarkAlpha.value
                    translationY = (1f - wordmarkAlpha.value) * 10f
                }
            ) {
                Text(
                    text = "KINO",
                    color = KinoIvory,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = "BOX",
                    color = KinoGold,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "CINEMA & OFFLINE LIBRARY",
                style = KinoTechMono,
                color = KinoSlate.copy(alpha = wordmarkAlpha.value)
            )
        }
    }
}
