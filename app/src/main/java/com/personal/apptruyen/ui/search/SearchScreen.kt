package com.personal.apptruyen.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.ui.components.FadeInListItem
import com.personal.apptruyen.ui.components.ShimmerStoryCard
import com.personal.apptruyen.ui.components.StoryCardPremium
import com.personal.apptruyen.ui.components.rememberBoundedAnimatedKeys
import com.personal.apptruyen.ui.components.shouldTriggerLoadMore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onStoryClick: (String, String) -> Unit,
    initialQuery: String = "",
    onNavigateToSourceLogin: (String) -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
    val loginRequiredSources by viewModel.loginRequiredSources.collectAsStateWithLifecycle()
    val genres by viewModel.genres.collectAsStateWithLifecycle()
    var showFilterSheet by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val animatedKeys = rememberBoundedAnimatedKeys()

    // TextFieldValue giữ IME composition state cho tiếng Việt (telex/vni)
    var textFieldValue by remember { mutableStateOf(TextFieldValue(state.query.ifEmpty { initialQuery })) }
    LaunchedEffect(state.query) {
        if (state.query != textFieldValue.text) {
            textFieldValue = TextFieldValue(state.query)
        }
    }

    LaunchedEffect(initialQuery) {
        viewModel.initializeQueryIfNeeded(initialQuery)
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisibleItem =
                listState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index
            val totalItems = listState.layoutInfo.totalItemsCount
            shouldTriggerLoadMore(
                lastVisibleItemIndex = lastVisibleItem,
                totalItemsCount = totalItems,
                prefetchDistance = 3,
                isLoading = state.isLoading,
                isLoadingMore = state.isLoadingMore,
                canLoadMore = state.canLoadMore && (state.isFilterActive || state.hasSearched),
            )
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && state.results.isNotEmpty()) {
            viewModel.loadMoreFilterResults()
        }
    }

    val activeFilterCount =
        listOfNotNull(
            state.selectedGenre,
            if (state.chapterFilter != ChapterCountFilter.NONE) true else null,
            if (!state.completedOnly) true else null,
            if (state.activeSource == SourceIds.WIKIDICH && !state.maleOnly) true else null,
        ).size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tìm kiếm", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding(),
        ) {
            SearchBarRow(
                textFieldValue = textFieldValue,
                activeFilterCount = activeFilterCount,
                onTextFieldValueChange = {
                    textFieldValue = it
                    viewModel.onQueryChange(it.text)
                },
                onClearText = {
                    textFieldValue = TextFieldValue("")
                    viewModel.onQueryChange("")
                },
                onSearch = {
                    viewModel.onQueryChange(textFieldValue.text)
                    viewModel.search()
                },
                onOpenFilter = { showFilterSheet = true },
            )

            ActiveFilterChipsRow(
                state = state,
                onOpenFilter = { showFilterSheet = true },
                onApplyFilters = { genre, chapterFilter, completedOnly, maleOnly ->
                    viewModel.applyAllFilters(genre, chapterFilter, completedOnly, maleOnly)
                },
            )

            WikidichLoginBanner(
                visible = loginRequiredSources.contains("wikidich"),
                onLoginClick = { onNavigateToSourceLogin("wikidich") },
                onDismiss = { viewModel.dismissLoginPrompt("wikidich") },
            )

            val isEditingNewQuery = !state.hasSearched || textFieldValue.text.trim() != state.submittedQuery
            val showSuggestions =
                searchSuggestions.isNotEmpty() && textFieldValue.text.isNotBlank() && isEditingNewQuery
            SearchAutocompleteDropdown(
                visible = showSuggestions,
                suggestions = searchSuggestions,
                onSuggestionClick = { suggestion ->
                    textFieldValue = TextFieldValue(suggestion)
                    viewModel.onQueryChange(suggestion)
                    viewModel.search()
                },
            )

            if (state.results.isNotEmpty()) {
                val summary =
                    buildString {
                        if (state.submittedQuery.isBlank() && state.isFilterActive) {
                            append("Hiển thị ${state.results.size} truyện")
                        } else {
                            append("Tìm thấy ${state.results.size} truyện")
                        }
                        if (!state.completedOnly) {
                            append(" • Cả đang ra")
                        } else {
                            append(" • Full")
                        }
                        state.selectedGenre?.let { append(" • ${it.name}") }
                        if (state.chapterFilter != ChapterCountFilter.NONE) {
                            append(" • ${state.chapterFilter.label} chương")
                        }
                    }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            when {
                state.isLoading -> {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        repeat(4) {
                            ShimmerStoryCard()
                        }
                    }
                }
                state.error != null && state.results.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = state.error ?: "",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(32.dp),
                            )
                            OutlinedButton(
                                onClick = {
                                    if (state.submittedQuery.isNotBlank()) {
                                        viewModel.search()
                                    } else {
                                        viewModel.applyAllFilters(
                                            genre = state.selectedGenre,
                                            chapterFilter = state.chapterFilter,
                                            completedOnly = state.completedOnly,
                                            maleOnly = state.maleOnly,
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Thử lại")
                            }
                        }
                    }
                }
                state.results.isNotEmpty() -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            items = state.results,
                            key = { _, it -> "${it.sourceId}:${it.id}" },
                            contentType = { _, _ -> "story_list_card" },
                        ) { index, story ->
                            val storyKey = "${story.sourceId}:${story.id}"
                            FadeInListItem(
                                itemKey = storyKey,
                                animatedKeys = animatedKeys,
                                durationMillis = 220,
                                delayMillis = (index % 8) * 30,
                            ) {
                                StoryCardPremium(
                                    story = story,
                                    onClick = { onStoryClick(story.id, story.url) },
                                )
                            }
                        }

                        if (state.isLoadingMore) {
                            item(key = "loading_more", contentType = "loading_more") {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        strokeWidth = 3.dp,
                                    )
                                }
                            }
                        }

                        val loadMoreErr = state.loadMoreError
                        if (loadMoreErr != null) {
                            item(key = "load_more_error", contentType = "load_more_error") {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 16.dp, horizontal = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = loadMoreErr,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        textAlign = TextAlign.Center,
                                    )
                                    OutlinedButton(
                                        onClick = { viewModel.retryLoadMore() },
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text("Thử lại")
                                    }
                                }
                            }
                        }
                    }
                }
                !state.hasSearched && recentSearches.isNotEmpty() -> {
                    FilterPromptSection(onFilterClick = { showFilterSheet = true })
                    SearchHistorySection(
                        searches = recentSearches,
                        onSearchClick = { viewModel.searchFromHistory(it) },
                        onDeleteItem = { viewModel.deleteHistoryItem(it) },
                        onClearAll = { viewModel.clearHistory() },
                    )
                }
                !state.hasSearched -> {
                    FilterPromptSection(onFilterClick = { showFilterSheet = true })
                }
                state.hasSearched -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                "Không tìm thấy kết quả",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        FilterBottomSheet(
            activeSource = state.activeSource,
            hasKeyword = textFieldValue.text.trim().isNotBlank(),
            genres = genres,
            selectedGenre = state.selectedGenre,
            chapterFilter = state.chapterFilter,
            completedOnly = state.completedOnly,
            maleOnly = state.maleOnly,
            onSelectSource = { viewModel.selectSource(it) },
            onDismiss = { showFilterSheet = false },
            onApply = { genre, chapterFilter, completedOnly, maleOnly ->
                showFilterSheet = false
                viewModel.applyAllFilters(genre, chapterFilter, completedOnly, maleOnly)
            },
            onClearAll = {
                showFilterSheet = false
                viewModel.clearAllFilters()
            },
        )
    }
}
