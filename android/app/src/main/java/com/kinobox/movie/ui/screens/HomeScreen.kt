package com.kinobox.movie.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.api.HomeSection
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.local.WatchProgressDao
import com.kinobox.movie.data.local.WatchProgressEntity
import com.kinobox.movie.ui.components.CinemaPosterCard
import com.kinobox.movie.ui.components.HomeFeedSkeleton
import com.kinobox.movie.ui.components.KinoLogoMark
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.components.formatDurationMs
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSquircleShape
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    repository: KinoRepository,
    watchProgressDao: WatchProgressDao,
    listState: LazyListState = rememberLazyListState(),
    onOpenDetail: (String) -> Unit,
    onPlayHero: (SubjectItem) -> Unit,
    onResumePlayback: (WatchProgressEntity) -> Unit
) {
    val feed by repository.homeFeed.collectAsState()
    val isLoading by repository.isHomeLoading.collectAsState()
    val errorMsg by repository.homeError.collectAsState()
    val continueWatching by watchProgressDao.observeRecent().collectAsState(initial = emptyList())
    val watchlist by repository.watchlistFlow.collectAsState(initial = emptyList())

    var activeFilter by rememberSaveable { mutableStateOf("ALL") } // ALL, FILMS, SERIES, MY_LIST
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        repository.ensureHomeLoaded()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        if (isLoading && feed == null) {
            HomeFeedSkeleton()
        } else {
            val rawSections = feed?.sections.orEmpty()
            val filteredSections = remember(rawSections, activeFilter) {
                curateHomeSections(rawSections, activeFilter)
            }
            val filteredContinueWatching = remember(continueWatching, activeFilter) {
                when (activeFilter) {
                    "FILMS" -> continueWatching.filter {
                        it.subjectType != 2 && it.subjectType != 7 && it.season == 0 && it.episode == 0
                    }
                    "SERIES" -> continueWatching.filter {
                        it.subjectType == 2 || it.subjectType == 7 || it.season > 0 || it.episode > 0
                    }
                    else -> continueWatching
                }
            }
            val heroItem = remember(feed, activeFilter, watchlist) {
                when (activeFilter) {
                    "FILMS" -> filteredSections.firstOrNull()?.items?.firstOrNull() ?: feed?.hero
                    "SERIES" -> filteredSections.firstOrNull()?.items?.firstOrNull() ?: feed?.hero
                    "MY_LIST" -> watchlist.firstOrNull()?.toSubjectItem()
                    else -> feed?.hero ?: rawSections.firstOrNull()?.items?.firstOrNull()
                }
            }
            val inWatchlist = heroItem != null && watchlist.any { it.subjectId == heroItem.subjectId }
            val hasFeedContent = heroItem != null || filteredSections.isNotEmpty() || watchlist.isNotEmpty()

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 18.dp)
            ) {
                // Netflix 2026-style minimal top header + category pills
                item(key = "header_bar") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                KinoLogoMark(size = 26.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "KINOBOX",
                                    color = KinoIvory,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 2.sp
                                )
                            }
                            val surprisePool = remember(filteredSections, rawSections) {
                                val pool = filteredSections.flatMap { it.items }.ifEmpty { rawSections.flatMap { it.items } }
                                val highRated = pool.filter { (it.rating.toDoubleOrNull() ?: 0.0) >= 6.8 }
                                (if (highRated.isNotEmpty()) highRated else pool).distinctBy { it.subjectId }
                            }
                            if (surprisePool.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .clip(KinoSquircleShape(10.dp))
                                        .background(KinoGold.copy(alpha = 0.14f))
                                        .border(0.8.dp, KinoGold.copy(alpha = 0.55f), KinoSquircleShape(10.dp))
                                        .clickable {
                                            val pick = surprisePool.random()
                                            onOpenDetail(pick.subjectId)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "✦ SURPRISE ME",
                                        style = KinoTechMono.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = KinoGold
                                    )
                                }
                            } else {
                                Text(
                                    text = "STREAM · SAVE",
                                    style = KinoTechMono,
                                    color = KinoSlate
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val chips = listOf(
                                "ALL" to "For You",
                                "FILMS" to "Movies",
                                "SERIES" to "Series",
                                "MY_LIST" to "My List"
                            )
                            items(chips) { (key, label) ->
                                val selected = activeFilter == key
                                FilterChip(
                                    selected = selected,
                                    onClick = { activeFilter = key },
                                    shape = KinoSquircleShape(14.dp),
                                    label = {
                                        Text(
                                            text = label,
                                            style = KinoTypography.labelLarge
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = KinoIvory,
                                        selectedLabelColor = KinoVoid,
                                        containerColor = KinoElevated,
                                        labelColor = KinoIvory
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = KinoBorder,
                                        selectedBorderColor = KinoIvory
                                    )
                                )
                            }
                        }
                    }
                }

                // Netflix-style compact framed G2-squircle Hero Poster Card
                if (heroItem != null) {
                    item(key = "hero_card") {
                        NetflixFramedHeroCard(
                            hero = heroItem,
                            inWatchlist = inWatchlist,
                            onOpenDetail = { onOpenDetail(heroItem.subjectId) },
                            onPlay = { onPlayHero(heroItem) },
                            onToggleWatchlist = {
                                scope.launch {
                                    repository.toggleWatchlist(heroItem, inWatchlist)
                                }
                            }
                        )
                    }
                }

                if (!hasFeedContent && errorMsg != null) {
                    item(key = "error_card") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .clip(KinoSquircleShape(14.dp))
                                .background(KinoSurface)
                                .border(1.dp, KinoSignal.copy(alpha = 0.45f), KinoSquircleShape(14.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = errorMsg ?: "ERR_API_HTTP: Feed unavailable",
                                style = KinoTypography.bodyMedium,
                                color = KinoSignal
                            )
                            Button(
                                onClick = { repository.ensureHomeLoaded(forceRefresh = true) },
                                shape = KinoSquircleShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                            }
                        }
                    }
                }

                if (watchlist.isNotEmpty()) {
                    item(key = "my_list_row") {
                        SectionHeader(title = "My List")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(watchlist, key = { "wl_${it.subjectId}" }) { wl ->
                                CinemaPosterCard(
                                    item = wl.toSubjectItem(),
                                    onClick = { onOpenDetail(wl.subjectId) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }

                if (activeFilter == "MY_LIST" && watchlist.isEmpty()) {
                    item(key = "my_list_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .clip(KinoSquircleShape(16.dp))
                                .background(KinoSurface)
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Your My List is empty", style = KinoTypography.titleMedium, color = KinoIvory)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Tap + My List on any movie or series to save it here.", style = KinoTypography.bodySmall, color = KinoSlate)
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = { activeFilter = "ALL" },
                                    shape = KinoSquircleShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid)
                                ) {
                                    Text("Browse Titles", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                                }
                            }
                        }
                    }
                }

                if (filteredContinueWatching.isNotEmpty() && activeFilter != "MY_LIST") {
                    item(key = "continue_row") {
                        SectionHeader(title = "Continue Watching")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(filteredContinueWatching, key = { "cw_${it.key}" }) { progress ->
                                ContinueWatchingCard(
                                    item = progress,
                                    onClick = { onResumePlayback(progress) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }

                items(filteredSections, key = { it.title }) { section ->
                    SectionHeader(title = section.title)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(section.items, key = { "${section.title}_${it.subjectId}" }) { subject ->
                            CinemaPosterCard(
                                item = subject,
                                onClick = { onOpenDetail(subject.subjectId) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun NetflixFramedHeroCard(
    hero: SubjectItem,
    inWatchlist: Boolean,
    onOpenDetail: () -> Unit,
    onPlay: () -> Unit,
    onToggleWatchlist: () -> Unit
) {
    val cardShape = KinoSquircleShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .height(220.dp)
            .clip(cardShape)
            .background(KinoSurface)
            .border(1.dp, KinoBorder, cardShape)
            .clickable(onClick = onOpenDetail)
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
                            Color.Transparent,
                            KinoVoid.copy(alpha = 0.28f),
                            KinoVoid.copy(alpha = 0.94f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Text(
                text = hero.title,
                style = KinoTypography.titleLarge,
                color = KinoIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOfNotNull(
                hero.releaseYear.takeIf { it.isNotBlank() },
                hero.genre.split(",").firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                hero.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = meta, style = KinoTechMono, color = KinoSlate, maxLines = 1)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPlay,
                    shape = KinoSquircleShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = KinoIvory, contentColor = KinoVoid),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Play", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                }
                OutlinedButton(
                    onClick = onToggleWatchlist,
                    shape = KinoSquircleShape(10.dp),
                    border = BorderStroke(1.dp, KinoBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = KinoElevated.copy(alpha = 0.9f),
                        contentColor = KinoIvory
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                ) {
                    Icon(
                        if (inWatchlist) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = null,
                        tint = if (inWatchlist) KinoGold else KinoIvory,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (inWatchlist) "In My List" else "My List",
                        style = KinoTypography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = KinoTypography.titleMedium,
            color = KinoIvory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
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
    val shape = KinoSquircleShape(12.dp)

    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(shape)
            .background(KinoSurface)
            .border(0.8.dp, KinoBorder, shape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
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
                    .background(KinoVoid.copy(alpha = 0.25f))
            )
            val badge = when {
                item.season > 0 || item.episode > 0 -> "S%02d·E%02d".format(item.season, item.episode)
                item.subjectType == 2 || item.subjectType == 7 -> "SERIES"
                else -> "FILM"
            }
            TechBadge(
                text = badge,
                accent = KinoGold,
                background = KinoVoid.copy(alpha = 0.84f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
            )
            val timeLabel = if (item.durationMs > 0L) {
                "${formatDurationMs(item.positionMs)} / ${formatDurationMs(item.durationMs)}"
            } else {
                formatDurationMs(item.positionMs)
            }
            TechBadge(
                text = timeLabel,
                accent = KinoIvory,
                background = KinoVoid.copy(alpha = 0.84f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp),
            color = KinoGold,
            trackColor = KinoElevated
        )
        Text(
            text = item.title,
            style = KinoTypography.bodySmall,
            color = KinoIvory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

private val NOISE_SECTION_KEYWORDS = listOf(
    "spotlight",
    "short tv",
    "short drama",
    "free premium",
    "watch on tv",
    "get free",
    "promo"
)

private fun curateHomeSections(
    rawSections: List<HomeSection>,
    activeFilter: String
): List<HomeSection> {
    if (activeFilter == "MY_LIST") return emptyList()

    val cleanSections = rawSections.filter { sec ->
        val lower = sec.title.lowercase()
        sec.items.isNotEmpty() && NOISE_SECTION_KEYWORDS.none { lower.contains(it) }
    }

    val seen = HashSet<String>()

    return when (activeFilter) {
        "FILMS" -> {
            val result = mutableListOf<HomeSection>()
            for (sec in cleanSections) {
                val movies = sec.items.filter { !it.isSeries && seen.add(it.subjectId) }
                if (movies.size >= 3) {
                    result += sec.copy(items = movies.take(18))
                }
                if (result.size >= 4) break
            }
            if (result.isEmpty()) {
                val allMovies = cleanSections.flatMap { it.items }.filter { !it.isSeries }.distinctBy { it.subjectId }
                if (allMovies.isNotEmpty()) listOf(HomeSection("Top Movies", allMovies.take(18))) else emptyList()
            } else result
        }
        "SERIES" -> {
            val result = mutableListOf<HomeSection>()
            for (sec in cleanSections) {
                val series = sec.items.filter { it.isSeries && seen.add(it.subjectId) }
                if (series.size >= 3) {
                    result += sec.copy(items = series.take(18))
                }
                if (result.size >= 4) break
            }
            if (result.isEmpty()) {
                val allSeries = cleanSections.flatMap { it.items }.filter { it.isSeries }.distinctBy { it.subjectId }
                if (allSeries.isNotEmpty()) listOf(HomeSection("Popular Series", allSeries.take(18))) else emptyList()
            } else result
        }
        else -> {
            val allUnique = cleanSections.flatMap { it.items }.distinctBy { it.subjectId }
            val topMovies = allUnique.filter { !it.isSeries }.take(16)
            val popularSeries = allUnique.filter { it.isSeries }.take(16)

            val result = mutableListOf<HomeSection>()
            if (topMovies.isNotEmpty()) {
                topMovies.forEach { seen.add(it.subjectId) }
                result += HomeSection("Top Movies", topMovies)
            }
            if (popularSeries.isNotEmpty()) {
                popularSeries.forEach { seen.add(it.subjectId) }
                result += HomeSection("Popular Series", popularSeries)
            }
            for (sec in cleanSections) {
                if (result.size >= 4) break
                val fresh = sec.items.filter { seen.add(it.subjectId) }
                if (fresh.size >= 4) {
                    result += sec.copy(items = fresh.take(16))
                }
            }
            result
        }
    }
}
