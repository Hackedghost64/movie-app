package com.kinobox.movie.data

import com.kinobox.movie.data.api.HomeFeed
import com.kinobox.movie.data.api.KinoException
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SeasonInfo
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.data.local.CacheDao
import com.kinobox.movie.data.local.CachedFeedEntity
import com.kinobox.movie.data.local.CachedSubjectEntity
import com.kinobox.movie.data.local.FeedbackDao
import com.kinobox.movie.data.local.FeedbackEntity
import com.kinobox.movie.data.local.FeedCacheSerializer
import com.kinobox.movie.data.local.WatchlistDao
import com.kinobox.movie.data.local.WatchlistEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class SubjectDetailBundle(
    val subject: SubjectItem?,
    val seasons: List<SeasonInfo>,
    val error: String? = null
)

class KinoRepository(
    private val api: MovieBoxApi,
    private val cacheDao: CacheDao,
    private val watchlistDao: WatchlistDao,
    private val feedbackDao: FeedbackDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val detailMemoryCache = ConcurrentHashMap<String, SubjectDetailBundle>()

    private val _homeFeed = MutableStateFlow<HomeFeed?>(null)
    val homeFeed: StateFlow<HomeFeed?> = _homeFeed.asStateFlow()

    private val _isHomeLoading = MutableStateFlow(true)
    val isHomeLoading: StateFlow<Boolean> = _isHomeLoading.asStateFlow()

    private val _homeError = MutableStateFlow<String?>(null)
    val homeError: StateFlow<String?> = _homeError.asStateFlow()

    private val _suggestions = MutableStateFlow<List<SubjectItem>>(emptyList())
    val suggestions: StateFlow<List<SubjectItem>> = _suggestions.asStateFlow()

    private val _searchCatalog = MutableStateFlow<List<SubjectItem>>(emptyList())
    val searchCatalog: StateFlow<List<SubjectItem>> = _searchCatalog.asStateFlow()

    @Volatile
    private var feedLoadedOnce = false
    @Volatile
    private var homeLoadJob: Job? = null
    @Volatile
    private var suggestionsJob: Job? = null

    val watchlistFlow: Flow<List<WatchlistEntity>> = watchlistDao.observeAll()
    val feedbackFlow: Flow<List<FeedbackEntity>> = feedbackDao.observeAll()

    fun observeInWatchlist(subjectId: String): Flow<Boolean> = watchlistDao.observeExists(subjectId)

    fun observeFeedback(subjectId: String): Flow<Int?> = feedbackDao.observeSentiment(subjectId)

    suspend fun setFeedback(subjectId: String, currentSentiment: Int?, targetSentiment: Int) {
        if (currentSentiment == targetSentiment) {
            feedbackDao.remove(subjectId)
        } else {
            feedbackDao.upsert(FeedbackEntity(subjectId = subjectId, sentiment = targetSentiment))
        }
    }

    suspend fun toggleWatchlist(item: SubjectItem, currentlyInList: Boolean) {
        if (currentlyInList) {
            watchlistDao.remove(item.subjectId)
        } else {
            watchlistDao.add(
                WatchlistEntity(
                    subjectId = item.subjectId,
                    title = item.title,
                    coverUrl = item.coverUrl,
                    backdropUrl = item.backdropUrl,
                    subjectType = item.subjectType,
                    releaseYear = item.releaseYear,
                    rating = item.rating
                )
            )
        }
    }

    fun ensureHomeLoaded(forceRefresh: Boolean = false) {
        if (feedLoadedOnce && !forceRefresh && _homeFeed.value != null) return
        if (homeLoadJob?.isActive == true && !forceRefresh) return
        homeLoadJob?.cancel()
        homeLoadJob = scope.launch {
            // 1. Read Room disk cache first (< 30ms cold start!)
            if (_homeFeed.value == null) {
                val cached = cacheDao.getFeed("home_tab_2")?.let { FeedCacheSerializer.fromJson(it.payloadJson) }
                    ?: cacheDao.getFeed("home_tab_1")?.let { FeedCacheSerializer.fromJson(it.payloadJson)?.let(::sanitizeCachedFeed) }
                if (cached != null && (cached.hero != null || cached.sections.isNotEmpty())) {
                    _homeFeed.value = cached
                    _isHomeLoading.value = false
                    val cachedItems = buildList {
                        cached.hero?.let(::add)
                        cached.sections.forEach { addAll(it.items) }
                    }
                    indexSubjects(cachedItems, persistToDb = false)
                } else {
                    _isHomeLoading.value = true
                }
            }

            // 2. If cold start has no disk cache, race fast search-rank/v2 (~0.4s) so user isn't stuck on skeleton
            val fastFallbackJob = if (_homeFeed.value == null) {
                launch {
                    runCatching { api.getTrendingSuggestions() }.getOrNull()?.let { fastItems ->
                        if (_homeFeed.value == null && fastItems.isNotEmpty()) {
                            _homeFeed.value = HomeFeed(
                                hero = fastItems.firstOrNull(),
                                sections = listOf(com.kinobox.movie.data.api.HomeSection("Trending Now", fastItems))
                            )
                            _isHomeLoading.value = false
                        }
                    }
                }
            } else null

            // 3. Refresh full live feed in background
            _homeError.value = null
            try {
                val fresh = api.getHomeTab(tabId = 1, version = "0")
                fastFallbackJob?.cancel()
                _homeFeed.value = fresh
                feedLoadedOnce = true
                cacheDao.upsertFeed(
                    CachedFeedEntity(
                        cacheKey = "home_tab_2",
                        payloadJson = FeedCacheSerializer.toJson(fresh)
                    )
                )
                val allSubjects = buildList {
                    fresh.hero?.let(::add)
                    fresh.sections.forEach { addAll(it.items) }
                }.distinctBy { it.subjectId }
                if (allSubjects.isNotEmpty()) {
                    indexSubjects(allSubjects, persistToDb = true)
                }
            } catch (e: KinoException) {
                _homeError.value = e.displayMessage
            } catch (e: Exception) {
                _homeError.value = e.message ?: "Unable to reach MovieBox reel"
            } finally {
                _isHomeLoading.value = false
            }
        }
    }

    private fun sanitizeCachedFeed(feed: HomeFeed): HomeFeed {
        fun isClean(item: SubjectItem): Boolean {
            if (item.subjectType == 7) return false
            val text = "${item.title} ${item.genre}".lowercase()
            return !Regex("(erotic|aiadult|18\\+|hentai|porn|nsfw|onlyfans|softcore|\\b(sex|xxx|xx|nude|ecchi|adult)\\b)").containsMatchIn(text)
        }
        val cleanSections = feed.sections.mapNotNull { sec ->
            val items = sec.items.filter(::isClean)
            if (items.isEmpty()) null else sec.copy(items = items)
        }
        val cleanHero = feed.hero?.takeIf(::isClean) ?: cleanSections.firstOrNull()?.items?.firstOrNull()
        return HomeFeed(hero = cleanHero, sections = cleanSections)
    }

    fun indexSubjects(items: List<SubjectItem>, persistToDb: Boolean = true) {
        if (items.isEmpty()) return
        val map = LinkedHashMap<String, SubjectItem>(_searchCatalog.value.size + items.size)
        for (existing in _searchCatalog.value) {
            map[existing.subjectId] = existing
        }
        for (incoming in items) {
            val prev = map[incoming.subjectId]
            map[incoming.subjectId] = if (prev == null) {
                incoming
            } else {
                prev.copy(
                    coverUrl = incoming.coverUrl.ifBlank { prev.coverUrl },
                    backdropUrl = incoming.backdropUrl.ifBlank { prev.backdropUrl },
                    releaseYear = incoming.releaseYear.ifBlank { prev.releaseYear },
                    rating = incoming.rating.ifBlank { prev.rating },
                    genre = incoming.genre.ifBlank { prev.genre },
                    description = incoming.description.ifBlank { prev.description },
                    detailPath = incoming.detailPath.ifBlank { prev.detailPath },
                    hasResource = incoming.hasResource || prev.hasResource,
                    isRelatedSuggestion = incoming.isRelatedSuggestion && prev.isRelatedSuggestion
                )
            }
        }
        _searchCatalog.value = map.values.toList()
        if (persistToDb) {
            scope.launch {
                runCatching {
                    cacheDao.upsertSubjects(items.distinctBy { it.subjectId }.map { CachedSubjectEntity.from(it) })
                }
            }
        }
    }

    fun ensureSuggestionsLoaded() {
        if (_suggestions.value.isNotEmpty() || suggestionsJob?.isActive == true) return
        suggestionsJob = scope.launch {
            val cachedLocal = cacheDao.getRecentSubjects().map { it.toSubjectItem() }
            if (cachedLocal.isNotEmpty()) {
                if (_suggestions.value.isEmpty()) {
                    _suggestions.value = cachedLocal
                }
                indexSubjects(cachedLocal, persistToDb = false)
            }
            runCatching { api.getTrendingSuggestions() }.getOrNull()?.let { list ->
                if (list.isNotEmpty()) {
                    _suggestions.value = list
                    indexSubjects(list, persistToDb = true)
                }
            }
        }
    }

    fun peekSubjectSync(subjectId: String): SubjectDetailBundle? {
        detailMemoryCache[subjectId]?.let { return it }
        val fromFeed = _homeFeed.value?.let { feed ->
            if (feed.hero?.subjectId == subjectId) feed.hero
            else feed.sections.asSequence().flatMap { it.items.asSequence() }.firstOrNull { it.subjectId == subjectId }
        }
        val fromPool = fromFeed
            ?: _suggestions.value.firstOrNull { it.subjectId == subjectId }
            ?: _searchCatalog.value.firstOrNull { it.subjectId == subjectId }
        return fromPool?.let { SubjectDetailBundle(subject = it, seasons = emptyList()) }
    }

    suspend fun getDetailFast(subjectId: String): SubjectDetailBundle {
        // 1. Instant memory hit (< 1ms)
        detailMemoryCache[subjectId]?.let { cached ->
            if (cached.subject != null && cached.subject.description.isNotBlank()) {
                return cached
            }
        }

        // 2. Room disk cache hit (< 15ms)
        val disk = cacheDao.getSubject(subjectId)
        val diskBundle = disk?.let {
            SubjectDetailBundle(subject = it.toSubjectItem(), seasons = it.toSeasons())
        }
        if (diskBundle != null && diskBundle.subject != null &&
            diskBundle.subject.description.isNotBlank() &&
            (!diskBundle.subject.isSeries || diskBundle.seasons.isNotEmpty())
        ) {
            detailMemoryCache[subjectId] = diskBundle
            return diskBundle
        }

        // 3. Network fetch + persist synopsis/seasons to cache
        return try {
            val detail = api.getSubjectDetail(subjectId) ?: diskBundle?.subject
            val seasons = if (detail?.isSeries == true) {
                runCatching { api.getSeasonInfo(subjectId) }.getOrDefault(diskBundle?.seasons.orEmpty())
            } else {
                emptyList()
            }
            if (detail != null) {
                cacheDao.upsertSubject(CachedSubjectEntity.from(detail, seasons))
            }
            SubjectDetailBundle(subject = detail, seasons = seasons).also {
                if (detail != null) detailMemoryCache[subjectId] = it
            }
        } catch (e: KinoException) {
            diskBundle ?: SubjectDetailBundle(null, emptyList(), e.displayMessage)
        } catch (e: Exception) {
            diskBundle ?: SubjectDetailBundle(null, emptyList(), e.message ?: "Failed to load details")
        }
    }
}
