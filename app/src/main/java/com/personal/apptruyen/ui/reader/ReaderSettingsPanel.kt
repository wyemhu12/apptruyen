package com.personal.apptruyen.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.personal.apptruyen.tts.TtsVoiceOption
import com.personal.apptruyen.ui.components.TextReplacementSummarySection
import com.personal.apptruyen.util.StoryTtsEndSkipConfig
import com.personal.apptruyen.util.TextReplacementItem
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSettingsPanel(
    fontSize: Float,
    theme: ReaderViewModel.ReaderTheme,
    copyMode: Boolean,
    textReplacementEnabled: Boolean,
    autoFormatEnabled: Boolean,
    lineSpacing: Float,
    brightness: Float,
    isSystemBrightness: Boolean = false,
    fontFamily: ReaderViewModel.ReaderFontFamily,
    storyReplacementsEnabled: Boolean,
    storyReplacements: ImmutableList<TextReplacementItem>,
    autoScrollEnabled: Boolean,
    autoScrollSpeed: Int,
    pokemonLookupEnabled: Boolean = true,
    ttsSkipAuthorNoteEnabled: Boolean = true,
    storyTtsEndSkipConfig: StoryTtsEndSkipConfig = StoryTtsEndSkipConfig(),
    ttsSkippedParagraphCount: Int = 0,
    availableVoices: List<String> = emptyList(),
    availableVoiceOptions: ImmutableList<TtsVoiceOption> = persistentListOf(),
    effectiveTtsEngineMode: TtsEngineMode = TtsEngineMode.SYSTEM,
    selectedVoiceName: String = "",
    onSelectTtsVoice: (String) -> Unit = {},
    onFontSizeChange: (Float) -> Unit,
    onThemeChange: (ReaderViewModel.ReaderTheme) -> Unit,
    onToggleCopyMode: () -> Unit,
    onToggleTextReplacement: () -> Unit,
    onToggleAutoFormat: () -> Unit,
    onTogglePokemonLookup: () -> Unit = {},
    onToggleTtsSkipAuthorNote: () -> Unit = {},
    onToggleStoryTtsEndSkip: () -> Unit = {},
    onSetStoryTtsSkipLastParagraphs: (Int) -> Unit = {},
    onAddStoryTtsCustomMarker: (String) -> Unit = {},
    onRemoveStoryTtsCustomMarker: (String) -> Unit = {},
    onLineSpacingChange: (Float) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onResetSystemBrightness: () -> Unit = {},
    onFontFamilyChange: (ReaderViewModel.ReaderFontFamily) -> Unit,
    onToggleStoryReplacements: () -> Unit,
    onAddStoryReplacement: (String, String, Boolean) -> Unit,
    onUpdateStoryReplacement: (Int, TextReplacementItem, String, String, Boolean) -> Unit,
    onRemoveStoryReplacement: (Int, TextReplacementItem) -> Unit,
    onSendToGlobal: (String, String, Boolean) -> Unit,
    onToggleAutoScroll: () -> Unit,
    onSetAutoScrollSpeed: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Cài đặt đọc",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                FilledTonalIconButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Đóng",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            ReaderDisplaySettingsSection(
                fontSize = fontSize,
                theme = theme,
                lineSpacing = lineSpacing,
                brightness = brightness,
                isSystemBrightness = isSystemBrightness,
                fontFamily = fontFamily,
                onFontSizeChange = onFontSizeChange,
                onThemeChange = onThemeChange,
                onLineSpacingChange = onLineSpacingChange,
                onBrightnessChange = onBrightnessChange,
                onResetSystemBrightness = onResetSystemBrightness,
                onFontFamilyChange = onFontFamilyChange,
            )

            // ═══════ Section 2: Công cụ ═══════
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Text(
                "CÔNG CỤ",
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
                    Text("Thay chữ tự động", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Sửa từ bị biến dạng (vd: ch.ết → chết)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = textReplacementEnabled,
                    onCheckedChange = { onToggleTextReplacement() },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tự động format văn bản", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Sửa khoảng trắng dấu câu, tách dòng thoại",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoFormatEnabled,
                    onCheckedChange = { onToggleAutoFormat() },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Chế độ Copy", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Bật để chọn và sao chép văn bản",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = copyMode,
                    onCheckedChange = { onToggleCopyMode() },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Từ điển Pokémon", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Gạch chân tên Pokémon trong truyện, chạm để xem ảnh và hệ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = pokemonLookupEnabled,
                    onCheckedChange = { onTogglePokemonLookup() },
                )
            }

            var voiceMenuExpanded by remember { mutableStateOf(false) }
            val voiceOptions =
                remember(availableVoiceOptions, availableVoices) {
                    if (availableVoiceOptions.isNotEmpty()) {
                        availableVoiceOptions
                    } else {
                        availableVoices.map { TtsVoiceOption(it, it) }
                    }
                }
            val currentVoiceLabel =
                if (effectiveTtsEngineMode == TtsEngineMode.VIENEU_TURBO) {
                    voiceOptions.firstOrNull { it.id == selectedVoiceName }?.label
                        ?: selectedVoiceName.ifBlank { "VieNeu-TTS" }
                } else {
                    if (selectedVoiceName.isBlank()) {
                        "Mặc định hệ thống"
                    } else {
                        voiceOptions.firstOrNull { it.id == selectedVoiceName }?.label ?: selectedVoiceName
                    }
                }
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (effectiveTtsEngineMode == TtsEngineMode.VIENEU_TURBO) {
                        "Giọng đọc VieNeu-TTS"
                    } else {
                        "Giọng đọc tiếng Việt (TTS)"
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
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
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceMenuExpanded)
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
                        if (effectiveTtsEngineMode == TtsEngineMode.SYSTEM) {
                            DropdownMenuItem(
                                text = { Text("Mặc định hệ thống") },
                                onClick = {
                                    onSelectTtsVoice("")
                                    voiceMenuExpanded = false
                                },
                            )
                        }
                        voiceOptions.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    onSelectTtsVoice(option.id)
                                    voiceMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            TtsAuthorNoteSkipToggleRow(
                enabled = ttsSkipAuthorNoteEnabled,
                skippedParagraphCount = ttsSkippedParagraphCount,
                onToggle = onToggleTtsSkipAuthorNote,
            )

            // ═══════ Tự cuộn ═══════
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Text(
                "TỰ CUỘN",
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
                    Text("Bật tự cuộn", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Tự động cuộn trang khi đọc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoScrollEnabled,
                    onCheckedChange = { onToggleAutoScroll() },
                )
            }

            if (autoScrollEnabled) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Tốc độ", modifier = Modifier.width(60.dp), style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = autoScrollSpeed.toFloat(),
                        onValueChange = { onSetAutoScrollSpeed(it.toInt()) },
                        valueRange = 1f..10f,
                        steps = 8,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${autoScrollSpeed}x",
                        modifier = Modifier.width(36.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            // ═══════ Section 3: Thay chữ riêng cho truyện ═══════
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Text(
                "THAY CHỮ RIÊNG CHO TRUYỆN",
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
                    Text("Bật thay chữ riêng", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Chỉ áp dụng cho truyện này",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = storyReplacementsEnabled,
                    onCheckedChange = { onToggleStoryReplacements() },
                )
            }

            TextReplacementSummarySection(
                items = storyReplacements,
                isGlobal = false,
                onAdd = onAddStoryReplacement,
                onUpdate = onUpdateStoryReplacement,
                onRemove = onRemoveStoryReplacement,
                onSendToGlobal = onSendToGlobal,
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Thay chữ tổng (cài đặt app) sẽ được áp dụng trước, sau đó mới đến danh sách riêng của truyện này.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            StoryTtsAuthorNoteSkipSection(
                config = storyTtsEndSkipConfig,
                onToggleEnabled = onToggleStoryTtsEndSkip,
                onSkipLastParagraphsChange = onSetStoryTtsSkipLastParagraphs,
                onAddCustomMarker = onAddStoryTtsCustomMarker,
                onRemoveCustomMarker = onRemoveStoryTtsCustomMarker,
            )
        }
    }
}
