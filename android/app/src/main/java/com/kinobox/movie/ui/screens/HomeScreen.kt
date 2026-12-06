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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kinobox.movie.data.KinoRecommender
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.api.HomeSection
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.local.FeedbackEntity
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

@OptIn(ExperimentalMaterial3Api::class)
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
    val feedbackList by repository.feedbackFlow.collectAsState(initial = emptyList())

    var activeFilter by rememberSaveable { mutableStateOf("ALL") } // ALL, FILMS, SERIES, MY_LIST
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var showCategorySheet by remember { mutableStateOf(false) }
    var quickActionItem by remember { mutableStateOf<SubjectItem?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        repository.ensureHomeLoaded()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to Color(0xFF1E1418),
                    0.35f to KinoVoid,
                    1.0f to KinoVoid
                )
            )
    ) {
        if (isLoading && feed == null) {
            HomeFeedSkeleton()
        } else {
            val rawSections = feed?.sections.orEmpty()
            val scopedRawSections = remember(rawSections, selectedCategory) {
                val cat = selectedCategory ?: return@remember rawSections
                rawSections.mapNotNull { sec ->
                    val matched = sec.items.filter { it.genre.contains(cat, ignoreCase = true) }
                    if (matched.isEmpty()) null else sec.copy(items = matched)
                }
            }
            val heroItems = remember(feed, activeFilter, watchlist, scopedRawSections) {
                buildHeroItems(feed?.hero, scopedRawSections, watchlist, activeFilter)
            }
            val heroIds = remember(heroItems) { heroItems.map { it.subjectId }.toSet() }
            val filteredSections = remember(scopedRawSections, activeFilter, heroIds, continueWatching, watchlist, feedbackList) {
                curateHomeSections(scopedRawSections, activeFilter, heroIds, continueWatching, watchlist, feedbackList)
            }
            val filteredContinueWatching = remember(continueWatching, activeFilter) {
                continueWatching
                    .filter { KinoRecommender.shouldShowInContinueWatching(it) }
                    .filter {
                        when (activeFilter) {
                            "FILMS" -> it.subjectType != 2 && it.subjectType != 7 && it.season == 0 && it.episode == 0
                            "SERIES" -> it.subjectType == 2 || it.subjectType == 7 || it.season > 0 || it.episode > 0
                            else -> true
                        }
                    }
            }
            val hasFeedContent = heroItems.isNotEmpty() || filteredSections.isNotEmpty() || watchlist.isNotEmpty()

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
                                KinoLogoMark(size = 24.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "SCREENPLAY",
                                    color = KinoIvory,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 2.5.sp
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
                                        .clip(KinoSquircleShape(14.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .border(0.8.dp, Color.White.copy(alpha = 0.18f), KinoSquircleShape(14.dp))
                                        .clickable {
                                            val pick = surprisePool.random()
                                            onOpenDetail(pick.subjectId)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "✦ Surprise Me",
                                        style = KinoTypography.labelSmall,
                                        color = KinoIvory.copy(alpha = 0.9f)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val chips = listOf(
                                "ALL" to "For You",
                                "FILMS" to "Movies",
                                "SERIES" to "Series",
                                "MY_LIST" to "My List"
                            )
                            items(chips) { (key, label) ->
                                val selected = activeFilter == key && selectedCategory == null
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        activeFilter = key
                                        selectedCategory = null
                                    },
                                    shape = KinoSquircleShape(18.dp),
                                    label = {
                                        Text(
                                            text = label,
                                            style = KinoTypography.labelLarge.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                            )
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White.copy(alpha = 0.14f),
                                        selectedLabelColor = KinoIvory,
                                        containerColor = Color.Transparent,
                                        labelColor = KinoIvory.copy(alpha = 0.72f)
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = Color.White.copy(alpha = 0.16f),
                                        selectedBorderColor = Color.White.copy(alpha = 0.45f)
                                    )
                                )
                            }
                            item {
                                val catSelected = selectedCategory != null
                                FilterChip(
                                    selected = catSelected,
                                    onClick = { showCategorySheet = true },
                                    shape = KinoSquircleShape(18.dp),
                                    label = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = selectedCategory ?: "Categories",
                                                style = KinoTypography.labelLarge.copy(
                                                    fontWeight = if (catSelected) FontWeight.SemiBold else FontWeight.Medium
                                                )
                                            )
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Icon(
                                                Icons.Default.KeyboardArrowDown,
                                                contentDescription = "Categories",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White.copy(alpha = 0.14f),
                                        selectedLabelColor = KinoIvory,
                                        containerColor = Color.Transparent,
                                        labelColor = KinoIvory.copy(alpha = 0.72f)
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = catSelected,
                                        borderColor = Color.White.copy(alpha = 0.16f),
                                        selectedBorderColor = Color.White.copy(alpha = 0.45f)
                                    )
                                )
                            }
                        }
                    }
                }

                // Swipeable compact G2-squircle Hero Spotlight Pager
                if (heroItems.isNotEmpty()) {
                    item(key = "hero_card") {
                        val pagerState = rememberPagerState(pageCount = { heroItems.size })
                        Column {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxWidth()
                            ) { page ->
                                val item = heroItems[page]
                                val itemInWatchlist = watchlist.any { it.subjectId == item.subjectId }
                                NetflixFramedHeroCard(
                                    hero = item,
                                    inWatchlist = itemInWatchlist,
                                    onOpenDetail = { onOpenDetail(item.subjectId) },
                                    onPlay = { onPlayHero(item) },
                                    onToggleWatchlist = {
                                        scope.launch {
                                            repository.toggleWatchlist(item, itemInWatchlist)
                                        }
                                    }
                                )
                            }
                            if (heroItems.size > 1) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp, bottom = 2.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    repeat(heroItems.size) { index ->
                                        val selected = pagerState.currentPage == index
                                        Box(
                                            modifier = Modifier
                                                .padding(horizontal = 3.dp)
                                                .height(4.dp)
                                                .width(if (selected) 18.dp else 6.dp)
                                                .clip(KinoSquircleShape(2.dp))
                                                .background(if (selected) KinoGold else KinoBorder)
                                        )
                                    }
                                }
                            }
                        }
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
                        Spacer(modifier = Modifier.height(14.dp))
                        SectionHeader(title = "Continue Watching")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filteredContinueWatching, key = { "cw_${it.key}" }) { progress ->
                                ContinueWatchingCard(
                                    item = progress,
                                    onClick = { onResumePlayback(progress) },
                                    onInfo = { onOpenDetail(progress.subjectId) },
                                    onRemove = {
                                        scope.launch { watchProgressDao.deleteByKey(progress.key) }
                                    }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(22.dp))
                    }
                }

                items(filteredSections, key = { it.title }) { section ->
                    val useWideCards = section.title == "Binge-Worthy Series" || section.title == "Popular Series"
                    val isTopTen = section.title.startsWith("Top 10")
                    SectionHeader(title = section.title)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (useWideCards) 12.dp else 10.dp)
                    ) {
                        if (isTopTen) {
                            items(section.items.size, key = { idx -> "${section.title}_${section.items[idx].subjectId}" }) { idx ->
                                RankedPosterCard(
                                    rank = idx + 1,
                                    item = section.items[idx],
                                    onClick = { onOpenDetail(section.items[idx].subjectId) }
                                )
                            }
                        } else {
                            items(section.items, key = { "${section.title}_${it.subjectId}" }) { subject ->
                                if (useWideCards) {
                                    LandscapeBackdropCard(
                                        item = subject,
                                        onClick = { onOpenDetail(subject.subjectId) }
                                    )
                                } else {
                                    CinemaPosterCard(
                                        item = subject,
                                        showTitle = false,
                                        onClick = { onOpenDetail(subject.subjectId) },
                                        onLongClick = { quickActionItem = subject }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(22.dp))
                }

                if (watchlist.isNotEmpty() && (activeFilter == "MY_LIST" || activeFilter == "ALL")) {
                    item(key = "my_list_row") {
                        SectionHeader(title = "My List")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(watchlist, key = { "wl_${it.subjectId}" }) { wl ->
                                val item = wl.toSubjectItem()
                                CinemaPosterCard(
                                    item = item,
                                    showTitle = false,
                                    onClick = { onOpenDetail(wl.subjectId) },
                                    onLongClick = { quickActionItem = item }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(22.dp))
                    }
                }
            }
        }

        if (showCategorySheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showCategorySheet = false },
                sheetState = sheetState,
                containerColor = KinoSurface
            ) {
                val categories = listOf(
                    null to "All Categories",
                    "Action" to "Action & Adventure",
                    "Thriller" to "Thriller & Suspense",
                    "Sci-Fi" to "Sci-Fi & Fantasy",
                    "Drama" to "Drama",
                    "Comedy" to "Comedy",
                    "Crime" to "Crime & Mystery",
                    "Romance" to "Romance"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Categories",
                        style = KinoTypography.titleLarge,
                        color = KinoIvory,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    for ((key, label) in categories) {
                        val isCurrent = selectedCategory == key
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KinoSquircleShape(10.dp))
                                .background(if (isCurrent) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                                .clickable {
                                    selectedCategory = key
                                    showCategorySheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = KinoTypography.bodyMedium,
                                color = if (isCurrent) KinoIvory else KinoIvory.copy(alpha = 0.8f)
                            )
                            if (isCurrent) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = KinoGold, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }

        quickActionItem?.let { item ->
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val isSaved = watchlist.any { it.subjectId == item.subjectId }
            ModalBottomSheet(
                onDismissRequest = { quickActionItem = null },
                sheetState = sheetState,
                containerColor = KinoSurface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = item.title, style = KinoTypography.titleLarge, color = KinoIvory, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(
                        item.releaseYear.takeIf { it.isNotBlank() },
                        if (item.isSeries) "Series" else "Movie",
                        item.genre.split(",").firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                        item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
                    ).joinToString("  ·  ")
                    if (meta.isNotBlank()) {
                        Text(text = meta, style = KinoTypography.bodySmall, color = KinoSlate)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                quickActionItem = null
                                onPlayHero(item)
                            },
                            shape = KinoSquircleShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = KinoIvory, contentColor = KinoVoid),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Play", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch { repository.toggleWatchlist(item, isSaved) }
                                quickActionItem = null
                            },
                            shape = KinoSquircleShape(8.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(if (isSaved) Icons.Default.Check else Icons.Default.Add, contentDescription = null, tint = KinoIvory, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isSaved) "In My List" else "My List", style = KinoTypography.labelLarge)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch { repository.setFeedback(item.subjectId, null, FeedbackEntity.SENTIMENT_LOVE) }
                                quickActionItem = null
                            },
                            shape = KinoSquircleShape(8.dp),
                            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(Icons.Default.FavoriteBorder, contentDescription = "Love", tint = KinoGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Love", style = KinoTypography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch { repository.setFeedback(item.subjectId, null, FeedbackEntity.SENTIMENT_LIKE) }
                                quickActionItem = null
                            },
                            shape = KinoSquircleShape(8.dp),
                            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(Icons.Default.ThumbUp, contentDescription = "Like", tint = KinoIvory, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Like", style = KinoTypography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch { repository.setFeedback(item.subjectId, null, FeedbackEntity.SENTIMENT_DISLIKE) }
                                quickActionItem = null
                            },
                            shape = KinoSquircleShape(8.dp),
                            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(Icons.Default.ThumbDown, contentDescription = "Dislike", tint = KinoSignal, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Dislike", style = KinoTypography.labelSmall)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            quickActionItem = null
                            onOpenDetail(item.subjectId)
                        },
                        shape = KinoSquircleShape(8.dp),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.18f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Episodes & More Info", style = KinoTypography.labelLarge)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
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
    val cardShape = KinoSquircleShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(390.dp)
            .clip(cardShape)
            .background(KinoSurface)
            .border(0.8.dp, Color.White.copy(alpha = 0.22f), cardShape)
            .clickable(onClick = onOpenDetail)
    ) {
        AsyncImage(
            model = hero.coverUrl.ifBlank { hero.backdropUrl },
            contentDescription = hero.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        0.72f to KinoVoid.copy(alpha = 0.52f),
                        1.0f to KinoVoid.copy(alpha = 0.96f)
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = hero.title,
                style = KinoTypography.headlineMedium,
                color = KinoIvory,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val runtimeText = hero.durationMinutes.takeIf { it > 0 }?.let { mins ->
                val h = mins / 60
                val m = mins % 60
                if (h > 0) "${h}h ${m}m" else "${m}m"
            }
            val meta = listOfNotNull(
                hero.releaseYear.takeIf { it.isNotBlank() },
                hero.genre.split(",").take(2).joinToString(" · ") { it.trim() }.takeIf { it.isNotBlank() },
                runtimeText,
                hero.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = meta,
                    style = KinoTypography.bodySmall,
                    color = KinoIvory.copy(alpha = 0.82f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPlay,
                    shape = KinoSquircleShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = KinoIvory, contentColor = KinoVoid),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Play", style = KinoTypography.labelLarge.copy(color = KinoVoid, fontWeight = FontWeight.Bold))
                }
                OutlinedButton(
                    onClick = onToggleWatchlist,
                    shape = KinoSquircleShape(6.dp),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.25f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White.copy(alpha = 0.14f),
                        contentColor = KinoIvory
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Icon(
                        if (inWatchlist) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = null,
                        tint = KinoIvory,
                        modifier = Modifier.size(18.dp)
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
            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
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
    onClick: () -> Unit,
    onInfo: () -> Unit,
    onRemove: () -> Unit
) {
    val fraction = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val shape = KinoSquircleShape(6.dp)

    Column(
        modifier = Modifier
            .width(114.dp)
            .clip(shape)
            .background(KinoSurface)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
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
                    .background(KinoVoid.copy(alpha = 0.22f))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(KinoVoid.copy(alpha = 0.72f))
                    .border(1.2.dp, Color.White.copy(alpha = 0.85f), androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Resume",
                    tint = KinoIvory,
                    modifier = Modifier.size(26.dp)
                )
            }
            val labelText = when {
                item.season > 0 || item.episode > 0 -> "S%d · E%d".format(item.season, item.episode)
                item.durationMs > 0L -> formatDurationMs(item.positionMs)
                else -> ""
            }
            if (labelText.isNotEmpty()) {
                Text(
                    text = labelText,
                    style = KinoTypography.labelSmall,
                    color = KinoIvory.copy(alpha = 0.9f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                )
            }
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            color = KinoSignal,
            trackColor = KinoElevated
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(KinoSurface)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onInfo),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "Details",
                    tint = KinoIvory.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove from Continue Watching",
                    tint = KinoIvory.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun RankedPosterCard(
    rank: Int,
    item: SubjectItem,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .width(136.dp)
            .height(196.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(114.dp)
        ) {
            CinemaPosterCard(
                item = item,
                onClick = onClick,
                cardWidth = 114.dp
            )
        }
        Text(
            text = rank.toString(),
            color = KinoIvory.copy(alpha = 0.28f),
            fontSize = 54.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 2.dp, bottom = 18.dp)
        )
    }
}

@Composable
private fun LandscapeBackdropCard(
    item: SubjectItem,
    onClick: () -> Unit
) {
    val shape = KinoSquircleShape(12.dp)
    Box(
        modifier = Modifier
            .width(228.dp)
            .height(128.dp)
            .clip(shape)
            .background(KinoSurface)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = item.backdropUrl.ifBlank { item.coverUrl },
            contentDescription = item.title,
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
                            KinoVoid.copy(alpha = 0.2f),
                            KinoVoid.copy(alpha = 0.9f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = item.title,
                style = KinoTypography.titleSmall,
                color = KinoIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = listOfNotNull(
                item.releaseYear.takeIf { it.isNotBlank() },
                item.genre.split(",").firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
            ).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = KinoTypography.bodySmall,
                    color = KinoSlate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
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

private fun buildHeroItems(
    feedHero: SubjectItem?,
    rawSections: List<HomeSection>,
    watchlist: List<com.kinobox.movie.data.local.WatchlistEntity>,
    activeFilter: String
): List<SubjectItem> {
    if (activeFilter == "MY_LIST") {
        return watchlist.take(5).map { it.toSubjectItem() }
    }
    val cleanPool = rawSections
        .filter { sec ->
            val lower = sec.title.lowercase()
            sec.items.isNotEmpty() && NOISE_SECTION_KEYWORDS.none { lower.contains(it) }
        }
        .flatMap { it.items }
        .distinctBy { it.subjectId }

    val filteredPool = when (activeFilter) {
        "FILMS" -> cleanPool.filter { !it.isSeries }
        "SERIES" -> cleanPool.filter { it.isSeries }
        else -> cleanPool
    }

    val withBackdrop = filteredPool
        .filter { it.backdropUrl.isNotBlank() || it.coverUrl.isNotBlank() }
        .sortedByDescending { (it.rating.toDoubleOrNull() ?: 0.0) }

    val picks = mutableListOf<SubjectItem>()
    if (feedHero != null && (activeFilter == "ALL" || (activeFilter == "FILMS" && !feedHero.isSeries) || (activeFilter == "SERIES" && feedHero.isSeries))) {
        picks += feedHero
    }
    if (activeFilter == "ALL") {
        val topMovie = withBackdrop.firstOrNull { !it.isSeries && picks.none { p -> p.subjectId == it.subjectId } }
        val topSeries = withBackdrop.firstOrNull { it.isSeries && picks.none { p -> p.subjectId == it.subjectId } }
        if (topMovie != null) picks += topMovie
        if (topSeries != null) picks += topSeries
    }
    for (item in withBackdrop) {
        if (picks.size >= 5) break
        if (picks.none { it.subjectId == item.subjectId }) {
            picks += item
        }
    }
    return picks
}

private fun curateHomeSections(
    rawSections: List<HomeSection>,
    activeFilter: String,
    heroIds: Set<String>,
    watchHistory: List<WatchProgressEntity>,
    watchlist: List<com.kinobox.movie.data.local.WatchlistEntity>,
    feedbackList: List<FeedbackEntity>
): List<HomeSection> {
    if (activeFilter == "MY_LIST") return emptyList()

    val cleanPool = rawSections
        .filter { sec ->
            val lower = sec.title.lowercase()
            sec.items.isNotEmpty() && NOISE_SECTION_KEYWORDS.none { lower.contains(it) }
        }
        .flatMap { it.items }
        .distinctBy { it.subjectId }
        .filter { it.subjectId !in heroIds }

    val seen = HashSet<String>()
    fun takeUnique(items: List<SubjectItem>, limit: Int = 14): List<SubjectItem> {
        val out = mutableListOf<SubjectItem>()
        for (item in items) {
            if (seen.add(item.subjectId)) {
                out += item
                if (out.size >= limit) break
            }
        }
        return out
    }

    fun SubjectItem.hasGenre(vararg keywords: String): Boolean {
        val g = genre.lowercase()
        return keywords.any { g.contains(it) }
    }

    val scopedPool = when (activeFilter) {
        "FILMS" -> cleanPool.filter { !it.isSeries }
        "SERIES" -> cleanPool.filter { it.isSeries }
        else -> cleanPool
    }

    val personalRec = KinoRecommender.recommend(
        candidates = scopedPool,
        watchHistory = watchHistory,
        watchlist = watchlist,
        feedback = feedbackList,
        excludeIds = heroIds,
        limit = 12
    )

    return when (activeFilter) {
        "FILMS" -> {
            val movies = scopedPool
            buildList {
                personalRec?.let { rec ->
                    val fresh = takeUnique(rec.items, 12)
                    if (fresh.isNotEmpty()) add(HomeSection(rec.sectionTitle, fresh))
                }
                takeUnique(movies.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }, 10).takeIf { it.isNotEmpty() }
                    ?.let { add(HomeSection("Top 10 Movies", it)) }
                takeUnique(movies.filter { it.hasGenre("action", "thriller", "crime", "adventure") }).takeIf { it.size >= 3 }
                    ?.let { add(HomeSection("Action & Thriller", it)) }
                takeUnique(movies.filter { it.hasGenre("drama", "sci-fi", "comedy", "mystery", "fantasy") }).takeIf { it.size >= 3 }
                    ?.let { add(HomeSection("Drama, Sci-Fi & More", it)) }
                if (isEmpty() && movies.isNotEmpty()) {
                    add(HomeSection("Movies", movies.take(16)))
                }
            }
        }
        "SERIES" -> {
            val series = scopedPool
            buildList {
                personalRec?.let { rec ->
                    val fresh = takeUnique(rec.items, 12)
                    if (fresh.isNotEmpty()) add(HomeSection(rec.sectionTitle, fresh))
                }
                takeUnique(series, 14).takeIf { it.isNotEmpty() }
                    ?.let { add(HomeSection("Popular Series", it)) }
                takeUnique(series.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }, 10).takeIf { it.size >= 3 }
                    ?.let { add(HomeSection("Top 10 Series", it)) }
                takeUnique(series.filter { it.hasGenre("crime", "drama", "thriller", "sci-fi", "mystery") }).takeIf { it.size >= 3 }
                    ?.let { add(HomeSection("Crime, Drama & Sci-Fi", it)) }
                if (isEmpty() && series.isNotEmpty()) {
                    add(HomeSection("Series", series.take(16)))
                }
            }
        }
        else -> {
            val movies = cleanPool.filter { !it.isSeries }
            val series = cleanPool.filter { it.isSeries }
            buildList {
                personalRec?.let { rec ->
                    val fresh = takeUnique(rec.items, 12)
                    if (fresh.isNotEmpty()) add(HomeSection(rec.sectionTitle, fresh))
                }
                takeUnique(
                    cleanPool.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 },
                    10
                ).takeIf { it.size >= 5 }?.let { add(HomeSection("Top 10 Tonight", it)) }
                takeUnique(series).takeIf { it.isNotEmpty() }
                    ?.let { add(HomeSection("Binge-Worthy Series", it)) }
                takeUnique(movies).takeIf { it.isNotEmpty() }
                    ?.let { add(HomeSection("Trending Movies", it)) }
                takeUnique(
                    cleanPool.filter { it.hasGenre("action", "thriller", "crime", "adventure") }
                ).takeIf { it.size >= 4 }?.let { add(HomeSection("Action & Thriller", it)) }
                takeUnique(
                    cleanPool.filter { it.hasGenre("drama", "sci-fi", "comedy", "fantasy", "romance") }
                ).takeIf { it.size >= 4 }?.let { add(HomeSection("Drama, Sci-Fi & More", it)) }
            }
        }
    }
}
