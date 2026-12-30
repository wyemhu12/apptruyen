package com.personal.apptruyen.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun OfflineTtsVoiceDialog(
    canSwitchToVieNeu: Boolean,
    onOpenTtsSettings: () -> Unit,
    onSwitchToVieNeu: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.RecordVoiceOver,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text("Chưa có giọng đọc tiếng Việt")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text =
                        "Bộ đọc TTS hệ thống hiện chưa cài giọng đọc tiếng Việt ngoại tuyến. " +
                            "Bạn có thể mở Cài đặt hệ thống → Chuyển văn bản thành giọng nói để tải dữ liệu giọng tiếng Việt.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (canSwitchToVieNeu) {
                    Text(
                        text = "Hoặc chuyển ngay sang VieNeu AI (Offline) đã sẵn sàng trên máy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canSwitchToVieNeu) {
                    FilledTonalButton(
                        onClick = onSwitchToVieNeu,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Dùng VieNeu AI")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenTtsSettings,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Mở cài đặt TTS")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        },
    )
}
