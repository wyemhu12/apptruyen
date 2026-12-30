package com.personal.apptruyen.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.util.TextReplacementItem

/**
 * Hộp thoại "Thông tin" để thêm mới hoặc chỉnh sửa một mục thay chữ,
 * có câu xem trước trực quan và tùy chọn "Phân biệt hoa thường".
 */
@Composable
fun TextReplacementEditDialog(
    initialItem: TextReplacementItem?,
    isGlobal: Boolean,
    onSave: (from: String, to: String, caseSensitive: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var fromText by remember(initialItem) { mutableStateOf(initialItem?.from ?: "") }
    var toText by remember(initialItem) { mutableStateOf(initialItem?.to ?: "") }
    var caseSensitive by remember(initialItem) {
        mutableStateOf(initialItem?.caseSensitive ?: false)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Thông tin",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        text = {
            EditDialogBody(
                fromText = fromText,
                toText = toText,
                caseSensitive = caseSensitive,
                isGlobal = isGlobal,
                onFromChange = { fromText = it },
                onToChange = { toText = it },
                onCaseSensitiveChange = { caseSensitive = it },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (fromText.isNotBlank()) {
                        onSave(fromText, toText, caseSensitive)
                    }
                },
                enabled = fromText.isNotBlank(),
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Lưu lại")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Đóng lại")
            }
        },
    )
}

@Composable
private fun EditDialogBody(
    fromText: String,
    toText: String,
    caseSensitive: Boolean,
    isGlobal: Boolean,
    onFromChange: (String) -> Unit,
    onToChange: (String) -> Unit,
    onCaseSensitiveChange: (Boolean) -> Unit,
) {
    val highlightColor = MaterialTheme.colorScheme.primary
    val previewFrom = fromText.ifBlank { "..." }
    val previewTo = toText.ifEmpty { "(xóa bỏ)" }
    val scopeLabel = if (isGlobal) "trong tất cả các bộ truyện" else "trong bộ truyện này"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text =
                buildAnnotatedString {
                    append("Tất cả những từ: ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlightColor)) {
                        append(previewFrom)
                    }
                    append(" sẽ được thay bằng ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlightColor)) {
                        append(previewTo)
                    }
                    append(" ")
                    append(scopeLabel)
                },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = fromText,
            onValueChange = onFromChange,
            label = { Text("Từ cần thay thế") },
            placeholder = { Text("vd: Mây tía") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = toText,
            onValueChange = onToChange,
            label = { Text("Từ thay thế") },
            placeholder = { Text("vd: Tử Vân") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onCaseSensitiveChange(!caseSensitive) }
                    .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Phân biệt hoa thường",
                style = MaterialTheme.typography.bodyMedium,
            )
            Checkbox(
                checked = caseSensitive,
                onCheckedChange = onCaseSensitiveChange,
            )
        }
    }
}
