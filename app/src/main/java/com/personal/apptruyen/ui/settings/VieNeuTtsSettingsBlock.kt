package com.personal.apptruyen.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.tts.vieneu.VieNeuModelDownloadState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VieNeuConfigBlock(
    state: SettingsState,
    onSelectVieNeuVoice: (String) -> Unit,
    onSelectCpuThreads: (Int) -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Gói mô hình VieNeu-TTS v3 Turbo (Offline)",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )

        if (!state.isNativeSeaG2pAvailable) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "Thiếu thư viện phát âm libsea_g2p_rs.so (arm64-v8a). Vui lòng biên dịch bằng GitHub Actions và đóng gói lại APK. Trong lúc chờ, ứng dụng sẽ tự chuyển về bộ đọc hệ thống.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        when (val modelState = state.vieNeuModelState) {
            is VieNeuModelDownloadState.NotDownloaded -> {
                Text(
                    "Tải 1 lần (~273 MB, kiểm tra SHA-256) gồm mô hình INT8, bộ giải mã MOSS 48 kHz, từ điển phát âm và 25 giọng tiếng Việt tự nhiên 100% offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onStartDownload,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tải gói mô hình (~273 MB)")
                }
            }

            is VieNeuModelDownloadState.Downloading -> {
                val downloadedMb = modelState.downloadedBytes / 1_048_576f
                val totalMb = modelState.totalBytes / 1_048_576f
                Text(
                    modelState.currentFileLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                LinearProgressIndicator(
                    progress = { modelState.progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        String.format(Locale.US, "%.1f / %.1f MB", downloadedMb, totalMb),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onCancelDownload) {
                        Text("Hủy tải")
                    }
                }
            }

            is VieNeuModelDownloadState.Verifying -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Đang xác thực toàn vẹn SHA-256 và danh sách giọng...", style = MaterialTheme.typography.bodySmall)
                }
            }

            is VieNeuModelDownloadState.Deleting -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Đang giải phóng bộ nhớ và xóa dữ liệu mô hình...", style = MaterialTheme.typography.bodySmall)
                }
            }

            is VieNeuModelDownloadState.Ready -> {
                val sizeMb = modelState.totalSizeBytes / 1_048_576f
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (modelState.isNativeG2pAvailable) {
                                    "Sẵn sàng đọc Offline"
                                } else {
                                    "Đã tải mô hình (chờ libsea_g2p_rs.so)"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                String.format(Locale.US, "%.1f MB · %d giọng tiếng Việt", sizeMb, modelState.voiceCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                        }
                        OutlinedButton(
                            onClick = onRequestDelete,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Xóa")
                        }
                    }
                }
            }

            is VieNeuModelDownloadState.Error -> {
                Text(
                    modelState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Button(
                    onClick = onStartDownload,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Thử tải lại")
                }
            }
        }
    }

    if (state.vieNeuVoices.isNotEmpty()) {
        TtsSectionDivider()
        var vieNeuVoiceExpanded by remember { mutableStateOf(false) }
        val currentLabel =
            state.vieNeuVoices.firstOrNull { it.id == state.ttsVieNeuVoice }?.displayLabel()
                ?: state.ttsVieNeuVoice

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text("Giọng đọc VieNeu-TTS", style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(6.dp))
            ExposedDropdownMenuBox(
                expanded = vieNeuVoiceExpanded,
                onExpandedChange = { vieNeuVoiceExpanded = !vieNeuVoiceExpanded },
            ) {
                OutlinedTextField(
                    value = currentLabel,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = vieNeuVoiceExpanded)
                    },
                    modifier =
                        Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                ExposedDropdownMenu(
                    expanded = vieNeuVoiceExpanded,
                    onDismissRequest = { vieNeuVoiceExpanded = false },
                ) {
                    state.vieNeuVoices.forEach { voice ->
                        DropdownMenuItem(
                            text = { Text(voice.displayLabel()) },
                            onClick = {
                                onSelectVieNeuVoice(voice.id)
                                vieNeuVoiceExpanded = false
                            },
                        )
                    }
                }
            }
        }
    }

    TtsSectionDivider()

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Default.Memory,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text("Giới hạn luồng CPU (VieNeu AI)", style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            "Giới hạn số luồng tính toán giúp máy mát, tiết kiệm pin và tự giải phóng RAM sau 3 phút tạm dừng.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val threadOptions =
                listOf(
                    2 to "2 luồng",
                    4 to "4 luồng",
                    6 to "6 luồng",
                )
            threadOptions.forEach { (threads, label) ->
                FilterChip(
                    selected = state.ttsCpuThreads == threads,
                    onClick = { onSelectCpuThreads(threads) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    TtsSectionDivider()

    VieNeuBatteryOptimizationCard()
}
