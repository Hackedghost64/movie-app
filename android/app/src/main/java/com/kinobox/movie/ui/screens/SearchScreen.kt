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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.api.FuzzySearch
import com.kinobox.movie.data.api.KinoException
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.ui.components.CinemaPosterCard
import com.kinobox.movie.ui.components.KinoShimmerBrush
import com.kinobox.movie.ui.components.TechBadge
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(
    api: MovieBoxApi,
    repository: KinoRepository,
    onOpenDetail: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf<Int?>(null) } // null = All, 1 = Movies, 2 = Series
    var results by remember { mutableStateOf<List<SubjectItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    val suggestions by repository.suggestions.collectAsState()
    val homeFeed by repository.homeFeed.collectAsState()
    val searchCatalog by repository.searchCatalog.collectAsState()
    val focusManager = LocalFocusManager.current

    val recommendedPool = remember(searchCatalog, suggestions, homeFeed, selectedFilter) {
        val base = buildList {
            addAll(searchCatalog)
            addAll(suggestions)
            homeFeed?.sections?.forEach { addAll(it.items) }
        }.distinctBy { it.subjectId }
        val filtered = when (selectedFilter) {
            1 -> base.filter { !it.isSeries }
            2 -> base.filter { it.isSeries }
            else -> base
        }
        val hasPlayable = filtered.any { it.hasResource }
        if (hasPlayable) filtered.filter { it.hasResource } else filtered
    }

    LaunchedEffect(Unit) {
        repository.ensureSuggestionsLoaded()
    }

    // Netflix-style instant <50ms local fuzzy match + live remote search merge
    LaunchedEffect(query, selectedFilter) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            results = emptyList()
            searchError = null
            isLoading = false
            return@LaunchedEffect
        }
        val instantFuzzy = FuzzySearch.filterAndRank(recommendedPool, trimmed)
        results = instantFuzzy
        searchError = null
        isLoading = instantFuzzy.isEmpty()

        delay(240L)
        try {
            val remote = api.search(keyword = trimmed, subjectType = selectedFilter)
            repository.indexSubjects(remote)
            val merged = (remote + instantFuzzy).distinctBy { it.subjectId }
            val ranked = FuzzySearch.rankSearchCatalog(merged, trimmed)
            results = ranked
            if (ranked.isEmpty()) {
                searchError = null
            }
        } catch (e: KinoException) {
            searchError = e.displayMessage
        } catch (e: Exception) {
            searchError = e.message
        } finally {
            isLoading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
            .padding(top = 12.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search movies, shows, genres…", color = KinoSlate) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = KinoGold) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = KinoSlate)
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = KinoSurface,
                unfocusedContainerColor = KinoSurface,
                focusedBorderColor = KinoGold,
                unfocusedBorderColor = KinoBorder,
                focusedTextColor = KinoIvory,
                unfocusedTextColor = KinoIvory
            ),
            shape = KinoSquircleShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val filters = listOf(null to "All", 1 to "Movies", 2 to "Series")
            items(filters) { (type, label) ->
                val selected = selectedFilter == type
                FilterChip(
                    selected = selected,
                    onClick = { selectedFilter = type },
                    shape = KinoSquircleShape(18.dp),
                    label = { Text(label, style = KinoTypography.labelLarge) },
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
            val quickTags = listOf("Action", "Hindi", "Sci-Fi", "Thriller", "Comedy")
            items(quickTags) { tag ->
                val tagSelected = query.equals(tag, ignoreCase = true)
                FilterChip(
                    selected = tagSelected,
                    onClick = { query = tag },
                    shape = KinoSquircleShape(18.dp),
                    label = { Text(tag, style = KinoTypography.bodySmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color.White.copy(alpha = 0.14f),
                        selectedLabelColor = KinoIvory,
                        containerColor = Color.Transparent,
                        labelColor = KinoIvory.copy(alpha = 0.72f)
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = tagSelected,
                        borderColor = Color.White.copy(alpha = 0.16f),
                        selectedBorderColor = Color.White.copy(alpha = 0.45f)
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                query.isBlank() -> {
                    // Netflix-style pre-search Recommended Movies & Shows
                    if (recommendedPool.isEmpty()) {
                        SearchSkeletonList()
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Text(
                                    text = "Recommended Shows & Movies",
                                    style = KinoTypography.titleMedium,
                                    color = KinoIvory
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                            items(recommendedPool.take(25), key = { it.subjectId }) { item ->
                                RecommendedSearchRow(item = item, onClick = { onOpenDetail(item.subjectId) })
                            }
                        }
                    }
                }
                isLoading && results.isEmpty() -> {
                    SearchSkeletonList()
                }
                results.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = searchError ?: "No titles matched \"$query\"",
                            style = KinoTypography.titleMedium,
                            color = if (searchError != null) KinoSignal else KinoIvory
                        )
                        Text(
                            text = "Try a shorter keyword or reset your filters.",
                            style = KinoTypography.bodySmall,
                            color = KinoSlate
                        )
                        Button(
                            onClick = {
                                query = ""
                                selectedFilter = null
                            },
                            shape = KinoSquircleShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = KinoGold, contentColor = KinoVoid)
                        ) {
                            Text("Show Recommendations", style = KinoTypography.labelLarge.copy(color = KinoVoid))
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(results, key = { it.subjectId }) { item ->
                            CinemaPosterCard(
                                item = item,
                                onClick = { onOpenDetail(item.subjectId) },
                                showTitle = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecommendedSearchRow(
    item: SubjectItem,
    onClick: () -> Unit
) {
    val shape = KinoSquircleShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = item.backdropUrl.ifBlank { item.coverUrl },
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(128.dp)
                .height(72.dp)
                .clip(KinoSquircleShape(8.dp))
                .background(KinoSurface)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = KinoTypography.titleSmall,
                color = KinoIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOfNotNull(
                if (item.isSeries) "Series" else "Movie",
                item.releaseYear.takeIf { it.isNotBlank() },
                item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = meta,
                    style = KinoTypography.bodySmall,
                    color = KinoSlate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .padding(start = 8.dp)
                .size(34.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.25f), androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = "Open",
                tint = KinoIvory,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SearchSkeletonList() {
    val brush = KinoShimmerBrush()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        repeat(6) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .clip(KinoSquircleShape(12.dp))
                    .background(brush)
            )
        }
    }
}

