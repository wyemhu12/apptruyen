package com.personal.apptruyen.ui.settings

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.tts.TtsVoiceOption
import timber.log.Timber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SystemEngineConfigBlock(
    state: SettingsState,
    @Suppress("UNUSED_PARAMETER") ttsState: TtsService.TtsState,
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

    TtsSectionDivider()

    val context = LocalContext.current
    val effectiveVoices: List<TtsVoiceOption> = state.systemTtsVoices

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
        if (!state.isLoadingSystemVoices && effectiveVoices.isEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                    } catch (e: Exception) {
                        Timber.w(e, "Failed to open TTS settings, falling back to accessibility")
                        try {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        } catch (fallbackError: Exception) {
                            Timber.w(fallbackError, "Failed to open accessibility settings")
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Mở cài đặt TTS thiết bị")
            }
        }
    }
}
