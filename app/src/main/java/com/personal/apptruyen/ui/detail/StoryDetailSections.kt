package com.personal.apptruyen.ui.detail

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.repository.DownloadProgress
import com.personal.apptruyen.ui.components.shimmerBrush
import com.personal.apptruyen.ui.theme.GradientAmberEnd
import com.personal.apptruyen.ui.theme.GradientAmberStart
import com.personal.apptruyen.ui.theme.StatusDownloaded

@Composable
internal fun HeroSection(
    story: Story,
    totalChapters: Int = story.totalChapters,
    downloadedChapters: Int = 0,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(300.dp),
    ) {
        // Cover image background
        if (story.coverImageUrl.isNotBlank()) {
            SubcomposeAsyncImage(
                model =
                    ImageRequest
                        .Builder(LocalContext.current)
                        .data(story.coverImageUrl)
                        .build(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(25.dp),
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
                    )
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
            )
        }

        // Gradient scrim overlay
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors =
                                listOf(
                                    Color.Black.copy(alpha = 0.3f),
                                    Color.Black.copy(alpha = 0.7f),
                                ),
                        ),
                    ),
        )

        // Content on top of hero
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Cover image card
            Card(
                shape = RoundedCornerShape(12.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            ) {
                if (story.coverImageUrl.isNotBlank()) {
                    SubcomposeAsyncImage(
                        model =
                            ImageRequest
                                .Builder(LocalContext.current)
                                .data(story.coverImageUrl)
                                .build(),
                        contentDescription = story.title,
                        modifier = Modifier.size(100.dp, 140.dp),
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
                                Text(
                                    text = story.title.take(1).uppercase(),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color.White,
                                )
                            }
                        },
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .size(100.dp, 140.dp)
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(GradientAmberStart, GradientAmberEnd),
                                    ),
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = story.title.take(1).uppercase(),
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = story.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Bold,
                )
                if (story.author.isNotBlank()) {
                    Text(
                        text = story.author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
                // Chapter count badge
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.2f),
                    ) {
                        Text(
                            text =
                                if (totalChapters > 0) {
                                    "$totalChapters chương"
                                } else {
                                    "Đang cập nhật chương"
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    if (downloadedChapters > 0) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White.copy(alpha = 0.2f),
                        ) {
                            Text(
                                text = "$downloadedChapters chương đã tải",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ActionButtonsSection(
    story: Story,
    firstChapter: Chapter?,
    lastReadChapterNumber: Int?,
    hasChapters: Boolean,
    isPreparingDownload: Boolean = false,
    downloadedSummaryText: String? = null,
    onReadChapter: (String, Int, String) -> Unit,
    onContinueReading: (Int) -> Unit,
    onDownloadRange: () -> Unit,
    onDownloadAll: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (lastReadChapterNumber != null) {
            // Continue reading becomes primary action when reading history exists
            Button(
                onClick = { onContinueReading(lastReadChapterNumber) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Tiếp tục đọc (Chương $lastReadChapterNumber)", style = MaterialTheme.typography.labelLarge)
            }
            if (firstChapter != null) {
                OutlinedButton(
                    onClick = { onReadChapter(story.id, firstChapter.chapterNumber, firstChapter.url) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Đọc từ đầu", style = MaterialTheme.typography.labelLarge)
                }
            }
        } else if (firstChapter != null) {
            // Read from start is primary when no reading history exists
            Button(
                onClick = { onReadChapter(story.id, firstChapter.chapterNumber, firstChapter.url) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Đọc từ đầu", style = MaterialTheme.typography.labelLarge)
            }
        }

        // Download actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onDownloadRange,
                enabled = hasChapters && !isPreparingDownload,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                Icon(
                    Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Tải khoảng", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onDownloadAll,
                enabled = hasChapters && !isPreparingDownload,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                if (isPreparingDownload) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Đang chuẩn bị...", style = MaterialTheme.typography.labelMedium)
                } else {
                    Icon(
                        Icons.Default.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tải tất cả", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (downloadedSummaryText != null) {
            DownloadedChaptersStatusBanner(summaryText = downloadedSummaryText)
        }
    }
}

@Composable
internal fun DownloadProgressCard(
    progress: DownloadProgress,
    onCancel: () -> Unit = {},
) {
    Card(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (progress.currentChapterTitle.isNotBlank()) progress.currentChapterTitle else "Đang tải...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "${progress.current} / ${progress.total}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Hủy tải",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = {
                    if (progress.total > 0) progress.processed.toFloat() / progress.total else 0f
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.tertiary,
                trackColor = MaterialTheme.colorScheme.tertiaryContainer,
            )
            if (progress.errors > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${progress.errors} lỗi",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun ChapterListItem(
    chapter: Chapter,
    lastChapterNum: Int?,
    storyId: String,
    onReadChapter: (String, Int, String) -> Unit,
) {
    val isLastRead = chapter.chapterNumber == lastChapterNum
    val isRead = lastChapterNum != null && chapter.chapterNumber < lastChapterNum
    val contentAlpha = if (isRead) 0.5f else 1f

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
        shape = RoundedCornerShape(12.dp),
        color =
            if (isLastRead) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        onClick = { onReadChapter(storyId, chapter.chapterNumber, chapter.url) },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isRead) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = "Đã đọc",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp),
                )
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color =
                    if (isLastRead) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "${chapter.chapterNumber}",
                        style = MaterialTheme.typography.labelMedium,
                        color =
                            if (isLastRead) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
                            },
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Text(
                text = chapter.title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            )

            if (chapter.isDownloaded) {
                Icon(
                    Icons.Default.DownloadDone,
                    contentDescription = "Đã tải",
                    tint = StatusDownloaded,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
