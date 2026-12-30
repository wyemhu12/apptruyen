package com.personal.apptruyen.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.Story

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterJumpSheet(
    story: Story?,
    displayedChapters: List<Chapter>,
    isVisible: Boolean = true,
    onReadChapter: (String, Int, String) -> Unit,
) {
    var showChapterSheet by remember { mutableStateOf(false) }
    var chapterSearchQuery by remember { mutableStateOf("") }

    if (story != null && displayedChapters.isNotEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomEnd,
        ) {
            AnimatedVisibility(
                visible = isVisible,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut(),
            ) {
                FloatingActionButton(
                    onClick = { showChapterSheet = true },
                    modifier =
                        Modifier
                            .navigationBarsPadding()
                            .padding(24.dp),
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Icon(
                        Icons.Default.FormatListNumbered,
                        contentDescription = "Nhảy đến chương",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }

    if (showChapterSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                showChapterSheet = false
                chapterSearchQuery = ""
            },
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp),
            ) {
                Text(
                    "Nhảy đến chương",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                OutlinedTextField(
                    value = chapterSearchQuery,
                    onValueChange = { chapterSearchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Tìm chương (số hoặc tên)...") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    shape = RoundedCornerShape(14.dp),
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(12.dp))

                val filteredChapters =
                    remember(chapterSearchQuery, displayedChapters) {
                        if (chapterSearchQuery.isBlank()) {
                            displayedChapters
                        } else {
                            displayedChapters.filter { ch ->
                                ch.title.contains(chapterSearchQuery, ignoreCase = true) ||
                                    ch.chapterNumber.toString().contains(chapterSearchQuery)
                            }
                        }
                    }

                LazyColumn(
                    modifier = Modifier.heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(
                        items = filteredChapters,
                        key = { index, ch -> "jump_${ch.chapterNumber}_$index" },
                    ) { _, chapter ->
                        Surface(
                            onClick = {
                                showChapterSheet = false
                                chapterSearchQuery = ""
                                story?.let { s ->
                                    onReadChapter(s.id, chapter.chapterNumber, chapter.url)
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    "${chapter.chapterNumber}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    chapter.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
internal fun DownloadRangeDialog(
    totalChapters: Int,
    downloadedChapters: Int = 0,
    onDismiss: () -> Unit,
    onDownload: (Int, Int) -> Unit,
) {
    val safeMaxChapters = totalChapters.coerceAtLeast(1)
    var fromText by remember(safeMaxChapters) { mutableStateOf("1") }
    var toText by remember(safeMaxChapters) { mutableStateOf(safeMaxChapters.toString()) }
    val parsedFrom = fromText.trim().toIntOrNull()
    val parsedTo = toText.trim().toIntOrNull()
    val isValidRange =
        totalChapters > 0 &&
            parsedFrom != null &&
            parsedTo != null &&
            parsedFrom in 1..safeMaxChapters &&
            parsedTo in 1..safeMaxChapters &&
            parsedFrom <= parsedTo

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text("Tải chương", style = MaterialTheme.typography.headlineSmall)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Chọn khoảng chương muốn tải (1 - $safeMaxChapters)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (downloadedChapters > 0) {
                    Text(
                        "Đã tải: $downloadedChapters chương",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = fromText,
                        onValueChange = { fromText = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Từ") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Text("→", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = toText,
                        onValueChange = { toText = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Đến") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val from = (parsedFrom ?: 1).coerceIn(1, safeMaxChapters)
                    val to = (parsedTo ?: safeMaxChapters).coerceIn(1, safeMaxChapters)
                    onDownload(minOf(from, to), maxOf(from, to))
                },
                enabled = isValidRange,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Tải xuống")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        },
    )
}
