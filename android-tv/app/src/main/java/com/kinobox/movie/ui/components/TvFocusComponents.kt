package com.kinobox.movie.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvFocusContainer(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMenuOrLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(10.dp),
    focusedScale: Float = 1.07f,
    focusedBorderColor: Color = KinoIvory,
    unfocusedBorderColor: Color = Color.White.copy(alpha = 0.12f),
    focusedBorderWidth: Dp = 2.5.dp,
    glowColor: Color = KinoSignal,
    content: @Composable (isFocused: Boolean) -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "tvScale"
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .zIndex(if (isFocused) 2f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (isFocused) {
                    Modifier.shadow(
                        elevation = 16.dp,
                        shape = shape,
                        ambientColor = glowColor,
                        spotColor = glowColor
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .border(
                width = if (isFocused) focusedBorderWidth else 1.dp,
                color = if (isFocused) focusedBorderColor else unfocusedBorderColor,
                shape = shape
            )
            .onFocusChanged { state ->
                val now = state.isFocused
                if (isFocused != now) {
                    isFocused = now
                    if (now) onFocused?.invoke()
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.ButtonA -> {
                            onClick()
                            true
                        }
                        Key.Menu, Key.Info, Key.ButtonX -> {
                            if (onMenuOrLongClick != null) {
                                onMenuOrLongClick()
                                true
                            } else false
                        }
                        else -> false
                    }
                } else false
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onMenuOrLongClick
            )
    ) {
        content(isFocused)
    }
}

@Composable
fun TvHeroButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false,
    accentIconColor: Color? = null,
    activeBorderColor: Color? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "heroBtnScale"
    )
    val bg by animateColorAsState(
        targetValue = when {
            isPrimary && isFocused -> KinoIvory
            isPrimary -> KinoSignal
            isFocused -> Color.White.copy(alpha = 0.24f)
            else -> Color.White.copy(alpha = 0.12f)
        },
        animationSpec = tween(140),
        label = "heroBtnBg"
    )
    val fg = if (isPrimary && isFocused) KinoVoid else KinoIvory
    val shape = RoundedCornerShape(8.dp)

    Surface(
        modifier = modifier
            .zIndex(if (isFocused) 2f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { isFocused = it.isFocused }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.ButtonA) {
                    onClick()
                    true
                } else false
            },
        onClick = onClick,
        shape = shape,
        color = bg,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = when {
                isFocused && isPrimary -> KinoSignal
                isFocused -> KinoIvory
                activeBorderColor != null -> activeBorderColor
                isPrimary -> Color.Transparent
                else -> Color.White.copy(alpha = 0.22f)
            }
        ),
        shadowElevation = if (isFocused) 12.dp else 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isPrimary) fg else (accentIconColor ?: fg),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = KinoTypography.labelLarge.copy(
                    color = fg,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            )
        }
    }
}

@Composable
fun TvFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillScale"
    )
    val shape = RoundedCornerShape(8.dp)

    Surface(
        modifier = modifier
            .zIndex(if (isFocused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { isFocused = it.isFocused },
        onClick = onClick,
        shape = shape,
        color = when {
            selected -> KinoSignal
            isFocused -> Color.White.copy(alpha = 0.20f)
            else -> KinoSurface
        },
        border = BorderStroke(
            width = if (isFocused) 2.2.dp else 1.dp,
            color = when {
                isFocused -> KinoIvory
                selected -> KinoSignal
                else -> Color.White.copy(alpha = 0.14f)
            }
        )
    ) {
        Text(
            text = label,
            style = KinoTypography.labelMedium.copy(
                color = if (selected || isFocused) KinoIvory else KinoSlate,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium
            ),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun TvPosterCard(
    item: SubjectItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    onMenuOrLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    width: Dp = 136.dp,
    rank: Int? = null,
    showTypeBadge: Boolean = true
) {
    TvFocusContainer(
        modifier = modifier
            .width(width)
            .aspectRatio(0.67f),
        onClick = onClick,
        onMenuOrLongClick = onMenuOrLongClick,
        onFocused = onFocused,
        shape = RoundedCornerShape(10.dp),
        focusedScale = 1.08f
    ) { isFocused ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KinoSurface)
        ) {
            AsyncImage(
                model = item.coverUrl.ifBlank { item.backdropUrl },
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Bottom vignette with title & metadata
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.45f to Color(0xCC0D0D0F),
                            1.0f to Color(0xF50D0D0F)
                        )
                    )
                    .padding(start = 10.dp, end = 10.dp, top = 22.dp, bottom = 9.dp)
            ) {
                Column {
                    Text(
                        text = item.title,
                        style = KinoTypography.titleSmall.copy(
                            color = KinoIvory,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isFocused) 13.sp else 12.sp
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.rating.isNotBlank() || item.releaseYear.isNotBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (item.rating.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = KinoGold,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        text = item.rating,
                                        style = KinoTechMono.copy(color = KinoGold, fontSize = 10.sp)
                                    )
                                }
                            }
                            if (item.releaseYear.isNotBlank()) {
                                Text(
                                    text = item.releaseYear,
                                    style = KinoTechMono.copy(color = KinoSlate, fontSize = 10.sp)
                                )
                            }
                        }
                    }
                }
            }

            // Rank or Type Badge
            if (rank != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(KinoSignal)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "#$rank",
                        style = KinoTechMono.copy(
                            color = KinoIvory,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.sp
                        )
                    )
                }
            } else if (showTypeBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (item.isSeries) KinoSignal.copy(alpha = 0.90f)
                            else KinoElevated.copy(alpha = 0.88f)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (item.isSeries) "SERIES" else "FILM",
                        style = KinoTechMono.copy(
                            color = KinoIvory,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun TvContinueWatchingCard(
    progress: WatchProgressEntity,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    onMenuOrLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val fraction = if (progress.durationMs > 0L) {
        (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val remainingMin = ((progress.durationMs - progress.positionMs).coerceAtLeast(0L) / 60000L)

    TvFocusContainer(
        modifier = modifier
            .width(256.dp)
            .height(144.dp),
        onClick = onClick,
        onMenuOrLongClick = onMenuOrLongClick,
        onFocused = onFocused,
        shape = RoundedCornerShape(6.dp),
        focusedScale = 1.06f,
        focusedBorderColor = Color.White,
        unfocusedBorderColor = Color.White.copy(alpha = 0.08f),
        focusedBorderWidth = 3.dp
    ) { isFocused ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KinoSurface)
        ) {
            AsyncImage(
                model = progress.coverUrl,
                contentDescription = progress.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.12f),
                            0.5f to Color.Black.copy(alpha = 0.30f),
                            1.0f to Color(0xEC0D0D0F)
                        )
                    )
            )

            if (isFocused && onMenuOrLongClick != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "Hold OK to remove",
                        style = KinoTechMono.copy(
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                }
            }

            // Center Play Pill
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (isFocused) KinoSignal else Color.Black.copy(alpha = 0.65f))
                    .border(
                        width = 1.5.dp,
                        color = if (isFocused) KinoIvory else Color.White.copy(alpha = 0.55f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Resume",
                    tint = KinoIvory,
                    modifier = Modifier.size(26.dp)
                )
            }

            // Title + Episode / Remaining Time
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Text(
                        text = progress.title,
                        style = KinoTypography.titleSmall.copy(
                            color = KinoIvory,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            if (progress.season > 0 || progress.episode > 0) {
                                append("S${progress.season} · E${progress.episode}")
                                if (remainingMin > 0) append("  •  ${remainingMin}m left")
                            } else if (remainingMin > 0) {
                                append("${remainingMin}m left")
                            } else {
                                append("Resume")
                            }
                        },
                        style = KinoTechMono.copy(
                            color = if (isFocused) KinoIvory else KinoSlate,
                            fontSize = 10.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = KinoSignal,
                    trackColor = Color.White.copy(alpha = 0.22f)
                )
            }
        }
    }
}
