package com.personal.apptruyen.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.apptruyen.ui.components.ShimmerStoryDetail
import com.personal.apptruyen.ui.components.shouldTriggerLoadMore

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StoryDetailScreen(
    onBack: () -> Unit,
    onReadChapter: (String, Int, String) -> Unit, // storyId, chapterNumber, chapterUrl
    viewModel: StoryDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isDescriptionExpanded by remember { mutableStateOf(false) }
    var showDownloadDialog by remember { mutableStateOf(false) }
    var isFabVisible by remember { mutableStateOf(true) }
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val isScrolledPastHero by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 300
        }
    }

    val shouldLoadMoreChapters by remember {
        derivedStateOf {
            val lastVisible =
                listState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index
            val totalItems = listState.layoutInfo.totalItemsCount
            shouldTriggerLoadMore(
                lastVisibleItemIndex = lastVisible,
                totalItemsCount = totalItems,
                prefetchDistance = 10,
                isLoading = state.isLoading,
                isLoadingMore = state.isLoadingMoreChapters,
                canLoadMore = state.canLoadMoreChapters,
            )
        }
    }

    LaunchedEffect(shouldLoadMoreChapters) {
        if (shouldLoadMoreChapters && state.displayedChapters.isNotEmpty()) {
            viewModel.loadMoreChapters()
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbarMessage()
    }

    val nestedScrollConnection =
        remember {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    // Return no consumed offset, just track direction
                    if (available.y < -10) {
                        isFabVisible = false
                    } else if (available.y > 10) {
                        isFabVisible = true
                    }
                    return Offset.Zero
                }
            }
        }

    Scaffold(
        modifier = Modifier.nestedScroll(nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    AnimatedVisibility(
                        visible = isScrolledPastHero && state.story != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Text(
                            text = state.story?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onBack,
                        shape = RoundedCornerShape(12.dp),
                        colors =
                            IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            ),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                actions = { },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor =
                            if (isScrolledPastHero) {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                            } else {
                                Color.Transparent
                            },
                    ),
            )
        },
    ) { padding ->
        when {
            state.isLoading -> {
                ShimmerStoryDetail(modifier = Modifier.padding(padding))
            }
            state.error != null -> {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            state.error ?: "",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(32.dp),
                        )
                        OutlinedButton(
                            onClick = { viewModel.retry() },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Thử lại")
                        }
                    }
                }
            }
            state.story != null -> {
                val story = state.story ?: return@Scaffold
                val progress = state.readingProgress
                val lastChapterNum = state.lastReadChapter
                val effectiveTotalChapters = state.effectiveTotalChapters

                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .imePadding(),
                ) {
                    item {
                        HeroSection(
                            story = story,
                            totalChapters = effectiveTotalChapters,
                            downloadedChapters = state.downloadedChapterCount,
                        )
                    }

                    if (story.genres.isNotEmpty()) {
                        item {
                            FlowRow(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                story.genres.forEach { genre ->
                                    SuggestionChip(
                                        onClick = { },
                                        label = {
                                            Text(genre, style = MaterialTheme.typography.labelSmall)
                                        },
                                        shape = RoundedCornerShape(20.dp),
                                    )
                                }
                            }
                        }
                    }

                    item {
                        ActionButtonsSection(
                            story = story,
                            firstChapter = state.chapters.firstOrNull(),
                            lastReadChapterNumber = lastChapterNum,
                            hasChapters = state.chapters.isNotEmpty(),
                            isPreparingDownload = state.isPreparingDownload,
                            downloadedSummaryText = state.downloadedSummaryText,
                            onReadChapter = onReadChapter,
                            onContinueReading = { chNum ->
                                onReadChapter(story.id, chNum, viewModel.resolveChapterUrlForReading(chNum))
                            },
                            onDownloadRange = { showDownloadDialog = true },
                            onDownloadAll = { viewModel.downloadAll() },
                        )
                    }

                    if (state.isDownloading && state.downloadProgress != null) {
                        item {
                            DownloadProgressCard(
                                progress = state.downloadProgress ?: return@item,
                                onCancel = { viewModel.cancelDownload() },
                            )
                        }
                    }

                    item {
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "Giới thiệu",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                            if (story.description.isNotBlank()) {
                                Text(
                                    text = story.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (isDescriptionExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = { isDescriptionExpanded = !isDescriptionExpanded },
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text(
                                        if (isDescriptionExpanded) "Thu gọn" else "Xem thêm",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            } else {
                                Text(
                                    text = "Chưa có mô tả cho truyện này.",
                                    style =
                                        MaterialTheme.typography.bodyMedium.copy(
                                            fontStyle = FontStyle.Italic,
                                        ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }

                    if (progress != null && effectiveTotalChapters > 0) {
                        val unread = effectiveTotalChapters - progress.lastChapterNumber
                        if (unread > 0) {
                            item {
                                SuggestionChip(
                                    onClick = { },
                                    label = { Text("Còn $unread chương chưa đọc") },
                                    icon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                )
                            }
                        }
                    }

                    item {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val headerText =
                                    if (state.downloadedChapterCount > 0) {
                                        "Danh sách chương (${state.totalChapterCount} • ${state.downloadedChapterCount} đã tải)"
                                    } else {
                                        "Danh sách chương (${state.totalChapterCount})"
                                    }
                                Text(
                                    text = headerText,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { viewModel.toggleChapterSort() }) {
                                    Text(
                                        text = if (state.isChapterSortDescending) "Mới nhất ↓" else "Cũ nhất ↑",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = state.chapterSearchQuery,
                                onValueChange = { viewModel.onChapterSearchQueryChange(it) },
                                placeholder = { Text("Tìm số chương hoặc tên chương...") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Search,
                                        contentDescription = "Tìm kiếm chương",
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                trailingIcon = {
                                    if (state.chapterSearchQuery.isNotBlank()) {
                                        IconButton(onClick = { viewModel.onChapterSearchQueryChange("") }) {
                                            Icon(
                                                Icons.Default.Clear,
                                                contentDescription = "Xóa tìm kiếm",
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    if (state.displayedChapters.isEmpty() && state.chapterSearchQuery.isNotBlank()) {
                        item(key = "chapter_search_empty") {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Không tìm thấy chương phù hợp",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            state.displayedChapters,
                            key = { index, ch -> "${ch.chapterNumber}_${ch.url}_$index" },
                        ) { _, chapter ->
                            ChapterListItem(
                                chapter = chapter,
                                lastChapterNum = lastChapterNum,
                                storyId = story.id,
                                onReadChapter = onReadChapter,
                            )
                        }
                    }

                    if (state.isLoadingMoreChapters) {
                        item {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(80.dp)) }
                }
            }
        }
    }

    ChapterJumpSheet(
        story = state.story,
        displayedChapters = state.chapters,
        isVisible = isFabVisible,
        onReadChapter = onReadChapter,
    )

    if (showDownloadDialog && state.chapters.isNotEmpty()) {
        DownloadRangeDialog(
            totalChapters = state.chapters.size,
            downloadedChapters = state.downloadedChapterCount,
            onDismiss = { showDownloadDialog = false },
            onDownload = { from, to ->
                showDownloadDialog = false
                viewModel.downloadRange(from, to)
            },
        )
    }
}
