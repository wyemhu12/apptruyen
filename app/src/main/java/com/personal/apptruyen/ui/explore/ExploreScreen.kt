package com.personal.apptruyen.ui.explore

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.ui.components.AnimatedEmptyState
import com.personal.apptruyen.ui.components.FadeInListItem
import com.personal.apptruyen.ui.components.ShimmerStoryGrid
import com.personal.apptruyen.ui.components.StoryCardGrid
import com.personal.apptruyen.ui.components.rememberBoundedAnimatedKeys
import com.personal.apptruyen.ui.components.shouldTriggerLoadMore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    onStoryClick: (String, String) -> Unit,
    onSearchClick: () -> Unit = {},
    onNavigateToSourceLogin: (String) -> Unit = {},
    viewModel: ExploreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val loginRequiredSources by viewModel.loginRequiredSources.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val animatedKeys = rememberBoundedAnimatedKeys()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.refreshError) {
        val msg = state.refreshError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearRefreshError()
    }

    // Infinity scroll: trigger loadMore when near bottom (safe on Frame 0 before first measure)
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisibleItem =
                gridState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index
            val totalItems = gridState.layoutInfo.totalItemsCount
            shouldTriggerLoadMore(
                lastVisibleItemIndex = lastVisibleItem,
                totalItemsCount = totalItems,
                prefetchDistance = 4,
                isLoading = state.isLoading,
                isLoadingMore = state.isLoadingMore,
                canLoadMore = state.canLoadMore,
            )
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && state.stories.isNotEmpty()) {
            viewModel.loadMore()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Khám Phá",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val subtitle =
                            if (state.selectedGenre != null) {
                                "${state.selectedGenre?.name} ✨"
                            } else {
                                "Truyện hoàn thành hay nhất ✨"
                            }
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    FilledTonalIconButton(
                        onClick = onSearchClick,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Tìm kiếm")
                    }
                    FilledTonalIconButton(
                        onClick = { viewModel.refresh() },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Làm mới")
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { viewModel.pullToRefresh() },
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Active source selector row
                LazyRow(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(SourceIds.ORDERED_SOURCES, key = { it }) { sourceId ->
                        val label = SourceIds.SOURCE_LABELS[sourceId] ?: sourceId
                        val selected = state.activeSource == sourceId
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectSource(sourceId) },
                            label = { Text(label) },
                            leadingIcon =
                                if (selected) {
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
                            colors =
                                FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                        )
                    }
                }

                // Independent "Truyện nam" filter chip (Wikidich only) + Genre chips row
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.activeSource == SourceIds.WIKIDICH) {
                        FilterChip(
                            selected = state.maleOnly,
                            onClick = { viewModel.toggleMaleOnly() },
                            label = { Text("Truyện nam") },
                            leadingIcon =
                                if (state.maleOnly) {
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
                            colors =
                                FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                        )
                    }

                    if (state.genres.isNotEmpty()) {
                        if (state.activeSource == SourceIds.WIKIDICH) {
                            VerticalDivider(
                                modifier =
                                    Modifier
                                        .height(24.dp)
                                        .padding(horizontal = 8.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(end = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item {
                                FilterChip(
                                    selected = state.selectedGenre == null,
                                    onClick = { viewModel.selectGenre(null) },
                                    label = { Text("Tất cả") },
                                    shape = RoundedCornerShape(20.dp),
                                )
                            }
                            items(state.genres, key = { it.slug }) { genre ->
                                FilterChip(
                                    selected = state.selectedGenre == genre,
                                    onClick = { viewModel.selectGenre(genre) },
                                    label = { Text(genre.name) },
                                    shape = RoundedCornerShape(20.dp),
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                ) {
                    when {
                        state.isLoading -> {
                            ShimmerStoryGrid(
                                count = 6,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        else -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                // Wikidich login required banner (shown even when page-1 fails)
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
                                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                                    "Đăng nhập tài khoản Wikidich để đọc và duyệt danh sách đầy đủ.",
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
                                                modifier = Modifier.size(48.dp),
                                            ) {
                                                Icon(
                                                    Icons.Default.Clear,
                                                    contentDescription = "Đóng",
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.error != null && state.stories.isEmpty()) {
                                    val isWikidichLoginNeeded = loginRequiredSources.contains("wikidich")
                                    AnimatedEmptyState(
                                        icon = Icons.Default.Explore,
                                        message = state.error ?: "Đã xảy ra lỗi",
                                        actionText = if (isWikidichLoginNeeded) "Đăng nhập Wikidich" else "Thử lại",
                                        onActionClick = {
                                            if (isWikidichLoginNeeded) {
                                                onNavigateToSourceLogin("wikidich")
                                            } else {
                                                viewModel.refresh()
                                            }
                                        },
                                    )
                                } else if (state.stories.isEmpty()) {
                                    val isWikidichLoginNeeded = loginRequiredSources.contains("wikidich")
                                    AnimatedEmptyState(
                                        icon = Icons.Default.Explore,
                                        message =
                                            if (isWikidichLoginNeeded) {
                                                "Vui lòng đăng nhập tài khoản Wikidich để duyệt và tìm kiếm danh sách truyện"
                                            } else {
                                                "Không tìm thấy truyện nào"
                                            },
                                        actionText = if (isWikidichLoginNeeded) "Đăng nhập Wikidich" else "Thử lại",
                                        onActionClick = {
                                            if (isWikidichLoginNeeded) {
                                                onNavigateToSourceLogin("wikidich")
                                            } else {
                                                viewModel.refresh()
                                            }
                                        },
                                    )
                                } else {
                                    LazyVerticalGrid(
                                        state = gridState,
                                        columns = GridCells.Adaptive(minSize = 150.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        itemsIndexed(
                                            items = state.stories,
                                            key = { _, story -> "${story.sourceId}:${story.id}" },
                                            contentType = { _, _ -> "story_grid_card" },
                                        ) { index, story ->
                                            val storyKey = "${story.sourceId}:${story.id}"
                                            FadeInListItem(
                                                itemKey = storyKey,
                                                animatedKeys = animatedKeys,
                                                durationMillis = 250,
                                                delayMillis = (index % 6) * 35,
                                            ) {
                                                StoryCardGrid(
                                                    story = story,
                                                    onClick = { onStoryClick(story.id, story.url) },
                                                )
                                            }
                                        }

                                        // Loading more indicator
                                        if (state.isLoadingMore) {
                                            item(
                                                key = "loading_more",
                                                contentType = "loading_more",
                                                span = { GridItemSpan(maxLineSpan) },
                                            ) {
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
                                            item(
                                                key = "load_more_error",
                                                contentType = "load_more_error",
                                                span = { GridItemSpan(maxLineSpan) },
                                            ) {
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
                            } // end inner Column
                        }
                    } // end Box
                } // end outer Column
            }
        }
    }
}
