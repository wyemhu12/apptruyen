package com.personal.apptruyen.ui.home

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.apptruyen.data.model.ReadingProgress
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.ui.components.AnimatedEmptyState
import com.personal.apptruyen.ui.components.BoundedAnimatedKeyStore
import com.personal.apptruyen.ui.components.FadeInListItem
import com.personal.apptruyen.ui.components.ShimmerStoryCard
import com.personal.apptruyen.ui.components.StoryCardPremium
import com.personal.apptruyen.ui.components.rememberBoundedAnimatedKeys
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onSearch: () -> Unit,
    onStoryClick: (String, String) -> Unit, // storyId, storyUrl
    onDownloadsClick: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val recentlyRead by viewModel.recentlyRead.collectAsStateWithLifecycle()
    val hasReadingHistory by viewModel.hasReadingHistory.collectAsStateWithLifecycle()
    val progressMap by viewModel.progressMap.collectAsStateWithLifecycle()
    val sortOption by viewModel.sortOption.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val refreshError by viewModel.refreshError.collectAsStateWithLifecycle()
    val readingStats by viewModel.readingStats.collectAsStateWithLifecycle()

    val pagerState = rememberPagerState(pageCount = { 2 })
    val readingListState = rememberLazyListState()
    val animatedKeys = rememberBoundedAnimatedKeys()
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val snackbarHostState = remember { SnackbarHostState() }
    var storyToDelete by remember { mutableStateOf<Story?>(null) }

    LaunchedEffect(refreshError) {
        val message = refreshError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearRefreshError()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Đọc Truyện",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            "Đọc gì hôm nay? 📖",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    FilledTonalIconButton(
                        onClick = onSearch,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Tìm kiếm")
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
            )
        },
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    actionColor = MaterialTheme.colorScheme.inversePrimary,
                    shape = RoundedCornerShape(12.dp),
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.refresh() },
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                PremiumTabRow(
                    selectedTab = pagerState.currentPage,
                    tabs =
                        listOf(
                            TabInfo("Đang đọc", Icons.Default.MenuBook),
                            TabInfo("Thống kê", Icons.Default.BarChart),
                        ),
                    onTabSelected = { index ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(index)
                        }
                    },
                )

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.Top,
                ) { page ->
                    when (page) {
                        0 -> {
                            if (isLoading && !hasReadingHistory && recentlyRead.isEmpty()) {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    repeat(4) {
                                        ShimmerStoryCard()
                                    }
                                }
                            } else if (!hasReadingHistory && recentlyRead.isEmpty()) {
                                AnimatedEmptyState(
                                    icon = Icons.Default.MenuBook,
                                    message = "Chưa có truyện nào.\nNhấn tìm kiếm để bắt đầu!",
                                    actionText = "Tìm truyện",
                                    onActionClick = onSearch,
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        Row(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            HomeSortOption.entries.forEach { option ->
                                                FilterChip(
                                                    selected = sortOption == option,
                                                    onClick = { viewModel.setSortOption(option) },
                                                    label = {
                                                        Text(
                                                            option.label,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            maxLines = 1,
                                                        )
                                                    },
                                                    shape = RoundedCornerShape(12.dp),
                                                )
                                            }
                                        }

                                        if (recentlyRead.isEmpty()) {
                                            AnimatedEmptyState(
                                                icon = Icons.Default.DoneAll,
                                                message = "Tất cả truyện đang đọc đều đã hoàn thành đến chương mới nhất.",
                                                actionText = "Xem gần đây",
                                                onActionClick = { viewModel.setSortOption(HomeSortOption.RECENT) },
                                            )
                                        } else {
                                            ReadingListContent(
                                                stories = recentlyRead,
                                                progressMap = progressMap,
                                                listState = readingListState,
                                                animatedKeys = animatedKeys,
                                                onStoryClick = onStoryClick,
                                                onDeleteClick = { story -> storyToDelete = story },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        1 -> {
                            ReadingStatsTab(
                                stats = readingStats,
                                totalStories = progressMap.size,
                                progressMap = progressMap,
                            )
                        }
                    }
                }
            }
        }
    }

    storyToDelete?.let { story ->
        AlertDialog(
            onDismissRequest = { storyToDelete = null },
            icon = {
                Icon(
                    Icons.Default.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = {
                Text("Xóa khỏi danh sách?")
            },
            text = {
                Text(
                    "Xóa \"${story.title}\" khỏi danh sách đang đọc?\n" +
                        "Truyện đã tải sẽ không bị ảnh hưởng.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val deletedStory = story
                        val previousProgress = progressMap[deletedStory.id]
                        storyToDelete = null
                        viewModel.removeFromReadingList(deletedStory.id)
                        coroutineScope.launch {
                            val result =
                                snackbarHostState.showSnackbar(
                                    message = "Đã xóa \"${deletedStory.title}\"",
                                    actionLabel = if (previousProgress != null) "Hoàn tác" else "OK",
                                    duration = SnackbarDuration.Long,
                                )
                            if (result == SnackbarResult.ActionPerformed && previousProgress != null) {
                                viewModel.restoreToReadingList(previousProgress)
                            }
                        }
                    },
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                ) {
                    Text("Xóa")
                }
            },
            dismissButton = {
                TextButton(onClick = { storyToDelete = null }) {
                    Text("Hủy")
                }
            },
            shape = RoundedCornerShape(20.dp),
        )
    }
}

private data class TabInfo(
    val title: String,
    val icon: ImageVector,
)

@Composable
private fun PremiumTabRow(
    selectedTab: Int,
    tabs: List<TabInfo>,
    onTabSelected: (Int) -> Unit,
) {
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
        ) {
            tabs.forEachIndexed { index, tab ->
                val isSelected = selectedTab == index

                Surface(
                    onClick = { onTabSelected(index) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint =
                                if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            tab.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color =
                                if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingListContent(
    stories: List<Story>,
    progressMap: Map<String, ReadingProgress>,
    listState: LazyListState,
    animatedKeys: BoundedAnimatedKeyStore,
    onStoryClick: (String, String) -> Unit,
    onDeleteClick: (Story) -> Unit,
) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(
            items = stories,
            key = { _, it -> "${it.sourceId}:${it.id}" },
            contentType = { _, _ -> "reading_story_card" },
        ) { index, story ->
            val storyKey = "${story.sourceId}:${story.id}"
            val progress = progressMap[story.id]
            val readFraction =
                if (progress != null && story.totalChapters > 0) {
                    progress.lastChapterNumber.toFloat() / story.totalChapters
                } else {
                    0f
                }

            FadeInListItem(
                itemKey = storyKey,
                animatedKeys = animatedKeys,
                durationMillis = 220,
                delayMillis = (index % 8) * 30,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        StoryCardPremium(
                            story = story,
                            onClick = { onStoryClick(story.id, story.url) },
                            showProgress = readFraction > 0f,
                            progress = readFraction,
                            subtitle =
                                if (progress != null) {
                                    if (story.totalChapters > 0) {
                                        "Chương ${progress.lastChapterNumber}/${story.totalChapters}"
                                    } else {
                                        "Chương ${progress.lastChapterNumber}"
                                    }
                                } else {
                                    null
                                },
                        )
                    }
                    IconButton(
                        onClick = { onDeleteClick(story) },
                        modifier = Modifier.padding(start = 4.dp),
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Xóa ${story.title} khỏi lịch sử đọc",
                            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }

        item(key = "bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
