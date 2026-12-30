package com.personal.apptruyen.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.ui.components.TextReplacementSummarySection
import com.personal.apptruyen.ui.reader.ReaderViewModel
import com.personal.apptruyen.util.TextReplacementItem
import java.util.Locale

@Composable
internal fun AppearanceSettingsSection(
    appThemeMode: AppThemeMode,
    dynamicColor: Boolean,
    onModeChange: (AppThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    SettingsSection(title = "Giao diện", icon = Icons.Default.Palette) {
        SettingsAppThemeItem(
            currentMode = appThemeMode,
            onModeChange = onModeChange,
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Màu động (Material You)", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Dùng bảng màu từ hình nền (Android 12+)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReadingDefaultsSettingsSection(
    state: SettingsState,
    onFontFamilyChange: (ReaderViewModel.ReaderFontFamily) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineSpacingChange: (Float) -> Unit,
    onAutoFormatChange: (Boolean) -> Unit,
    onAutoScrollSpeedChange: (Int) -> Unit,
    onThemeChange: (ReaderThemeOption) -> Unit,
    onPokemonLookupChange: (Boolean) -> Unit,
) {
    SettingsSection(title = "Đọc truyện", icon = Icons.AutoMirrored.Filled.MenuBook) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Text("Phông chữ mặc định", style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ReaderViewModel.ReaderFontFamily.entries.forEach { family ->
                    FilterChip(
                        selected = state.fontFamily == family,
                        onClick = { onFontFamilyChange(family) },
                        label = {
                            Text(
                                family.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        SettingsSliderItem(
            title = "Cỡ chữ mặc định",
            value = state.fontSize,
            valueLabel = "${state.fontSize.toInt()} sp",
            onValueChange = onFontSizeChange,
            valueRange = 12f..32f,
            steps = 9,
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        SettingsSliderItem(
            title = "Khoảng cách dòng",
            value = state.lineSpacing,
            valueLabel = String.format(Locale.US, "%.1fx", state.lineSpacing),
            onValueChange = onLineSpacingChange,
            valueRange = 1.2f..2.2f,
            steps = 9,
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Tự động format văn bản", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Sửa khoảng trắng dấu câu, tách dòng thoại",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.autoFormatEnabled,
                onCheckedChange = onAutoFormatChange,
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        SettingsSliderItem(
            title = "Tốc độ tự cuộn mặc định",
            value = state.autoScrollSpeed.toFloat(),
            valueLabel = "${state.autoScrollSpeed}x",
            onValueChange = { onAutoScrollSpeedChange(it.toInt()) },
            valueRange = 1f..10f,
            steps = 8,
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        SettingsThemeItem(
            title = "Giao diện đọc",
            currentTheme = state.theme,
            onThemeChange = onThemeChange,
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Từ điển Pokémon", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Gạch chân tên Pokémon trong truyện, chạm để xem ảnh và hệ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.pokemonLookupEnabled,
                onCheckedChange = onPokemonLookupChange,
            )
        }
    }
}

@Composable
internal fun TextReplacementSettingsSection(
    state: SettingsState,
    onToggleEnabled: (Boolean) -> Unit,
    onAdd: (from: String, to: String, caseSensitive: Boolean) -> Unit,
    onUpdate: (index: Int, expected: TextReplacementItem, from: String, to: String, caseSensitive: Boolean) -> Unit,
    onRemove: (index: Int, expected: TextReplacementItem) -> Unit,
) {
    SettingsSection(title = "Thay chữ tự động", icon = Icons.Default.FindReplace) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Bật thay chữ", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Sửa từ bị biến dạng (vd: ch.ết → chết)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.textReplacementEnabled,
                onCheckedChange = onToggleEnabled,
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )

        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                "Danh sách tùy chỉnh",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(8.dp))

            TextReplacementSummarySection(
                items = state.customReplacements,
                isGlobal = true,
                onAdd = onAdd,
                onUpdate = onUpdate,
                onRemove = onRemove,
            )
        }
    }
}

@Composable
internal fun SourceManagementSettingsSection(
    enabledSources: Set<String>,
    onSelectSource: (String) -> Unit,
) {
    SettingsSection(title = "Quản lý nguồn", icon = Icons.Default.Language) {
        SettingsViewModel.ALL_SOURCES.forEach { sourceId ->
            val label = SettingsViewModel.SOURCE_LABELS[sourceId] ?: sourceId
            val isSelected = enabledSources.contains(sourceId)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSource(sourceId) }
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                RadioButton(
                    selected = isSelected,
                    onClick = { onSelectSource(sourceId) },
                )
            }
        }
        Text(
            "Chọn 1 nguồn hoạt động cho Tìm kiếm và Khám phá (truyện trong Tủ truyện vẫn đọc/tải bình thường)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun SourceAccountSettingsSection(
    isWikidichLoggedIn: Boolean,
    onNavigateToSourceLogin: (String) -> Unit,
) {
    SettingsSection(title = "Tài khoản nguồn truyện", icon = Icons.Default.AccountCircle) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Wikidich", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (isWikidichLoggedIn) {
                        "Đã đăng nhập"
                    } else {
                        "Chưa đăng nhập (cần thiết khi lọc/tìm kiếm)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (isWikidichLoggedIn) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
            FilledTonalButton(
                onClick = { onNavigateToSourceLogin("wikidich") },
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isWikidichLoggedIn) "Quản lý" else "Đăng nhập")
            }
        }
    }
}

@Composable
internal fun PrefetchSettingsSection(
    prefetchChapters: Int,
    onSelectPrefetch: (Int) -> Unit,
) {
    SettingsSection(title = "Tải trước chương", icon = Icons.Default.CloudDownload) {
        Text(
            "Tự động tải trước các chương tiếp theo vào bộ nhớ tạm khi đang đọc. Đóng app sẽ mất cache.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(0, 3, 5, 10).forEach { count ->
                val label = if (count == 0) "Tắt" else "$count chương"
                FilterChip(
                    selected = prefetchChapters == count,
                    onClick = { onSelectPrefetch(count) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun ReadingStatsEntryCard(onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.BarChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column {
                    Text(
                        "Thống kê đọc",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Xem thời gian đọc, chuỗi ngày, biểu đồ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
