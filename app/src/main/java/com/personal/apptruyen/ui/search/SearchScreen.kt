package com.personal.apptruyen.ui.search

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.ui.components.ShimmerStoryCard
import com.personal.apptruyen.ui.components.StoryCardPremium

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    // TextFieldValue giữ IME composition state cho tiếng Việt (telex/vni)
    var textFieldValue by remember { mutableStateOf(TextFieldValue(initialQuery)) }
    // Sync từ ViewModel → local (khi clear, history click)
    LaunchedEffect(state.query) {
        if (state.query != textFieldValue.text) {
            textFieldValue = TextFieldValue(state.query)
        }
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            viewModel.onQueryChange(initialQuery)
            viewModel.search()
        }
    }

    // Infinity scroll for filter results
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisibleItem =
                listState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index ?: 0
            val totalItems = listState.layoutInfo.totalItemsCount
            lastVisibleItem >= totalItems - 3 &&
                !state.isLoading &&
                !state.isLoadingMore &&
                state.canLoadMore &&
                (state.isFilterActive || state.hasSearched)
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && state.results.isNotEmpty()) {
            viewModel.loadMoreFilterResults()
        }
    }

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
            // ─── Search bar with inline filter button ───
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 2.dp,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                ) {
                    TextField(
                        value = textFieldValue,
                        onValueChange = { textFieldValue = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text(
                                "Nhập tên truyện...",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingIcon = {
                            if (textFieldValue.text.isNotBlank()) {
                                IconButton(onClick = {
                                    textFieldValue = TextFieldValue("")
                                    viewModel.onQueryChange("")
                                }) {
                                    Icon(
                                        Icons.Default.Clear,
                                        contentDescription = "Xóa",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions =
                            KeyboardActions(onSearch = {
                                viewModel.onQueryChange(textFieldValue.text)
                                viewModel.search()
                            }),
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                        shape = RoundedCornerShape(16.dp),
                    )
                }

                // Filter button — badge indicates active filter count
                // Badge: completedOnly=true và maleOnly=true là default, chỉ tính khi tắt (=false)
                val activeFilterCount =
                    listOfNotNull(
                        state.selectedGenre,
                        if (state.chapterFilter != ChapterCountFilter.NONE) true else null,
                        if (!state.completedOnly) true else null, // Tắt Full = active filter
                        if (state.activeSource == SourceIds.WIKIDICH && !state.maleOnly) true else null, // Tắt Truyện nam = active filter
                    ).size

                BadgedBox(
                    badge = {
                        if (activeFilterCount > 0) {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) {
                                Text("$activeFilterCount")
                            }
                        }
                    },
                ) {
                    FilledTonalIconButton(
                        onClick = { showFilterSheet = true },
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors =
                            IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor =
                                    if (activeFilterCount > 0) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    },
                            ),
                    ) {
                        Icon(
                            Icons.Default.Tune,
                            contentDescription = "Bộ lọc",
                            tint =
                                if (activeFilterCount > 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }

            // ─── Active source & filter chips (compact, dismissible) ───
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val activeSourceLabel = SourceIds.SOURCE_LABELS[state.activeSource] ?: state.activeSource
                AssistChip(
                    onClick = { showFilterSheet = true },
                    label = { Text("Nguồn: $activeSourceLabel", style = MaterialTheme.typography.labelSmall) },
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.height(28.dp),
                )
                state.selectedGenre?.let { genre ->
                    InputChip(
                        selected = true,
                        onClick = {
                            viewModel.applyAllFilters(
                                genre = null,
                                chapterFilter = state.chapterFilter,
                                completedOnly = state.completedOnly,
                                maleOnly = state.maleOnly,
                            )
                        },
                        label = { Text(genre.name, style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Bỏ thể loại",
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.height(28.dp),
                    )
                }
                if (state.chapterFilter != ChapterCountFilter.NONE) {
                    InputChip(
                        selected = true,
                        onClick = {
                            viewModel.applyAllFilters(
                                genre = state.selectedGenre,
                                chapterFilter = ChapterCountFilter.NONE,
                                completedOnly = state.completedOnly,
                                maleOnly = state.maleOnly,
                            )
                        },
                        label = { Text(state.chapterFilter.label, style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Bỏ lọc số chương",
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.height(28.dp),
                    )
                }
                if (!state.completedOnly) {
                    // User đã tắt Full → hiện chip "Cả đang ra" để dismiss
                    InputChip(
                        selected = true,
                        onClick = {
                            viewModel.applyAllFilters(
                                genre = state.selectedGenre,
                                chapterFilter = state.chapterFilter,
                                completedOnly = true, // Reset về default
                                maleOnly = state.maleOnly,
                            )
                        },
                        label = { Text("Cả đang ra", style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Bật lại lọc Full",
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.height(28.dp),
                    )
                }
                if (state.activeSource == SourceIds.WIKIDICH && !state.maleOnly) {
                    InputChip(
                        selected = true,
                        onClick = {
                            viewModel.applyAllFilters(
                                genre = state.selectedGenre,
                                chapterFilter = state.chapterFilter,
                                completedOnly = state.completedOnly,
                                maleOnly = true,
                            )
                        },
                        label = { Text("Cả truyện nữ/khác", style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Bật lại lọc truyện nam",
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.height(28.dp),
                    )
                }
            }

            // ─── Wikidich Login Required Banner ───
            AnimatedVisibility(
                visible = loginRequiredSources.contains("wikidich"),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Card(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    colors =
                        CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Default.AccountCircle,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Wikidich yêu cầu đăng nhập",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "Đăng nhập tài khoản Wikidich để xem đầy đủ kết quả tìm kiếm.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(
                            onClick = { onNavigateToSourceLogin("wikidich") },
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                    contentColor = MaterialTheme.colorScheme.onTertiary,
                                ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("Đăng nhập", style = MaterialTheme.typography.labelMedium)
                        }
                        IconButton(
                            onClick = { viewModel.dismissLoginPrompt("wikidich") },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Đóng",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            // ─── Autocomplete suggestions dropdown ───
            val showSuggestions =
                searchSuggestions.isNotEmpty() && textFieldValue.text.isNotBlank() && !state.hasSearched
            AnimatedVisibility(
                visible = showSuggestions,
                enter = fadeIn(tween(200)) + expandVertically(tween(200)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(150)),
            ) {
                Surface(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column {
                        searchSuggestions.forEach { suggestion ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = Color.Transparent,
                                onClick = {
                                    textFieldValue = TextFieldValue(suggestion)
                                    viewModel.onQueryChange(suggestion)
                                    viewModel.search()
                                },
                            ) {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Default.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = suggestion,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ─── Results summary ───
            if (state.results.isNotEmpty()) {
                val summary =
                    buildString {
                        append("Tìm thấy ${state.results.size} truyện")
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

            // ─── Content area ───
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
                                modifier = Modifier.padding(32.dp),
                            )
                            OutlinedButton(
                                onClick = { viewModel.search() },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Thử lại")
                            }
                        }
                    }
                }
                state.results.isNotEmpty() -> {
                    val animatedKeys = remember { mutableSetOf<String>() }
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(state.results, key = { _, it -> "${it.sourceId}:${it.id}" }) { index, story ->
                            val storyKey = "${story.sourceId}:${story.id}"
                            val alreadyAnimated = remember(storyKey) { storyKey in animatedKeys }
                            var visible by remember(storyKey) { mutableStateOf(alreadyAnimated) }
                            LaunchedEffect(storyKey) {
                                animatedKeys.add(storyKey)
                                visible = true
                            }

                            AnimatedVisibility(
                                visible = visible,
                                enter =
                                    fadeIn(tween(250, delayMillis = (index % 10) * 40)) +
                                        slideInVertically(
                                            initialOffsetY = { 50 },
                                            animationSpec = tween(300, delayMillis = (index % 10) * 40),
                                        ),
                            ) {
                                StoryCardPremium(
                                    story = story,
                                    onClick = { onStoryClick(story.id, story.url) },
                                )
                            }
                        }

                        // Loading more indicator
                        if (state.isLoadingMore) {
                            item {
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
                    }
                }
                // Search history
                !state.hasSearched && recentSearches.isNotEmpty() -> {
                    FilterPromptSection(
                        onFilterClick = { showFilterSheet = true },
                    )
                    SearchHistorySection(
                        searches = recentSearches,
                        onSearchClick = { viewModel.searchFromHistory(it) },
                        onDeleteItem = { viewModel.deleteHistoryItem(it) },
                        onClearAll = { viewModel.clearHistory() },
                    )
                }
                // Empty initial state
                !state.hasSearched -> {
                    FilterPromptSection(
                        onFilterClick = { showFilterSheet = true },
                    )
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

    // ─── Unified Filter Bottom Sheet ───
    if (showFilterSheet) {
        FilterBottomSheet(
            activeSource = state.activeSource,
            hasKeyword = state.query.trim().isNotBlank(),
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

/**
 * Unified filter bottom sheet — contains active source, chapter count, status, audience (Wikidich maleOnly), and genre filters.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterBottomSheet(
    activeSource: String,
    hasKeyword: Boolean,
    genres: List<Genre>,
    selectedGenre: Genre?,
    chapterFilter: ChapterCountFilter,
    completedOnly: Boolean,
    maleOnly: Boolean,
    onSelectSource: (String) -> Unit,
    onDismiss: () -> Unit,
    onApply: (Genre?, ChapterCountFilter, Boolean, Boolean) -> Unit,
    onClearAll: () -> Unit,
) {
    // Local state so user can adjust before applying
    var localGenre by remember { mutableStateOf(selectedGenre) }
    var localChapterFilter by remember { mutableStateOf(chapterFilter) }
    var localCompleted by remember { mutableStateOf(completedOnly) }
    var localMaleOnly by remember { mutableStateOf(maleOnly) }

    LaunchedEffect(genres, selectedGenre) {
        if (localGenre != null && genres.none { it.slug == localGenre?.slug }) {
            localGenre = selectedGenre
        }
    }

    // completedOnly=true và maleOnly=true là default → chỉ tính active filter khi user TẮT (=false)
    val hasAnyFilter =
        localGenre != null ||
            localChapterFilter != ChapterCountFilter.NONE ||
            !localCompleted ||
            (activeSource == SourceIds.WIKIDICH && !localMaleOnly)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
        ) {
            // Title
            Text(
                text = "Bộ lọc",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 20.dp),
            )

            // ─── Section 0: Active Source ───
            Text(
                text = "Nguồn truyện",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SourceIds.ORDERED_SOURCES.forEach { sourceId ->
                    val label = SourceIds.SOURCE_LABELS[sourceId] ?: sourceId
                    FilterChip(
                        selected = activeSource == sourceId,
                        onClick = { onSelectSource(sourceId) },
                        label = {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                        },
                        shape = RoundedCornerShape(20.dp),
                        border = null,
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(16.dp))

            // ─── Section 1: Chapter count ───
            Text(
                text = "Số chương",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ChapterCountFilter.entries.forEach { option ->
                    FilterChip(
                        selected = localChapterFilter == option,
                        onClick = {
                            localChapterFilter =
                                if (localChapterFilter == option && option != ChapterCountFilter.NONE) {
                                    ChapterCountFilter.NONE
                                } else {
                                    option
                                }
                        },
                        label = {
                            Text(option.label, style = MaterialTheme.typography.labelMedium)
                        },
                        shape = RoundedCornerShape(20.dp),
                        border = null,
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(16.dp))

            // ─── Section 2: Status ───
            Text(
                text = "Trạng thái",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            FilterChip(
                selected = localCompleted,
                onClick = { localCompleted = !localCompleted },
                label = {
                    Text("Chỉ truyện Full", style = MaterialTheme.typography.labelMedium)
                },
                shape = RoundedCornerShape(20.dp),
                border = null,
                colors =
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ),
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(16.dp))

            // ─── Section 3: Audience (Wikidich) ───
            if (activeSource == SourceIds.WIKIDICH) {
                Text(
                    text = "Đối tượng độc giả (Wikidich)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                FilterChip(
                    selected = localMaleOnly,
                    onClick = { localMaleOnly = !localMaleOnly },
                    label = {
                        Text("Truyện nam", style = MaterialTheme.typography.labelMedium)
                    },
                    leadingIcon =
                        if (localMaleOnly) {
                            {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                    shape = RoundedCornerShape(20.dp),
                    border = null,
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                )

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(16.dp))
            }

            // ─── Section 4: Genre ───
            Text(
                text = "Thể loại",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            if (activeSource != SourceIds.WIKIDICH && hasKeyword) {
                Text(
                    text = "Lưu ý: Nguồn này chỉ lọc theo thể loại khi không nhập từ khóa",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                genres.forEach { genre ->
                    FilterChip(
                        selected = localGenre?.slug == genre.slug,
                        onClick = {
                            localGenre = if (localGenre?.slug == genre.slug) null else genre
                        },
                        label = {
                            Text(genre.name, style = MaterialTheme.typography.labelMedium)
                        },
                        shape = RoundedCornerShape(20.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // ─── Apply button ───
            Button(
                onClick = { onApply(localGenre, localChapterFilter, localCompleted, localMaleOnly) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Áp dụng bộ lọc", style = MaterialTheme.typography.labelLarge)
            }

            // ─── Clear all button ───
            if (hasAnyFilter) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onClearAll,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text("Xóa tất cả bộ lọc", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun FilterPromptSection(onFilterClick: () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalButton(
            onClick = onFilterClick,
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
        ) {
            Icon(
                Icons.Default.FilterList,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                "Lọc Truyện",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = "Tìm kiếm theo tên truyện hoặc chọn thể loại.\nKết hợp từ khóa + bộ lọc để tìm chi tiết.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SearchHistorySection(
    searches: List<String>,
    onSearchClick: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onClearAll: () -> Unit,
) {
    var showClearConfirmDialog by remember { mutableStateOf(false) }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Tìm kiếm gần đây",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { showClearConfirmDialog = true }) {
            Text("Xóa tất cả", style = MaterialTheme.typography.labelSmall)
        }
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Xóa toàn bộ lịch sử") },
            text = {
                Text("Bạn có chắc chắn muốn xóa toàn bộ lịch sử tìm kiếm không? Hành động này không thể hoàn tác.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAll()
                        showClearConfirmDialog = false
                    },
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                ) {
                    Text("Xóa tất cả")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(searches, key = { it }) { query ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                onClick = { onSearchClick(query) },
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = query,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = { onDeleteItem(query) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Default.Clear,
                            contentDescription = "Xóa",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        )
                    }
                }
            }
        }
    }
}
