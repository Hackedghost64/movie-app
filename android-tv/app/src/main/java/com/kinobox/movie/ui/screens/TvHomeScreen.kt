package com.kinobox.movie.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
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
import com.kinobox.movie.data.local.WatchlistEntity
import com.kinobox.movie.ui.components.TechBadge
import com.kinobox.movie.ui.components.TvContinueWatchingCard
import com.kinobox.movie.ui.components.TvHeroButton
import com.kinobox.movie.ui.components.TvPosterCard
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSuccess
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TvHomeScreen(
    repository: KinoRepository,
    watchProgressDao: WatchProgressDao,
    activeFilter: String, // "ALL", "FILMS", "SERIES"
    contentFocusRequester: FocusRequester,
    onOpenDetail: (String) -> Unit,
    onPlaySubject: (SubjectItem) -> Unit,
    onResumePlayback: (WatchProgressEntity) -> Unit
) {
    val homeFeed by repository.homeFeed.collectAsState()
    val isLoading by repository.isHomeLoading.collectAsState()
    val homeError by repository.homeError.collectAsState()
    val watchHistory by watchProgressDao.observeRecent().collectAsState(initial = emptyList())
    val watchlist by repository.watchlistFlow.collectAsState(initial = emptyList())
    val feedbackList by repository.feedbackFlow.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    val heroCandidates = remember(homeFeed, activeFilter) {
        buildTvHeroPool(
            feedHero = homeFeed?.hero,
            rawSections = homeFeed?.sections.orEmpty(),
            activeFilter = activeFilter
        )
    }

    val sections = remember(homeFeed, activeFilter, watchHistory, watchlist, feedbackList) {
        curateTvSections(
            rawSections = homeFeed?.sections.orEmpty(),
            activeFilter = activeFilter,
            watchHistory = watchHistory,
            watchlist = watchlist,
            feedbackList = feedbackList
        )
    }

    val continueItems = remember(watchHistory, activeFilter) {
        if (activeFilter != "ALL") emptyList()
        else watchHistory.filter { KinoRecommender.shouldShowInContinueWatching(it) }
    }

    var spotlightCandidate by remember(activeFilter) { mutableStateOf<SubjectItem?>(null) }
    var activeSpotlight by remember(activeFilter) { mutableStateOf<SubjectItem?>(null) }
    var pendingRemoveProgress by remember { mutableStateOf<WatchProgressEntity?>(null) }
    val removeDialogFocusRequester = remember { FocusRequester() }

    // Seed initial spotlight when feed arrives
    LaunchedEffect(heroCandidates) {
        if (activeSpotlight == null && heroCandidates.isNotEmpty()) {
            activeSpotlight = heroCandidates.first()
        }
    }

    // Debounce spotlight updates during rapid D-pad scrolling so artwork glides smoothly
    LaunchedEffect(spotlightCandidate?.subjectId) {
        val candidate = spotlightCandidate ?: return@LaunchedEffect
        delay(95L)
        activeSpotlight = candidate
    }

    val currentSpotlight = activeSpotlight ?: heroCandidates.firstOrNull()
    val inWatchlist by repository.observeInWatchlist(currentSpotlight?.subjectId ?: "")
        .collectAsState(initial = false)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        if (isLoading && homeFeed == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = KinoSignal)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Loading Screenplay Catalog...",
                        style = KinoTypography.bodyMedium.copy(color = KinoSlate)
                    )
                }
            }
            return@BoxWithConstraints
        }

        if (homeFeed == null && homeError != null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = homeError ?: "Unable to reach Screenplay catalog",
                        style = KinoTypography.titleMedium.copy(color = KinoIvory)
                    )
                    TvHeroButton(
                        text = "Retry Connection",
                        icon = Icons.Rounded.Refresh,
                        isPrimary = true,
                        onClick = { repository.ensureHomeLoaded(forceRefresh = true) },
                        modifier = Modifier.focusRequester(contentFocusRequester)
                    )
                }
            }
            return@BoxWithConstraints
        }

        val spotlightHeight = (maxHeight * 0.45f).coerceIn(240.dp, 360.dp)

        Column(modifier = Modifier.fillMaxSize()) {
            // ── 1. Persistent Dynamic Netflix TV Spotlight Stage ─────────────
            if (currentSpotlight != null) {
                TvSpotlightStage(
                    item = currentSpotlight,
                    inWatchlist = inWatchlist,
                    stageTitle = when (activeFilter) {
                        "FILMS" -> "MOVIES"
                        "SERIES" -> "TV SHOWS"
                        else -> "FEATURED"
                    },
                    onPlay = { onPlaySubject(currentSpotlight) },
                    onMoreInfo = { onOpenDetail(currentSpotlight.subjectId) },
                    onToggleWatchlist = {
                        scope.launch { repository.toggleWatchlist(currentSpotlight, inWatchlist) }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(spotlightHeight)
                )
            }

            // ── 2. Scrollable Horizontal Netflix Swimlanes ──────────────────
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                var seededFirstFocus = false

                if (continueItems.isNotEmpty()) {
                    val attachFocusHere = !seededFirstFocus
                    seededFirstFocus = true
                    item(key = "row_continue_watching") {
                        TvSectionHeader(
                            title = "Continue Watching",
                            badge = "${continueItems.size}"
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(
                            modifier = Modifier.focusGroup(),
                            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(continueItems, key = { _, cw -> cw.key }) { idx, progress ->
                                val itemMod = if (attachFocusHere && idx == 0) {
                                    Modifier.focusRequester(contentFocusRequester)
                                } else Modifier

                                TvContinueWatchingCard(
                                    progress = progress,
                                    modifier = itemMod,
                                    onFocused = {
                                        val match = homeFeed?.sections?.asSequence()
                                            ?.flatMap { it.items.asSequence() }
                                            ?.firstOrNull { it.subjectId == progress.subjectId }
                                        spotlightCandidate = match ?: SubjectItem(
                                            subjectId = progress.subjectId,
                                            title = progress.title,
                                            coverUrl = progress.coverUrl,
                                            subjectType = progress.subjectType,
                                            description = if (progress.season > 0) {
                                                "Resume Season ${progress.season}, Episode ${progress.episode}"
                                            } else "Resume where you left off"
                                        )
                                    },
                                    onClick = { onResumePlayback(progress) },
                                    onMenuOrLongClick = { pendingRemoveProgress = progress }
                                )
                            }
                        }
                    }
                }

                sections.forEachIndexed { secIdx, section ->
                    val attachFocusHere = !seededFirstFocus
                    if (attachFocusHere) seededFirstFocus = true
                    val isTop10 = section.title.startsWith("Top 10")

                    item(key = "section_${activeFilter}_${secIdx}_${section.title}") {
                        TvSectionHeader(
                            title = section.title,
                            badge = if (isTop10) "TOP 10" else null
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(
                            modifier = Modifier.focusGroup(),
                            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(
                                items = section.items,
                                key = { _, item -> "${section.title}_${item.subjectId}" }
                            ) { idx, item ->
                                val itemMod = if (attachFocusHere && idx == 0) {
                                    Modifier.focusRequester(contentFocusRequester)
                                } else Modifier

                                TvPosterCard(
                                    item = item,
                                    rank = if (isTop10) idx + 1 else null,
                                    showTypeBadge = !isTop10,
                                    modifier = itemMod,
                                    onFocused = { spotlightCandidate = item },
                                    onClick = { onOpenDetail(item.subjectId) }
                                )
                            }
                        }
                    }
                }
            }
        }

        val targetRemove = pendingRemoveProgress
        if (targetRemove != null) {
            BackHandler {
                pendingRemoveProgress = null
                runCatching { contentFocusRequester.requestFocus() }
            }
            LaunchedEffect(targetRemove.key) {
                delay(40L)
                runCatching { removeDialogFocusRequester.requestFocus() }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 380.dp, max = 460.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF18181B))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = targetRemove.title,
                        style = KinoTypography.titleLarge.copy(
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (targetRemove.season > 0) {
                            "Season ${targetRemove.season} • Episode ${targetRemove.episode}"
                        } else {
                            "Continue Watching"
                        },
                        style = KinoTechMono.copy(color = KinoSlate, fontSize = 12.sp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    TvHeroButton(
                        text = "Remove from Continue Watching",
                        icon = Icons.Rounded.Delete,
                        isPrimary = true,
                        onClick = {
                            val key = targetRemove.key
                            pendingRemoveProgress = null
                            scope.launch {
                                watchProgressDao.deleteByKey(key)
                                delay(40L)
                                runCatching { contentFocusRequester.requestFocus() }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(removeDialogFocusRequester)
                    )
                    TvHeroButton(
                        text = "More Info",
                        icon = Icons.Rounded.Info,
                        onClick = {
                            val id = targetRemove.subjectId
                            pendingRemoveProgress = null
                            onOpenDetail(id)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TvHeroButton(
                        text = "Cancel",
                        icon = Icons.Rounded.Close,
                        onClick = {
                            pendingRemoveProgress = null
                            runCatching { contentFocusRequester.requestFocus() }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun TvSpotlightStage(
    item: SubjectItem,
    inWatchlist: Boolean,
    stageTitle: String,
    onPlay: () -> Unit,
    onMoreInfo: () -> Unit,
    onToggleWatchlist: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.background(KinoVoid)) {
        // Right-swept Backdrop Artwork with Crossfade
        Crossfade(
            targetState = item.backdropUrl.ifBlank { item.coverUrl },
            animationSpec = tween(220),
            label = "tvSpotlightBackdrop"
        ) { imageUrl ->
            Row(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.weight(0.28f))
                Box(modifier = Modifier.weight(0.72f).fillMaxHeight()) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Netflix Two-Axis Cinematic Gradient Scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to KinoVoid,
                        0.32f to KinoVoid,
                        0.66f to KinoVoid.copy(alpha = 0.72f),
                        1.0f to Color.Transparent
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to KinoVoid.copy(alpha = 0.28f),
                        0.60f to Color.Transparent,
                        1.0f to KinoVoid
                    )
                )
        )

        // Editorial Content & Focusable Action Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 36.dp, end = 36.dp, bottom = 14.dp, top = 16.dp)
                .widthIn(max = 560.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(KinoSignal)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (item.isSeries) "TV SERIES" else stageTitle,
                        style = KinoTechMono.copy(
                            color = KinoIvory,
                            fontWeight = FontWeight.Black,
                            fontSize = 10.sp
                        )
                    )
                }
                if (item.rating.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(0.8.dp, KinoGold.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = KinoGold,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = item.rating,
                            style = KinoTechMono.copy(color = KinoGold, fontSize = 11.sp)
                        )
                    }
                }
                if (item.releaseYear.isNotBlank()) {
                    TechBadge(text = item.releaseYear)
                }
                TechBadge(text = "1080P HD")
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = item.title,
                style = KinoTypography.displaySmall.copy(
                    color = KinoIvory,
                    fontWeight = FontWeight.Black,
                    fontSize = 30.sp,
                    lineHeight = 34.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (item.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = item.description,
                    style = KinoTypography.bodyMedium.copy(
                        color = KinoIvory.copy(alpha = 0.80f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TvHeroButton(
                    text = "Play",
                    icon = Icons.Rounded.PlayArrow,
                    isPrimary = true,
                    onClick = onPlay
                )
                TvHeroButton(
                    text = "More Info",
                    icon = Icons.Rounded.Info,
                    onClick = onMoreInfo
                )
                TvHeroButton(
                    text = if (inWatchlist) "In My List" else "My List",
                    icon = if (inWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                    accentIconColor = if (inWatchlist) KinoSuccess else KinoIvory,
                    activeBorderColor = if (inWatchlist) KinoSuccess.copy(alpha = 0.7f) else null,
                    onClick = onToggleWatchlist
                )
            }
        }
    }
}

@Composable
private fun TvSectionHeader(
    title: String,
    badge: String? = null
) {
    Row(
        modifier = Modifier.padding(horizontal = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = KinoTypography.titleLarge.copy(
                color = KinoIvory,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 19.sp
            )
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(KinoSurface)
                    .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badge,
                    style = KinoTechMono.copy(color = KinoSignal, fontSize = 10.sp)
                )
            }
        }
    }
}

private val TV_NOISE_SECTION_KEYWORDS = listOf(
    "spotlight",
    "short tv",
    "short drama",
    "free premium",
    "watch on tv",
    "get free",
    "promo"
)

private fun buildTvHeroPool(
    feedHero: SubjectItem?,
    rawSections: List<HomeSection>,
    activeFilter: String
): List<SubjectItem> {
    val cleanPool = rawSections
        .filter { sec ->
            val lower = sec.title.lowercase()
            sec.items.isNotEmpty() && TV_NOISE_SECTION_KEYWORDS.none { lower.contains(it) }
        }
        .flatMap { it.items }
        .distinctBy { it.subjectId }

    val filtered = when (activeFilter) {
        "FILMS" -> cleanPool.filter { !it.isSeries }
        "SERIES" -> cleanPool.filter { it.isSeries }
        else -> cleanPool
    }.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }

    return buildList {
        if (feedHero != null &&
            (activeFilter == "ALL" ||
                (activeFilter == "FILMS" && !feedHero.isSeries) ||
                (activeFilter == "SERIES" && feedHero.isSeries))
        ) {
            add(feedHero)
        }
        filtered.forEach { item ->
            if (none { it.subjectId == item.subjectId }) add(item)
        }
    }.take(10)
}

private fun curateTvSections(
    rawSections: List<HomeSection>,
    activeFilter: String,
    watchHistory: List<WatchProgressEntity>,
    watchlist: List<WatchlistEntity>,
    feedbackList: List<FeedbackEntity>
): List<HomeSection> {
    val cleanPool = rawSections
        .filter { sec ->
            val lower = sec.title.lowercase()
            sec.items.isNotEmpty() && TV_NOISE_SECTION_KEYWORDS.none { lower.contains(it) }
        }
        .flatMap { it.items }
        .distinctBy { it.subjectId }

    val seen = HashSet<String>()
    fun takeUnique(items: List<SubjectItem>, limit: Int = 16): List<SubjectItem> {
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
        excludeIds = emptySet(),
        limit = 14
    )

    return when (activeFilter) {
        "FILMS" -> buildList {
            personalRec?.let { rec ->
                val fresh = takeUnique(rec.items, 14)
                if (fresh.isNotEmpty()) add(HomeSection(rec.sectionTitle, fresh))
            }
            takeUnique(scopedPool.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }, 10)
                .takeIf { it.isNotEmpty() }?.let { add(HomeSection("Top 10 Movies", it)) }
            takeUnique(scopedPool.filter { it.hasGenre("action", "thriller", "crime", "adventure") })
                .takeIf { it.size >= 3 }?.let { add(HomeSection("Action & Thriller", it)) }
            takeUnique(scopedPool.filter { it.hasGenre("drama", "sci-fi", "comedy", "mystery", "fantasy") })
                .takeIf { it.size >= 3 }?.let { add(HomeSection("Drama, Sci-Fi & More", it)) }
            takeUnique(scopedPool, 20).takeIf { it.isNotEmpty() }
                ?.let { add(HomeSection("All Movies", it)) }
        }

        "SERIES" -> buildList {
            personalRec?.let { rec ->
                val fresh = takeUnique(rec.items, 14)
                if (fresh.isNotEmpty()) add(HomeSection(rec.sectionTitle, fresh))
            }
            takeUnique(scopedPool.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }, 10)
                .takeIf { it.isNotEmpty() }?.let { add(HomeSection("Top 10 TV Series", it)) }
            takeUnique(scopedPool, 16).takeIf { it.isNotEmpty() }
                ?.let { add(HomeSection("Binge-Worthy Series", it)) }
            takeUnique(scopedPool.filter { it.hasGenre("crime", "drama", "thriller", "sci-fi", "mystery") })
                .takeIf { it.size >= 3 }?.let { add(HomeSection("Crime, Drama & Sci-Fi", it)) }
        }

        else -> {
            val movies = cleanPool.filter { !it.isSeries }
            val series = cleanPool.filter { it.isSeries }
            buildList {
                personalRec?.let { rec ->
                    val fresh = takeUnique(rec.items, 14)
                    if (fresh.isNotEmpty()) add(HomeSection(rec.sectionTitle, fresh))
                }
                takeUnique(cleanPool.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }, 10)
                    .takeIf { it.size >= 4 }?.let { add(HomeSection("Top 10 Tonight", it)) }
                takeUnique(series, 16).takeIf { it.isNotEmpty() }
                    ?.let { add(HomeSection("Binge-Worthy Series", it)) }
                takeUnique(movies, 16).takeIf { it.isNotEmpty() }
                    ?.let { add(HomeSection("Trending Movies", it)) }
                takeUnique(cleanPool.filter { it.hasGenre("action", "thriller", "crime", "adventure") })
                    .takeIf { it.size >= 4 }?.let { add(HomeSection("Action & Thriller", it)) }
                takeUnique(cleanPool.filter { it.hasGenre("drama", "sci-fi", "comedy", "fantasy", "romance") })
                    .takeIf { it.size >= 4 }?.let { add(HomeSection("Drama, Sci-Fi & More", it)) }
            }
        }
    }
}
