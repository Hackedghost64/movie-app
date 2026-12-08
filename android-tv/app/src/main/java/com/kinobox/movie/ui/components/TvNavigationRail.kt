package com.kinobox.movie.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid

enum class TvNavTab(val label: String, val icon: ImageVector) {
    SEARCH("Search", Icons.Rounded.Search),
    HOME("Home", Icons.Rounded.Home),
    MOVIES("Movies", Icons.Rounded.Movie),
    SERIES("TV Shows", Icons.Rounded.Tv),
    LIBRARY("My List & Vault", Icons.Rounded.Bookmark)
}

/**
 * Netflix TV Playbook Collapsible Left Navigation Rail.
 *
 * - Collapsed (76.dp): sleek icon-only bar with Screenplay play-prism emblem & crimson active pip.
 * - Expanded (224.dp): automatically expands when any rail item receives D-pad focus.
 * - Pressing Right or selecting a destination returns focus seamlessly to [contentFocusRequester].
 */
@Composable
fun TvNavigationRail(
    selectedTab: TvNavTab,
    onSelectTab: (TvNavTab) -> Unit,
    railFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    var railHasFocus by remember { mutableStateOf(false) }
    val width by animateDpAsState(
        targetValue = if (railHasFocus) 224.dp else 76.dp,
        animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
        label = "tvRailWidth"
    )

    Column(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .background(
                Brush.horizontalGradient(
                    colors = if (railHasFocus) {
                        listOf(Color(0xFF0B0B0D), Color(0xFA141418))
                    } else {
                        listOf(Color(0xFF0B0B0D), KinoVoid)
                    }
                )
            )
            .onFocusChanged { railHasFocus = it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                    runCatching { contentFocusRequester.requestFocus() }
                    true
                } else false
            }
            .focusGroup()
            .padding(vertical = 22.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.Start
    ) {
        // Screenplay TV Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (railHasFocus) Arrangement.Start else Arrangement.Center
        ) {
            KinoLogoMark(size = 34.dp)
            AnimatedVisibility(
                visible = railHasFocus,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(100))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "SCREENPLAY",
                            style = KinoTypography.labelLarge.copy(
                                color = KinoIvory,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.6.sp,
                                fontSize = 13.sp
                            )
                        )
                        Text(
                            text = "TV EDITION",
                            style = KinoTypography.labelSmall.copy(
                                color = KinoGold,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp,
                                fontSize = 9.sp
                            )
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        // Navigation Destinations
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TvNavTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                val itemModifier = if (isSelected) {
                    Modifier.focusRequester(railFocusRequester)
                } else {
                    Modifier
                }

                TvRailItem(
                    tab = tab,
                    selected = isSelected,
                    expanded = railHasFocus,
                    contentFocusRequester = contentFocusRequester,
                    onClick = {
                        onSelectTab(tab)
                        runCatching { contentFocusRequester.requestFocus() }
                    },
                    modifier = itemModifier
                )
            }
        }
    }
}

@Composable
private fun TvRailItem(
    tab: TvNavTab,
    selected: Boolean,
    expanded: Boolean,
    contentFocusRequester: FocusRequester,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .focusProperties {
                right = contentFocusRequester
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.ButtonA) {
                    onClick()
                    true
                } else false
            },
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = when {
            isFocused -> KinoSignal
            selected -> Color.White.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        border = if (isFocused) BorderStroke(2.dp, KinoIvory) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (expanded) 12.dp else 0.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center
        ) {
            if (selected && !isFocused) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(KinoSignal)
                )
                Spacer(modifier = Modifier.width(if (expanded) 9.dp else 4.dp))
            }
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = if (isFocused || selected) KinoIvory else KinoSlate,
                modifier = Modifier.size(22.dp)
            )
            if (expanded) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = tab.label,
                    style = KinoTypography.labelLarge.copy(
                        color = if (isFocused || selected) KinoIvory else KinoSlate,
                        fontWeight = if (isFocused || selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
