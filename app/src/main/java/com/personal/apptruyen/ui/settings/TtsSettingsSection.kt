package com.personal.apptruyen.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.tts.vieneu.VieNeuModelDownloadState
import java.util.Locale

@Composable
internal fun TtsSettingsSection(
    state: SettingsState,
    ttsState: TtsService.TtsState,
    onSelectEngineMode: (TtsEngineMode) -> Unit,
    onSelectSystemEngine: (String) -> Unit,
    onRefreshSystemEngines: () -> Unit,
    onSelectSystemVoice: (String) -> Unit,
    onSelectVieNeuVoice: (String) -> Unit,
    onSelectCpuThreads: (Int) -> Unit,
    onStartVieNeuDownload: () -> Unit,
    onCancelVieNeuDownload: () -> Unit,
    onDeleteVieNeuModels: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onToggleSkipAuthorNote: (Boolean) -> Unit,
    onToggleVolumeDoublePress: (Boolean) -> Unit,
) {
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var previewVieNeuConfig by remember(state.ttsEngineMode) {
        mutableStateOf(state.ttsEngineMode == TtsEngineMode.VIENEU_TURBO)
    }
    val isVieNeuReady =
        state.vieNeuModelState is VieNeuModelDownloadState.Ready && state.isNativeSeaG2pAvailable

    LaunchedEffect(isVieNeuReady, previewVieNeuConfig) {
        if (previewVieNeuConfig && isVieNeuReady && state.ttsEngineMode != TtsEngineMode.VIENEU_TURBO) {
            onSelectEngineMode(TtsEngineMode.VIENEU_TURBO)
        }
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Xóa dữ liệu VieNeu-TTS?") },
            text = {
                Text(
                    "Toàn bộ mô hình VieNeu-TTS v3 Turbo (~273 MB) sẽ bị xóa khỏi máy và bộ đọc sẽ tự chuyển về TTS hệ thống.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        onDeleteVieNeuModels()
                    },
                ) {
                    Text("Xóa mô hình", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }

    SettingsSection(title = "Giọng đọc (TTS)", icon = Icons.Default.RecordVoiceOver) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text("Chế độ bộ đọc", style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !previewVieNeuConfig,
                    onClick = {
                        previewVieNeuConfig = false
                        onSelectEngineMode(TtsEngineMode.SYSTEM)
                    },
                    label = { Text("Hệ thống", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = previewVieNeuConfig,
                    onClick = {
                        previewVieNeuConfig = true
                        if (isVieNeuReady) {
                            onSelectEngineMode(TtsEngineMode.VIENEU_TURBO)
                        }
                    },
                    label = { Text("VieNeu AI (Offline)", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        TtsSectionDivider()

        if (!previewVieNeuConfig) {
            SystemEngineConfigBlock(
                state = state,
                ttsState = ttsState,
                onSelectSystemEngine = onSelectSystemEngine,
                onRefreshSystemEngines = onRefreshSystemEngines,
                onSelectSystemVoice = onSelectSystemVoice,
            )
        } else {
            if (!isVieNeuReady) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            "Đang dùng bộ đọc Hệ thống. Tải xong mô hình để bật VieNeu AI.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            VieNeuConfigBlock(
                state = state,
                onSelectVieNeuVoice = onSelectVieNeuVoice,
                onSelectCpuThreads = onSelectCpuThreads,
                onStartDownload = onStartVieNeuDownload,
                onCancelDownload = onCancelVieNeuDownload,
                onRequestDelete = { showDeleteConfirmDialog = true },
            )
        }

        TtsSectionDivider()

        SettingsSliderItem(
            title = "Tốc độ đọc mặc định",
            value = state.ttsSpeed,
            valueLabel = String.format(Locale.US, "%.2fx", state.ttsSpeed),
            onValueChange = onSpeedChange,
            valueRange = 0.5f..2.0f,
            steps = 29,
        )

        TtsSectionDivider()

        SettingsSliderItem(
            title = "Cao độ giọng",
            value = state.ttsPitch,
            valueLabel = String.format(Locale.US, "%.1fx", state.ttsPitch),
            onValueChange = onPitchChange,
            valueRange = 0.5f..2.0f,
            steps = 14,
        )

        TtsSectionDivider()

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Bỏ qua lời tác giả cuối chương", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Tự động bỏ phần PS, cảm ơn, cầu phiếu và chữ ký nhúng/dịch khi nghe TTS",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.ttsSkipAuthorNoteEnabled,
                onCheckedChange = onToggleSkipAuthorNote,
            )
        }

        TtsSectionDivider()

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Điều khiển bằng phím âm lượng khi tắt màn hình",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Nhấn đúp Tăng âm lượng để qua chương, nhấn đúp Giảm âm lượng để tạm dừng/phát khi tắt màn hình bỏ túi",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.ttsVolumeDoublePressEnabled,
                onCheckedChange = onToggleVolumeDoublePress,
            )
        }
    }
}

@Composable
internal fun TtsSectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
    )
}
