package com.kinobox.movie.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinobox.movie.ui.theme.KinoBodyFont
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ScreenplayCrimson = Color(0xFFE50914)
private val ScreenplayCrimsonBright = Color(0xFFFF3B30)
private val ScreenplayCanvas = Color(0xFF0D0D0F)

/**
 * Geometric Sliced Play-Prism emblem for Screenplay (no letterform).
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

        // Left crimson bevel slides in cleanly from slightly left
        val leftP = (p * 1.4f).coerceIn(0f, 1f)
        val leftOffset = (1f - leftP) * w * -0.10f
        val leftBevel = Path().apply {
            moveTo(w * 0.22f + leftOffset, h * 0.14f)
            lineTo(w * 0.44f + leftOffset, h * 0.26f)
            lineTo(w * 0.44f + leftOffset, h * 0.74f)
            lineTo(w * 0.22f + leftOffset, h * 0.86f)
            close()
        }
        drawPath(path = leftBevel, color = ScreenplayCrimson.copy(alpha = leftP))

        val edge = Path().apply {
            moveTo(w * 0.39f + leftOffset, h * 0.23f)
            lineTo(w * 0.44f + leftOffset, h * 0.26f)
            lineTo(w * 0.44f + leftOffset, h * 0.74f)
            lineTo(w * 0.39f + leftOffset, h * 0.77f)
            close()
        }
        drawPath(path = edge, color = ScreenplayCrimsonBright.copy(alpha = 0.85f * leftP))

        // Right ivory/gold play apex snaps in from right across the razor-thin gap
        if (p > 0.2f) {
            val rightP = ((p - 0.2f) / 0.8f).coerceIn(0f, 1f)
            val rightOffset = (1f - rightP) * w * 0.12f
            val upperFacet = Path().apply {
                moveTo(w * 0.50f + rightOffset, h * 0.29f)
                lineTo(w * 0.84f + rightOffset, h * 0.50f)
                lineTo(w * 0.50f + rightOffset, h * 0.50f)
                close()
            }
            drawPath(path = upperFacet, color = KinoIvory.copy(alpha = rightP))

            val lowerFacet = Path().apply {
                moveTo(w * 0.50f + rightOffset, h * 0.50f)
                lineTo(w * 0.84f + rightOffset, h * 0.50f)
                lineTo(w * 0.50f + rightOffset, h * 0.71f)
                close()
            }
            drawPath(path = lowerFacet, color = KinoGold.copy(alpha = rightP))
        }
    }
}

/**
 * Cold-launch Netflix-style Precision Splash (~1.15s) on #0D0D0F.
 */
@Composable
fun KinoSplashOverlay(
    onFinished: () -> Unit
) {
    val markProgress = remember { Animatable(0f) }
    val streakProgress = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val exitZoom = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val markJob = launch {
            markProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing)
            )
        }
        delay(220L)
        launch {
            streakProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
        }
        wordmarkAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
        )
        markJob.join()
        delay(240L)
        exitZoom.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
        )
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = 1f - exitZoom.value
                val zoom = 1f + 0.16f * exitZoom.value
                scaleX = zoom
                scaleY = zoom
            }
            .background(ScreenplayCanvas),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
        ) {
            val s = streakProgress.value
            if (s > 0f && s < 1f) {
                val centerX = size.width * s
                val span = size.width * 0.42f
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, ScreenplayCrimson, KinoGold, Color.Transparent),
                        startX = (centerX - span).coerceAtLeast(0f),
                        endX = (centerX + span).coerceAtMost(size.width)
                    ),
                    start = Offset((centerX - span).coerceAtLeast(0f), size.height / 2f),
                    end = Offset((centerX + span).coerceAtMost(size.width), size.height / 2f),
                    strokeWidth = size.height
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            KinoLogoMark(
                size = 92.dp,
                revealProgress = markProgress.value,
                modifier = Modifier.graphicsLayer {
                    val s = 0.86f + 0.14f * markProgress.value
                    scaleX = s
                    scaleY = s
                }
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "SCREENPLAY",
                fontFamily = KinoBodyFont,
                color = KinoIvory,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 6.sp,
                modifier = Modifier.graphicsLayer {
                    alpha = wordmarkAlpha.value
                    translationY = (1f - wordmarkAlpha.value) * 8f
                }
            )
        }
    }
}
