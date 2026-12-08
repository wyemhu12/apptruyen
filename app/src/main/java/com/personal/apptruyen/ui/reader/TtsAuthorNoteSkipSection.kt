package com.personal.apptruyen.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.util.StoryTtsEndSkipConfig
import com.personal.apptruyen.util.TtsAuthorNoteSkipHelper

/**
 * Hàng bật/tắt tự động bỏ qua lời tác giả cuối chương khi đọc TTS (Hướng 1) trong mục Công cụ.
 */
@Composable
internal fun TtsAuthorNoteSkipToggleRow(
    enabled: Boolean,
    skippedParagraphCount: Int,
    onToggle: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Bỏ qua lời tác giả cuối chương (TTS)", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Tự động bỏ phần PS, cảm ơn, cầu phiếu và chữ ký nhúng/dịch khi nghe",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = { onToggle() },
            )
        }
        if (skippedParagraphCount > 0) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            ) {
                Text(
                    text = "Đã tự động bỏ qua $skippedParagraphCount đoạn lời tác giả / chữ ký nguồn cho TTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Khối cấu hình bỏ qua cuối chương TTS riêng cho từng truyện (Hướng 2).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StoryTtsAuthorNoteSkipSection(
    config: StoryTtsEndSkipConfig,
    onToggleEnabled: () -> Unit,
    onSkipLastParagraphsChange: (Int) -> Unit,
    onAddCustomMarker: (String) -> Unit,
    onRemoveCustomMarker: (String) -> Unit,
) {
    var showAddMarkerDialog by remember { mutableStateOf(false) }
    var markerInput by remember { mutableStateOf("") }

    HorizontalDivider(
        modifier = Modifier.padding(vertical = 4.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
    Text(
        "BỎ QUA CUỐI CHƯƠNG (TTS) RIÊNG CHO TRUYỆN",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Bật quy tắc cắt đuôi riêng", style = MaterialTheme.typography.labelLarge)
            Text(
                "Chỉ áp dụng cho truyện này khi nghe TTS",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = config.enabled,
            onCheckedChange = { onToggleEnabled() },
        )
    }

    if (config.enabled) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bỏ qua cố định cuối mỗi chương", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                (0..TtsAuthorNoteSkipHelper.MAX_SKIP_LAST_PARAGRAPHS).forEach { count ->
                    val label = if (count == 0) "Tắt" else "$count đoạn"
                    FilterChip(
                        selected = config.skipLastParagraphs == count,
                        onClick = { onSkipLastParagraphsChange(count) },
                        label = {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text("Từ khóa cắt đuôi riêng của truyện", style = MaterialTheme.typography.labelLarge)
            Text(
                "Gặp từ khóa này ở vùng cuối chương thì TTS sẽ dừng đọc chương đó và chuyển sang chương sau.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (config.customMarkers.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    config.customMarkers.forEach { marker ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveCustomMarker(marker) },
                            label = {
                                Text(
                                    marker,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Xóa từ khóa cắt đuôi",
                                    modifier = Modifier.size(14.dp),
                                )
                            },
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    markerInput = ""
                    showAddMarkerDialog = true
                },
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Thêm từ khóa cắt đuôi")
            }
        }
    }

    if (showAddMarkerDialog) {
        val trimmedInput = markerInput.trim()
        val canSave = trimmedInput.length >= TtsAuthorNoteSkipHelper.MIN_CUSTOM_MARKER_LENGTH
        AlertDialog(
            onDismissRequest = { showAddMarkerDialog = false },
            title = { Text("Thêm từ khóa cắt đuôi TTS") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Nhập cụm từ mở đầu lời tác giả hoặc chữ ký nhóm dịch thường xuất hiện ở cuối chương của truyện này:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = markerInput,
                        onValueChange = { markerInput = it },
                        label = { Text("Từ khóa cắt đuôi (tối thiểu 2 ký tự)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canSave,
                    onClick = {
                        if (canSave) {
                            onAddCustomMarker(trimmedInput)
                            showAddMarkerDialog = false
                        }
                    },
                ) {
                    Text("Thêm")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddMarkerDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }
}
