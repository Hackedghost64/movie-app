package com.kinobox.movie.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.api.FuzzySearch
import com.kinobox.movie.data.api.KinoException
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.ui.components.TvFilterPill
import com.kinobox.movie.ui.components.TvFocusContainer
import com.kinobox.movie.ui.components.TvPosterCard
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSignal
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.delay

private val TV_KEYPAD_CHARS = listOf(
    "A", "B", "C", "D", "E", "F",
    "G", "H", "I", "J", "K", "L",
    "M", "N", "O", "P", "Q", "R",
    "S", "T", "U", "V", "W", "X",
    "Y", "Z", "1", "2", "3", "4",
    "5", "6", "7", "8", "9", "0"
)

@Composable
fun TvSearchScreen(
    api: MovieBoxApi,
    repository: KinoRepository,
    contentFocusRequester: FocusRequester,
    onOpenDetail: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf<Int?>(null) }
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

    // Instant local fuzzy match + debounced live MovieBox search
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

        delay(260L)
        try {
            val remote = api.search(keyword = trimmed, subjectType = selectedFilter)
            repository.indexSubjects(remote)
            val merged = (remote + instantFuzzy).distinctBy { it.subjectId }
            results = FuzzySearch.rankSearchCatalog(merged, trimmed)
        } catch (e: KinoException) {
            searchError = e.displayMessage
        } catch (e: Exception) {
            searchError = e.message
        } finally {
            isLoading = false
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        // ── Left Panel: Netflix-Style TV On-Screen Keyboard + Filters ───────
        Column(
            modifier = Modifier
                .width(310.dp)
                .fillMaxHeight()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Search",
                style = KinoTypography.headlineMedium.copy(
                    color = KinoIvory,
                    fontWeight = FontWeight.Black
                )
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Type with remote or keyboard", color = KinoSlate, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = KinoSignal) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = KinoSurface,
                    unfocusedContainerColor = KinoSurface,
                    focusedBorderColor = KinoIvory,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                    focusedTextColor = KinoIvory,
                    unfocusedTextColor = KinoIvory,
                    cursorColor = KinoSignal
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // Space / Backspace / Clear Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvKeyAction(
                    label = "SPACE",
                    icon = Icons.Rounded.SpaceBar,
                    modifier = Modifier.weight(1.4f),
                    onClick = { query += " " }
                )
                TvKeyAction(
                    label = "DEL",
                    icon = Icons.AutoMirrored.Rounded.Backspace,
                    modifier = Modifier.weight(1f),
                    onClick = { if (query.isNotEmpty()) query = query.dropLast(1) }
                )
                TvKeyAction(
                    label = "CLR",
                    icon = Icons.Rounded.Clear,
                    modifier = Modifier.weight(1f),
                    onClick = { query = "" }
                )
            }

            // 6x6 A-Z / 0-9 On-Screen TV Grid
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TV_KEYPAD_CHARS.chunked(6).forEachIndexed { rowIdx, rowChars ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rowChars.forEachIndexed { colIdx, ch ->
                            val keyMod = if (rowIdx == 0 && colIdx == 0) {
                                Modifier.weight(1f).focusRequester(contentFocusRequester)
                            } else Modifier.weight(1f)

                            TvFocusContainer(
                                modifier = keyMod.height(40.dp),
                                onClick = { query += ch.lowercase() },
                                shape = RoundedCornerShape(6.dp),
                                focusedScale = 1.08f
                            ) { isFocused ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(if (isFocused) KinoSignal else KinoSurface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = ch,
                                        style = KinoTypography.labelLarge.copy(
                                            color = KinoIvory,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Type Filter Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvFilterPill(
                    label = "All",
                    selected = selectedFilter == null,
                    onClick = { selectedFilter = null }
                )
                TvFilterPill(
                    label = "Movies",
                    selected = selectedFilter == 1,
                    onClick = { selectedFilter = 1 }
                )
                TvFilterPill(
                    label = "TV Shows",
                    selected = selectedFilter == 2,
                    onClick = { selectedFilter = 2 }
                )
            }
        }

        // ── Right Panel: Live Results or Popular Grid ───────────────────────
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .focusGroup()
        ) {
            val showingResults = query.trim().isNotEmpty()
            val displayList = if (showingResults) results else recommendedPool

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (showingResults) {
                        "Results for \"${query.trim()}\""
                    } else {
                        "Popular & Recommended"
                    },
                    style = KinoTypography.titleLarge.copy(
                        color = KinoIvory,
                        fontWeight = FontWeight.ExtraBold
                    )
                )
                if (displayList.isNotEmpty()) {
                    Text(
                        text = "${displayList.size} titles",
                        style = KinoTechMono.copy(color = KinoSlate, fontSize = 12.sp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            when {
                isLoading && displayList.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = KinoSignal)
                    }
                }
                searchError != null && displayList.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(searchError!!, style = KinoTypography.bodyMedium.copy(color = KinoGold))
                    }
                }
                displayList.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (showingResults) "No titles matched \"${query.trim()}\"" else "Loading recommendations...",
                            style = KinoTypography.bodyMedium.copy(color = KinoSlate)
                        )
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 136.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(displayList, key = { it.subjectId }) { item ->
                            TvPosterCard(
                                item = item,
                                onClick = { onOpenDetail(item.subjectId) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvKeyAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TvFocusContainer(
        modifier = modifier.height(38.dp),
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        focusedScale = 1.05f
    ) { isFocused ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isFocused) KinoSignal else KinoElevated),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = KinoIvory, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = KinoTechMono.copy(color = KinoIvory, fontWeight = FontWeight.Bold, fontSize = 10.sp)
            )
        }
    }
}
