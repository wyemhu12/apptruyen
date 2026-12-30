package com.personal.apptruyen.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.apptruyen.util.CrashHandler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun BackupImportConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text("Xác nhận khôi phục") },
        text = {
            Text("Khôi phục sẽ ghi đè dữ liệu hiện tại. Bạn có muốn tiếp tục?")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Khôi phục", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        },
    )
}

@Composable
internal fun BackupRestoreSettingsSection(
    backupState: BackupState,
    backupProgressText: String,
    onExportClick: () -> Unit,
    onImportClick: () -> Unit,
) {
    SettingsSection(title = "Sao lưu & Khôi phục", icon = Icons.Default.CloudUpload) {
        Text(
            "Xuất/nhập toàn bộ dữ liệu (truyện, tiến trình, cài đặt) ra file ZIP",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )

        AnimatedVisibility(
            visible = backupState is BackupState.Exporting || backupState is BackupState.Importing,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    backupProgressText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val isProcessing = backupState is BackupState.Exporting || backupState is BackupState.Importing

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onExportClick,
                enabled = !isProcessing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    Icons.Default.Upload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Sao lưu")
            }

            OutlinedButton(
                onClick = onImportClick,
                enabled = !isProcessing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Khôi phục")
            }
        }
    }
}

@Composable
internal fun CrashLogsSettingsSection(
    crashLogs: List<CrashHandler.CrashLog>,
    onLoadCrashLogs: () -> Unit,
    onClearCrashLogs: () -> Unit,
    onCopiedToClipboard: () -> Unit,
) {
    val context = LocalContext.current
    var selectedCrashLog by remember { mutableStateOf<CrashHandler.CrashLog?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showAllCrashLogs by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onLoadCrashLogs()
    }

    SettingsSection(title = "Nhật ký lỗi", icon = Icons.Default.BugReport) {
        if (crashLogs.isEmpty()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    "Không có lỗi nào được ghi nhận",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        "${crashLogs.size} lỗi",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = { showClearConfirm = true }) {
                    Icon(Icons.Default.DeleteSweep, null, Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Xóa tất cả", style = MaterialTheme.typography.labelSmall)
                }
            }

            val visibleLogs = if (showAllCrashLogs) crashLogs else crashLogs.take(5)
            visibleLogs.forEach { log ->
                val dateStr =
                    SimpleDateFormat(
                        "dd/MM HH:mm:ss",
                        Locale.ROOT,
                    ).format(Date(log.timestamp))
                val firstLine =
                    log.content
                        .lines()
                        .firstOrNull { it.contains("Exception") || it.contains("Error") }
                        ?: log.fileName

                Surface(
                    onClick = { selectedCrashLog = log },
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 3.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            dateStr,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            firstLine.take(80),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (crashLogs.size > 5) {
                TextButton(
                    onClick = { showAllCrashLogs = !showAllCrashLogs },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                ) {
                    Text(
                        text =
                            if (showAllCrashLogs) {
                                "Thu gọn"
                            } else {
                                "Xem thêm (${crashLogs.size - 5} lỗi khác)"
                            },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Xóa nhật ký lỗi") },
            text = { Text("Xóa tất cả ${crashLogs.size} nhật ký lỗi?") },
            confirmButton = {
                TextButton(onClick = {
                    onClearCrashLogs()
                    showClearConfirm = false
                }) { Text("Xóa", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Hủy") }
            },
        )
    }

    selectedCrashLog?.let { crashLog ->
        AlertDialog(
            onDismissRequest = { selectedCrashLog = null },
            title = {
                Text(
                    "Lỗi lúc ${SimpleDateFormat(
                        "dd/MM/yyyy HH:mm",
                        Locale.ROOT,
                    ).format(Date(crashLog.timestamp))}",
                    style = MaterialTheme.typography.titleSmall,
                )
            },
            text = {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.heightIn(max = 400.dp),
                ) {
                    val scrollState = rememberScrollState()
                    Text(
                        crashLog.content,
                        style =
                            MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                            ),
                        modifier =
                            Modifier
                                .padding(8.dp)
                                .verticalScroll(scrollState),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("crash_log", crashLog.content)
                    clipboard.setPrimaryClip(clip)
                    selectedCrashLog = null
                    onCopiedToClipboard()
                }) { Text("Sao chép") }
            },
            dismissButton = {
                TextButton(onClick = { selectedCrashLog = null }) { Text("Đóng") }
            },
        )
    }
}
