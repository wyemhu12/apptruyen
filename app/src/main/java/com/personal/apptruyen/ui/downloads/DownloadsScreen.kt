package com.personal.apptruyen.ui.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.SubcomposeAsyncImage
import com.personal.apptruyen.ui.components.AnimatedEmptyState
import com.personal.apptruyen.ui.components.FadeInListItem
import com.personal.apptruyen.ui.components.ShimmerStoryCard
import com.personal.apptruyen.ui.components.rememberBoundedAnimatedKeys
import com.personal.apptruyen.ui.components.shimmerBrush
import com.personal.apptruyen.ui.theme.*
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    onStoryClick: (String, String) -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val allDownloads by viewModel.stories.collectAsStateWithLifecycle()
    val filteredDownloads by viewModel.filteredStories.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val sortOption by viewModel.sortOption.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var storyToDelete by remember { mutableStateOf<String?>(null) }
    var isSearchVisible by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val animatedKeys = rememberBoundedAnimatedKeys()
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current

    // Auto-focus search field khi mở
    LaunchedEffect(isSearchVisible) {
        if (isSearchVisible) focusRequester.requestFocus()
    }

    LaunchedEffect(errorMessage) {
        val message = errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearError()
    }

    LaunchedEffect(snackbarMessage) {
        val message = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbarMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                "Đã Tải",
                                style = MaterialTheme.typography.headlineLarge,
                            )
                            if (allDownloads.isNotEmpty()) {
                                val subtitle =
                                    if (searchQuery.isNotBlank()) {
                                        "${filteredDownloads.size}/${allDownloads.size} kết quả 🔍"
                                    } else {
                                        "${allDownloads.size} truyện 📥"
                                    }
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        if (allDownloads.isNotEmpty()) {
                            IconButton(onClick = {
                                isSearchVisible = !isSearchVisible
                                if (!isSearchVisible) {
                                    viewModel.updateSearchQuery("")
                                    keyboardController?.hide()
                                }
                            }) {
                                Icon(
                                    if (isSearchVisible) {
                                        Icons.Default.SearchOff
                                    } else {
                                        Icons.Default.Search
                                    },
                                    contentDescription = "Tìm kiếm",
                                )
                            }
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            scrolledContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                )

                // Animated search bar
                AnimatedVisibility(
                    visible = isSearchVisible,
                    enter = expandVertically(tween(250)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(200)) + fadeOut(tween(150)),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.updateSearchQuery(it) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .focusRequester(focusRequester),
                        placeholder = { Text("Tìm theo tên truyện...") },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Xóa")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                }
            }
        },
    ) { padding ->
        if (isLoading && allDownloads.isEmpty()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(4) {
                    ShimmerStoryCard()
                }
            }
        } else if (allDownloads.isEmpty()) {
            AnimatedEmptyState(
                icon = Icons.Default.CloudDownload,
                message = "Chưa tải truyện nào.\nTải truyện để đọc offline!",
                modifier = Modifier.padding(padding),
            )
        } else if (filteredDownloads.isEmpty() && searchQuery.isNotBlank()) {
            AnimatedEmptyState(
                icon = Icons.Default.SearchOff,
                message = "Không tìm thấy truyện nào\nphù hợp với \"$searchQuery\"",
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                // Sử dụng filteredDownloads thay vì allDownloads
                state = listState,
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Sort chips
                item(key = "sort_chips", contentType = "sort_chips") {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DownloadSortOption.entries.forEach { option ->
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
                }

                // Storage summary card
                item(key = "storage_summary", contentType = "storage_summary") {
                    val totalSize = filteredDownloads.sumOf { it.estimatedSizeBytes }
                    val totalChapters = filteredDownloads.sumOf { it.downloadedCount }
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            StatItem(
                                icon = Icons.Default.Book,
                                value = "${filteredDownloads.size}",
                                label = "Truyện",
                            )
                            StatItem(
                                icon = Icons.Default.Article,
                                value = "$totalChapters",
                                label = "Chương",
                            )
                            StatItem(
                                icon = Icons.Default.Storage,
                                value = formatSize(totalSize),
                                label = "Dung lượng",
                            )
                        }
                    }
                }

                // Downloaded stories
                itemsIndexed(
                    items = filteredDownloads,
                    key = { _, it -> "${it.story.sourceId}:${it.story.id}" },
                    contentType = { _, _ -> "downloaded_story_card" },
                ) { index, info ->
                    val storyKey = "${info.story.sourceId}:${info.story.id}"
                    FadeInListItem(
                        itemKey = storyKey,
                        animatedKeys = animatedKeys,
                        durationMillis = 220,
                        delayMillis = minOf(index * 30, 240),
                    ) {
                        Card(
                            onClick = { onStoryClick(info.story.id, info.story.url) },
                            shape = RoundedCornerShape(16.dp),
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                // Cover image with shimmer loading & gradient fallback
                                Box(
                                    modifier =
                                        Modifier
                                            .size(64.dp, 90.dp)
                                            .clip(RoundedCornerShape(12.dp)),
                                ) {
                                    if (info.story.coverImageUrl.isNotBlank()) {
                                        SubcomposeAsyncImage(
                                            model = info.story.coverImageUrl,
                                            contentDescription = info.story.title,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop,
                                            loading = {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .fillMaxSize()
                                                            .background(shimmerBrush()),
                                                )
                                            },
                                            error = {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .fillMaxSize()
                                                            .background(
                                                                Brush.linearGradient(
                                                                    colors = listOf(GradientAmberStart, GradientAmberEnd),
                                                                ),
                                                            ),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        Icons.Default.AutoStories,
                                                        contentDescription = null,
                                                        tint = Color.White.copy(alpha = 0.85f),
                                                        modifier = Modifier.size(28.dp),
                                                    )
                                                }
                                            },
                                        )
                                    } else {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.linearGradient(
                                                            colors = listOf(GradientAmberStart, GradientAmberEnd),
                                                        ),
                                                    ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Default.AutoStories,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.85f),
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .heightIn(min = 90.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = info.story.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (info.story.author.isNotBlank()) {
                                            Text(
                                                text = info.story.author,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = "${info.downloadedCount} chương đã tải",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (info.story.sourceId.isNotBlank()) {
                                            val sourceLabel =
                                                when (info.story.sourceId) {
                                                    "truyencom" -> "TC"
                                                    "truyenfull" -> "TF"
                                                    "tangthuvien" -> "TTV"
                                                    "sstruyen" -> "SST"
                                                    "wikidich" -> "WD"
                                                    else ->
                                                        info.story.sourceId
                                                            .take(3)
                                                            .uppercase(Locale.ROOT)
                                                }
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color =
                                                    if (info.story.sourceId == "sstruyen") {
                                                        Color(0xFF1565C0).copy(alpha = 0.92f)
                                                    } else {
                                                        Color(0xFFB45309).copy(alpha = 0.92f)
                                                    },
                                            ) {
                                                Text(
                                                    text = sourceLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                        ) {
                                            Text(
                                                text = formatSize(info.estimatedSizeBytes),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }

                                IconButton(
                                    onClick = { storyToDelete = info.story.id },
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Xóa ${info.story.title}",
                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "bottom_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    // Delete confirmation dialog (non-clipping vertical actions on narrow screens)
    if (storyToDelete != null) {
        AlertDialog(
            onDismissRequest = { storyToDelete = null },
            shape = RoundedCornerShape(20.dp),
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = {
                Text("Xóa truyện?", style = MaterialTheme.typography.headlineSmall)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Bạn muốn xóa nội dung đã tải hay xóa hoàn toàn?",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            storyToDelete?.let { viewModel.deleteDownloads(it) }
                            storyToDelete = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Chỉ xóa nội dung đã tải")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        storyToDelete?.let { viewModel.deleteEntireStory(it) }
                        storyToDelete = null
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                        ),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Xóa toàn bộ")
                }
            },
            dismissButton = {
                TextButton(onClick = { storyToDelete = null }) {
                    Text("Hủy")
                }
            },
        )
    }
}

@Composable
private fun StatItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    label: String,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
        )
    }
}

private fun formatSize(bytes: Long): String =
    when {
        bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }
