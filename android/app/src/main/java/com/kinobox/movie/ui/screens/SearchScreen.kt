package com.kinobox.movie.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.api.SubjectItem
import com.kinobox.movie.ui.components.CinemaPosterCard
import com.kinobox.movie.ui.theme.KinoBorder
import com.kinobox.movie.ui.theme.KinoElevated
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(
    api: MovieBoxApi,
    onOpenDetail: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf<Int?>(null) } // null = All, 1 = Movies, 2 = Series
    var results by remember { mutableStateOf<List<SubjectItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun runSearch() {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            isLoading = true
            try {
                results = api.search(keyword = trimmed, subjectType = selectedFilter)
            } catch (_: Exception) {
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(selectedFilter) {
        if (query.isNotBlank()) runSearch()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
            .padding(top = 16.dp)
    ) {
        Text(
            text = "CATALOGUE SEARCH",
            style = KinoTechMono,
            color = KinoGold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search films, series, directors…", color = KinoSlate) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = KinoGold) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { runSearch() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = KinoSurface,
                unfocusedContainerColor = KinoSurface,
                focusedBorderColor = KinoGold,
                unfocusedBorderColor = KinoBorder,
                focusedTextColor = KinoIvory,
                unfocusedTextColor = KinoIvory
            ),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val filters = listOf(null to "ALL", 1 to "FILMS", 2 to "SERIES")
            filters.forEach { (type, label) ->
                val selected = selectedFilter == type
                FilterChip(
                    selected = selected,
                    onClick = { selectedFilter = type },
                    label = { Text(label, style = KinoTechMono) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = KinoGold,
                        selectedLabelColor = KinoVoid,
                        containerColor = KinoElevated,
                        labelColor = KinoSlate
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(modifier = Modifier.fillMaxSize()) {
            if (isLoading) {
                CircularProgressIndicator(color = KinoGold, modifier = Modifier.align(Alignment.Center))
            } else if (results.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "Enter a title to search the archive." else "No reels matched \"$query\".",
                    style = KinoTypography.bodyMedium,
                    color = KinoSlate,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(results, key = { it.subjectId }) { item ->
                        CinemaPosterCard(
                            item = item,
                            onClick = { onOpenDetail(item.subjectId) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
