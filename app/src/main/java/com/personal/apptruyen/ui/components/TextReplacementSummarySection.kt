package com.personal.apptruyen.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.util.TextReplacementItem
import kotlinx.collections.immutable.ImmutableList

private const val MAX_PREVIEW_ITEMS = 3

/**
 * Khối tóm tắt danh sách thay chữ gọn gàng cho SettingsScreen và ReaderSettingsPanel.
 * Cho phép xem nhanh tối đa 3 quy tắc đầu tiên, mở hộp thoại "Từ điển" toàn màn hình
 * hoặc mở nhanh hộp thoại "Thông tin" để thêm từ mới.
 */
@Composable
fun TextReplacementSummarySection(
    items: ImmutableList<TextReplacementItem>,
    isGlobal: Boolean,
    onAdd: (from: String, to: String, caseSensitive: Boolean) -> Unit,
    onUpdate: (index: Int, expected: TextReplacementItem, from: String, to: String, caseSensitive: Boolean) -> Unit,
    onRemove: (index: Int, expected: TextReplacementItem) -> Unit,
    modifier: Modifier = Modifier,
    onSendToGlobal: ((from: String, to: String, caseSensitive: Boolean) -> Unit)? = null,
) {
    var showDictionaryDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingTarget by remember { mutableStateOf<IndexedValue<TextReplacementItem>?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (items.isEmpty()) {
            Text(
                text = "Chưa có từ tùy chỉnh nào",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ReplacementPreviewCard(
                items = items,
                onClickItem = { indexedItem -> editingTarget = indexedItem },
                onOpenDictionary = { showDictionaryDialog = true },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = { showDictionaryDialog = true },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.FindReplace,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Từ điển (${items.size})",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Thêm từ",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showDictionaryDialog) {
        TextReplacementDictionaryDialog(
            items = items,
            isGlobal = isGlobal,
            onAdd = onAdd,
            onUpdate = onUpdate,
            onRemove = onRemove,
            onSendToGlobal = onSendToGlobal,
            onDismiss = { showDictionaryDialog = false },
        )
    }

    if (showAddDialog) {
        TextReplacementEditDialog(
            initialItem = null,
            isGlobal = isGlobal,
            onSave = { from, to, caseSensitive ->
                onAdd(from, to, caseSensitive)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false },
        )
    }

    editingTarget?.let { target ->
        TextReplacementEditDialog(
            initialItem = target.value,
            isGlobal = isGlobal,
            onSave = { from, to, caseSensitive ->
                onUpdate(target.index, target.value, from, to, caseSensitive)
                editingTarget = null
            },
            onDismiss = { editingTarget = null },
        )
    }
}

@Composable
private fun ReplacementPreviewCard(
    items: ImmutableList<TextReplacementItem>,
    onClickItem: (IndexedValue<TextReplacementItem>) -> Unit,
    onOpenDictionary: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.take(MAX_PREVIEW_ITEMS).forEachIndexed { index, item ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onClickItem(IndexedValue(index, item)) }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "\"${item.from}\" → \"${item.to}\"",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (item.caseSensitive) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            Text(
                                text = "Hoa/thường",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            if (items.size > MAX_PREVIEW_ITEMS) {
                Text(
                    text = "Xem tất cả ${items.size} từ trong Từ điển…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenDictionary)
                            .padding(top = 2.dp, bottom = 2.dp, start = 4.dp),
                )
            }
        }
    }
}
