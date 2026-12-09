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
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.tts.TtsVoiceOption
import com.personal.apptruyen.tts.vieneu.VieNeuModelDownloadState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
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
        // 1. Engine Mode Picker (System TTS vs VieNeu-TTS v3 Turbo Offline AI)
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
                    selected = state.ttsEngineMode == TtsEngineMode.SYSTEM,
                    onClick = { onSelectEngineMode(TtsEngineMode.SYSTEM) },
                    label = { Text("Hệ thống", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = state.ttsEngineMode == TtsEngineMode.VIENEU_TURBO,
                    onClick = { onSelectEngineMode(TtsEngineMode.VIENEU_TURBO) },
                    label = { Text("VieNeu AI (Offline)", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        SectionDivider()

        // 2. Mode-specific configuration
        if (state.ttsEngineMode == TtsEngineMode.SYSTEM) {
            SystemEngineConfigBlock(
                state = state,
                ttsState = ttsState,
                onSelectSystemEngine = onSelectSystemEngine,
                onRefreshSystemEngines = onRefreshSystemEngines,
                onSelectSystemVoice = onSelectSystemVoice,
            )
        } else {
            VieNeuConfigBlock(
                state = state,
                onSelectVieNeuVoice = onSelectVieNeuVoice,
                onSelectCpuThreads = onSelectCpuThreads,
                onStartDownload = onStartVieNeuDownload,
                onCancelDownload = onCancelVieNeuDownload,
                onRequestDelete = { showDeleteConfirmDialog = true },
            )
        }

        SectionDivider()

        // 3. Common Speed & Pitch sliders
        SettingsSliderItem(
            title = "Tốc độ đọc mặc định",
            value = state.ttsSpeed,
            valueLabel = String.format(Locale.US, "%.2fx", state.ttsSpeed),
            onValueChange = onSpeedChange,
            valueRange = 0.5f..2.0f,
            steps = 29,
        )

        SectionDivider()

        SettingsSliderItem(
            title = "Cao độ giọng",
            value = state.ttsPitch,
            valueLabel = String.format(Locale.US, "%.1fx", state.ttsPitch),
            onValueChange = onPitchChange,
            valueRange = 0.5f..2.0f,
            steps = 14,
        )

        SectionDivider()

        // 4. Common TTS switches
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

        SectionDivider()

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SystemEngineConfigBlock(
    state: SettingsState,
    ttsState: TtsService.TtsState,
    onSelectSystemEngine: (String) -> Unit,
    onRefreshSystemEngines: () -> Unit,
    onSelectSystemVoice: (String) -> Unit,
) {
    var engineMenuExpanded by remember { mutableStateOf(false) }
    var voiceMenuExpanded by remember { mutableStateOf(false) }

    val selectedEngineLabel =
        if (state.ttsSystemEnginePackage.isBlank()) {
            "Mặc định thiết bị"
        } else {
            val found = state.installedSystemTtsEngines.firstOrNull { it.packageName == state.ttsSystemEnginePackage }
            found?.label ?: state.ttsSystemEnginePackage
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Bộ máy TTS hệ thống", style = MaterialTheme.typography.bodyMedium)
            IconButton(
                onClick = onRefreshSystemEngines,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = "Làm mới danh sách bộ máy TTS",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            "Chọn Google TTS, SherpaTTS, Samsung TTS hoặc bộ đọc đã cài trên máy",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        ExposedDropdownMenuBox(
            expanded = engineMenuExpanded,
            onExpandedChange = { engineMenuExpanded = !engineMenuExpanded },
        ) {
            OutlinedTextField(
                value = selectedEngineLabel,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = engineMenuExpanded)
                },
                modifier =
                    Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
            ExposedDropdownMenu(
                expanded = engineMenuExpanded,
                onDismissRequest = { engineMenuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("Mặc định thiết bị") },
                    onClick = {
                        onSelectSystemEngine("")
                        engineMenuExpanded = false
                    },
                )
                state.installedSystemTtsEngines.forEach { engine ->
                    val suffix = if (engine.isSystemDefault) " (Mặc định)" else ""
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("${engine.label}$suffix")
                                Text(
                                    engine.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        onClick = {
                            onSelectSystemEngine(engine.packageName)
                            engineMenuExpanded = false
                        },
                    )
                }
            }
        }
    }

    SectionDivider()

    val effectiveVoices: List<TtsVoiceOption> =
        when {
            state.systemTtsVoices.isNotEmpty() -> state.systemTtsVoices
            ttsState.activeEngineMode == TtsEngineMode.SYSTEM && ttsState.availableVoiceOptions.isNotEmpty() ->
                ttsState.availableVoiceOptions
            ttsState.activeEngineMode == TtsEngineMode.SYSTEM && ttsState.availableVoices.isNotEmpty() ->
                ttsState.availableVoices.map { TtsVoiceOption(it, it) }
            else -> emptyList()
        }

    val currentVoiceLabel =
        when {
            state.isLoadingSystemVoices -> "Đang tải danh sách giọng tiếng Việt..."
            state.ttsVoice.isBlank() && effectiveVoices.isEmpty() ->
                "Mặc định hệ thống (Chưa tìm thấy giọng tiếng Việt offline)"
            state.ttsVoice.isBlank() -> "Mặc định hệ thống"
            else -> effectiveVoices.firstOrNull { it.id == state.ttsVoice }?.label ?: state.ttsVoice
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Text("Giọng đọc tiếng Việt (Offline)", style = MaterialTheme.typography.bodyMedium)
        Spacer(modifier = Modifier.height(6.dp))
        ExposedDropdownMenuBox(
            expanded = voiceMenuExpanded,
            onExpandedChange = { voiceMenuExpanded = !voiceMenuExpanded },
        ) {
            OutlinedTextField(
                value = currentVoiceLabel,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = {
                    if (state.isLoadingSystemVoices) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceMenuExpanded)
                    }
                },
                modifier =
                    Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
            ExposedDropdownMenu(
                expanded = voiceMenuExpanded,
                onDismissRequest = { voiceMenuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("Mặc định hệ thống") },
                    onClick = {
                        onSelectSystemVoice("")
                        voiceMenuExpanded = false
                    },
                )
                effectiveVoices.forEach { voice ->
                    DropdownMenuItem(
                        text = { Text(voice.label) },
                        onClick = {
                            onSelectSystemVoice(voice.id)
                            voiceMenuExpanded = false
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VieNeuConfigBlock(
    state: SettingsState,
    onSelectVieNeuVoice: (String) -> Unit,
    onSelectCpuThreads: (Int) -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    // Model download & management card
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

    // VieNeu Preset Voice Picker (when voices are loaded)
    if (state.vieNeuVoices.isNotEmpty()) {
        SectionDivider()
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

    SectionDivider()

    // CPU Thread Limit Selector (2 / 4 / 6)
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
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
    )
}
