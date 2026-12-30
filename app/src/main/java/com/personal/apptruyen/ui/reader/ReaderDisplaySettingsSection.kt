package com.personal.apptruyen.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.FormatLineSpacing
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.ui.theme.rememberReaderThemeColors
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderDisplaySettingsSection(
    fontSize: Float,
    theme: ReaderViewModel.ReaderTheme,
    lineSpacing: Float,
    brightness: Float,
    isSystemBrightness: Boolean,
    fontFamily: ReaderViewModel.ReaderFontFamily,
    onFontSizeChange: (Float) -> Unit,
    onThemeChange: (ReaderViewModel.ReaderTheme) -> Unit,
    onLineSpacingChange: (Float) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onResetSystemBrightness: () -> Unit,
    onFontFamilyChange: (ReaderViewModel.ReaderFontFamily) -> Unit,
) {
    Text(
        "HIỂN THỊ",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp),
    )

    Column {
        Text("Phông chữ", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ReaderViewModel.ReaderFontFamily.entries.forEach { f ->
                val isSelected = fontFamily == f
                FilterChip(
                    selected = isSelected,
                    onClick = { onFontFamilyChange(f) },
                    label = {
                        Text(
                            f.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    },
                )
            }
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Cỡ chữ", style = MaterialTheme.typography.labelLarge)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = "${fontSize.toInt()} sp",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Slider(
            value = fontSize,
            onValueChange = onFontSizeChange,
            valueRange = 12f..32f,
            steps = 9,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Aa",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Aa",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Khoảng cách dòng", style = MaterialTheme.typography.labelLarge)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = String.format(Locale.US, "%.1fx", lineSpacing),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Slider(
            value = lineSpacing,
            onValueChange = onLineSpacingChange,
            valueRange = 1.2f..2.2f,
            steps = 9,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                Icons.Default.FormatLineSpacing,
                contentDescription = "Chật",
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                Icons.Default.FormatLineSpacing,
                contentDescription = "Rộng",
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Độ sáng", style = MaterialTheme.typography.labelLarge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!isSystemBrightness) {
                    TextButton(
                        onClick = onResetSystemBrightness,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("Mặc định", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = if (isSystemBrightness) "Hệ thống" else "${(brightness * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Slider(
            value = brightness,
            onValueChange = onBrightnessChange,
            valueRange = 0.01f..1f,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                Icons.Default.BrightnessLow,
                contentDescription = "Tối",
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                Icons.Default.BrightnessHigh,
                contentDescription = "Sáng",
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Column {
        Text("Giao diện", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ReaderViewModel.ReaderTheme.entries.forEach { t ->
                val name =
                    when (t) {
                        ReaderViewModel.ReaderTheme.LIGHT -> "Sáng"
                        ReaderViewModel.ReaderTheme.DARK -> "Tối"
                        ReaderViewModel.ReaderTheme.SEPIA -> "Sepia"
                    }
                val previewColors = rememberReaderThemeColors(t)
                val isSelected = theme == t

                Surface(
                    onClick = { onThemeChange(t) },
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(64.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = previewColors.backgroundColor,
                    border =
                        if (isSelected) {
                            BorderStroke(2.dp, previewColors.accentColor)
                        } else {
                            null
                        },
                    tonalElevation = if (isSelected) 4.dp else 0.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "Aa",
                                style = MaterialTheme.typography.titleMedium,
                                color = previewColors.textColor,
                            )
                            Text(
                                name,
                                style = MaterialTheme.typography.labelSmall,
                                color = previewColors.textColor.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }
    }
}
