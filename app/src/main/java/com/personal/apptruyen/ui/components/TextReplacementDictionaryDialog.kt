package com.personal.apptruyen.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.personal.apptruyen.util.TextReplacementItem
import kotlinx.collections.immutable.ImmutableList

/**
 * Hộp thoại toàn màn hình "Từ điển" quản lý danh sách từ thay thế:
 * có thanh tìm kiếm từ khóa và bảng 4 cột (Tìm | Thay thế | Hoa thường | Xóa).
 */
@Composable
fun TextReplacementDictionaryDialog(
    items: ImmutableList<TextReplacementItem>,
    isGlobal: Boolean,
    onAdd: (from: String, to: String, caseSensitive: Boolean) -> Unit,
    onUpdate: (index: Int, expected: TextReplacementItem, from: String, to: String, caseSensitive: Boolean) -> Unit,
    onRemove: (index: Int, expected: TextReplacementItem) -> Unit,
    onDismiss: () -> Unit,
    onSendToGlobal: ((from: String, to: String, caseSensitive: Boolean) -> Unit)? = null,
) {
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingTarget by remember { mutableStateOf<IndexedValue<TextReplacementItem>?>(null) }
    var deletingTarget by remember { mutableStateOf<IndexedValue<TextReplacementItem>?>(null) }

    val filteredItems =
        remember(items, searchQuery) {
            val trimmed = searchQuery.trim()
            if (trimmed.isEmpty()) {
                items.withIndex().toList()
            } else {
                items.withIndex().filter { (_, item) ->
                    item.from.contains(trimmed, ignoreCase = true) ||
                        item.to.contains(trimmed, ignoreCase = true)
                }
            }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                DictionaryTopBar(
                    itemCount = items.size,
                    isGlobal = isGlobal,
                    onBack = onDismiss,
                    onAddClick = { showAddDialog = true },
                )

                DictionarySearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                )

                DictionaryTable(
                    filteredItems = filteredItems,
                    totalCount = items.size,
                    showSendToGlobalColumn = onSendToGlobal != null,
                    onRowClick = { indexedItem -> editingTarget = indexedItem },
                    onToggleCaseSensitive = { indexedItem, checked ->
                        val item = indexedItem.value
                        onUpdate(indexedItem.index, item, item.from, item.to, checked)
                    },
                    onSendToGlobal = { item ->
                        onSendToGlobal?.invoke(item.from, item.to, item.caseSensitive)
                    },
                    onRemove = { indexedItem ->
                        deletingTarget = indexedItem
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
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

    deletingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTarget = null },
            title = { Text("Xác nhận xóa từ thay thế") },
            text = {
                Text("Bạn có chắc chắn muốn xóa quy tắc thay thế \"${target.value.from}\" → \"${target.value.to}\" không?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemove(target.index, target.value)
                        deletingTarget = null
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
                TextButton(onClick = { deletingTarget = null }) {
                    Text("Hủy")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DictionaryTopBar(
    itemCount: Int,
    isGlobal: Boolean,
    onBack: () -> Unit,
    onAddClick: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(
                    text = "Từ điển",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text =
                        if (isGlobal) {
                            "Áp dụng cho tất cả truyện ($itemCount từ)"
                        } else {
                            "Áp dụng riêng cho truyện này ($itemCount từ)"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Quay lại",
                )
            }
        },
        actions = {
            IconButton(onClick = onAddClick) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Thêm từ thay thế",
                )
            }
        },
    )
}

@Composable
private fun DictionarySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text("Nhập từ khóa") },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Tìm kiếm",
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Xóa từ khóa",
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun DictionaryTable(
    filteredItems: List<IndexedValue<TextReplacementItem>>,
    totalCount: Int,
    showSendToGlobalColumn: Boolean,
    onRowClick: (IndexedValue<TextReplacementItem>) -> Unit,
    onToggleCaseSensitive: (IndexedValue<TextReplacementItem>, Boolean) -> Unit,
    onSendToGlobal: (TextReplacementItem) -> Unit,
    onRemove: (IndexedValue<TextReplacementItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        DictionaryTableHeader(
            showSendToGlobalColumn = showSendToGlobalColumn,
            borderColor = borderColor,
        )

        if (filteredItems.isEmpty()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text =
                        if (totalCount == 0) {
                            "Chưa có từ thay thế nào. Bấm dấu + ở góc trên để thêm."
                        } else {
                            "Không tìm thấy từ phù hợp với từ khóa."
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
            ) {
                items(
                    items = filteredItems,
                    key = { (originalIndex, item) ->
                        "$originalIndex:${item.from}:${item.to}:${item.caseSensitive}"
                    },
                ) { indexedItem ->
                    DictionaryTableRow(
                        indexedItem = indexedItem,
                        showSendToGlobalColumn = showSendToGlobalColumn,
                        borderColor = borderColor,
                        onRowClick = { onRowClick(indexedItem) },
                        onToggleCaseSensitive = { checked ->
                            onToggleCaseSensitive(indexedItem, checked)
                        },
                        onSendToGlobal = { onSendToGlobal(indexedItem.value) },
                        onRemove = { onRemove(indexedItem) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DictionaryTableHeader(
    showSendToGlobalColumn: Boolean,
    borderColor: Color,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, borderColor),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Tìm",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp, horizontal = 8.dp),
        )
        VerticalDivider(color = borderColor)
        Text(
            text = "Thay thế",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp, horizontal = 8.dp),
        )
        VerticalDivider(color = borderColor)
        Text(
            text = "Hoa\nthường",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .width(64.dp)
                    .padding(vertical = 6.dp, horizontal = 4.dp),
        )
        if (showSendToGlobalColumn) {
            VerticalDivider(color = borderColor)
            Text(
                text = "Chung",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .width(52.dp)
                        .padding(vertical = 10.dp, horizontal = 4.dp),
            )
        }
        VerticalDivider(color = borderColor)
        Text(
            text = "Xóa",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .width(52.dp)
                    .padding(vertical = 10.dp, horizontal = 4.dp),
        )
    }
}

@Composable
private fun DictionaryTableRow(
    indexedItem: IndexedValue<TextReplacementItem>,
    showSendToGlobalColumn: Boolean,
    borderColor: Color,
    onRowClick: () -> Unit,
    onToggleCaseSensitive: (Boolean) -> Unit,
    onSendToGlobal: () -> Unit,
    onRemove: () -> Unit,
) {
    val item = indexedItem.value
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .border(width = 0.5.dp, color = borderColor)
                .clickable(onClick = onRowClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = item.from,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        VerticalDivider(color = borderColor)
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = item.to,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        VerticalDivider(color = borderColor)
        Box(
            modifier =
                Modifier
                    .width(64.dp)
                    .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Checkbox(
                checked = item.caseSensitive,
                onCheckedChange = onToggleCaseSensitive,
            )
        }
        if (showSendToGlobalColumn) {
            VerticalDivider(color = borderColor)
            Box(
                modifier =
                    Modifier
                        .width(52.dp)
                        .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(onClick = onSendToGlobal) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = "Gửi sang cài đặt tổng",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        VerticalDivider(color = borderColor)
        Box(
            modifier =
                Modifier
                    .width(52.dp)
                    .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Xóa",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
