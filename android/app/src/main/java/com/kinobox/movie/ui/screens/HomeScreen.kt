package com.kinobox.movie.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kinobox.movie.data.api.HomeFeed
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.local.WatchProgressDao
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.ui.components.CinemaPosterCard
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.components.formatDurationMs
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid

@Composable
fun HomeScreen(
    api: MovieBoxApi,
    watchProgressDao: WatchProgressDao,
    onOpenDetail: (String) -> Unit,
    onResumePlayback: (WatchProgressEntity) -> Unit
) {
    var feed by remember { mutableStateOf<HomeFeed?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val continueWatching by watchProgressDao.observeRecent().collectAsState(initial = emptyList())

    LaunchedEffect(Unit) {
        isLoading = true
        errorMsg = null
        try {
            feed = api.getHomeTab(tabId = 1, version = "0")
        } catch (e: Exception) {
            errorMsg = e.message ?: "Unable to reach MovieBox reel"
        } finally {
            isLoading = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        if (isLoading && feed == null) {
            CircularProgressIndicator(
                color = KinoGold,
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                feed?.hero?.let { hero ->
                    item {
                        HeroSpotlight(hero = hero, onClick = { onOpenDetail(hero.subjectId) })
                    }
                }

                if (errorMsg != null && feed == null) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(KinoSurface)
                                .border(1.dp, KinoSignal.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(16.dp)
                        ) {
                            Text(
                                text = errorMsg ?: "Network error",
                                style = KinoTypography.bodyMedium,
                                color = KinoSignal
                            )
                        }
                    }
                }

                if (continueWatching.isNotEmpty()) {
                    item {
                        SectionHeader(title = "CONTINUE WATCHING")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(continueWatching, key = { it.key }) { progress ->
                                ContinueWatchingCard(
                                    item = progress,
                                    onClick = { onResumePlayback(progress) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }

                val sections = feed?.sections.orEmpty()
                items(sections, key = { it.title }) { section ->
                    SectionHeader(title = section.title.uppercase())
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(section.items, key = { "${section.title}_${it.subjectId}" }) { subject ->
                            CinemaPosterCard(
                                item = subject,
                                onClick = { onOpenDetail(subject.subjectId) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(22.dp))
                }
            }
        }
    }
}

@Composable
private fun HeroSpotlight(hero: SubjectItem, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = hero.backdropUrl.ifBlank { hero.coverUrl },
            contentDescription = hero.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            KinoVoid.copy(alpha = 0.25f),
                            KinoVoid.copy(alpha = 0.6f),
                            KinoVoid
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 16.dp, vertical = 18.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TechBadge(text = "35MM FEATURED", accent = KinoGold)
                if (hero.releaseYear.isNotBlank()) {
                    TechBadge(text = hero.releaseYear, accent = KinoIvory)
                }
                if (hero.rating.isNotBlank()) {
                    TechBadge(text = "★ ${hero.rating}", accent = KinoGold)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = hero.title,
                style = KinoTypography.displaySmall,
                color = KinoIvory,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (hero.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = hero.description,
                    style = KinoTypography.bodySmall,
                    color = KinoSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = KinoGold,
                    contentColor = KinoVoid
                ),
                shape = RoundedCornerShape(6.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "OPEN REEL", style = KinoTechMono.copy(color = KinoVoid))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(14.dp)
                .background(KinoGold)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = KinoTechMono,
            color = KinoIvory
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    item: WatchProgressEntity,
    onClick: () -> Unit
) {
    val fraction = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier
            .width(196.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(KinoSurface)
            .border(1.dp, KinoBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .background(KinoElevated)
        ) {
            AsyncImage(
                model = item.coverUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KinoVoid.copy(alpha = 0.3f))
            )
            val badge = if (item.season > 0 || item.episode > 0) {
                "S%02d·E%02d".format(item.season, item.episode)
            } else {
                "FILM"
            }
            TechBadge(
                text = badge,
                accent = KinoGold,
                background = KinoVoid.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            )
            TechBadge(
                text = formatDurationMs(item.positionMs),
                accent = KinoIvory,
                background = KinoVoid.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            color = KinoGold,
            trackColor = KinoElevated
        )
        Text(
            text = item.title,
            style = KinoTypography.bodyMedium,
            color = KinoIvory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}
