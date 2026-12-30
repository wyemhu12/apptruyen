package com.personal.apptruyen.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.model.Genre

/**
 * Unified filter bottom sheet — contains active source, chapter count, status, audience (Wikidich maleOnly), and genre filters.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FilterBottomSheet(
    activeSource: String,
    hasKeyword: Boolean,
    genres: List<Genre>,
    selectedGenre: Genre?,
    chapterFilter: ChapterCountFilter,
    completedOnly: Boolean,
    maleOnly: Boolean,
    onSelectSource: (String) -> Unit,
    onDismiss: () -> Unit,
    onApply: (Genre?, ChapterCountFilter, Boolean, Boolean) -> Unit,
    onClearAll: () -> Unit,
) {
    var localGenre by remember { mutableStateOf(selectedGenre) }
    var localChapterFilter by remember { mutableStateOf(chapterFilter) }
    var localCompleted by remember { mutableStateOf(completedOnly) }
    var localMaleOnly by remember { mutableStateOf(maleOnly) }

    LaunchedEffect(genres, selectedGenre) {
        if (localGenre != null && genres.none { it.slug == localGenre?.slug }) {
            localGenre = selectedGenre
        }
    }

    // completedOnly=true và maleOnly=true là default → chỉ tính active filter khi user TẮT (=false)
    val hasAnyFilter =
        localGenre != null ||
            localChapterFilter != ChapterCountFilter.NONE ||
            !localCompleted ||
            (activeSource == SourceIds.WIKIDICH && !localMaleOnly)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
        ) {
            Text(
                text = "Bộ lọc",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 20.dp),
            )

            // ─── Section 0: Active Source ───
            Text(
                text = "Nguồn truyện",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SourceIds.ORDERED_SOURCES.forEach { sourceId ->
                    val label = SourceIds.SOURCE_LABELS[sourceId] ?: sourceId
                    FilterChip(
                        selected = activeSource == sourceId,
                        onClick = { onSelectSource(sourceId) },
                        label = {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                        },
                        shape = RoundedCornerShape(20.dp),
                        border = null,
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(16.dp))

            // ─── Section 1: Chapter count ───
            Text(
                text = "Số chương",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ChapterCountFilter.entries.forEach { option ->
                    FilterChip(
                        selected = localChapterFilter == option,
                        onClick = {
                            localChapterFilter =
                                if (localChapterFilter == option && option != ChapterCountFilter.NONE) {
                                    ChapterCountFilter.NONE
                                } else {
                                    option
                                }
                        },
                        label = {
                            Text(option.label, style = MaterialTheme.typography.labelMedium)
                        },
                        shape = RoundedCornerShape(20.dp),
                        border = null,
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(16.dp))

            // ─── Section 2: Status ───
            Text(
                text = "Trạng thái",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            FilterChip(
                selected = localCompleted,
                onClick = { localCompleted = !localCompleted },
                label = {
                    Text("Chỉ truyện Full", style = MaterialTheme.typography.labelMedium)
                },
                shape = RoundedCornerShape(20.dp),
                border = null,
                colors =
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ),
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(16.dp))

            // ─── Section 3: Audience (Wikidich) ───
            if (activeSource == SourceIds.WIKIDICH) {
                Text(
                    text = "Đối tượng độc giả (Wikidich)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                FilterChip(
                    selected = localMaleOnly,
                    onClick = { localMaleOnly = !localMaleOnly },
                    label = {
                        Text("Truyện nam", style = MaterialTheme.typography.labelMedium)
                    },
                    leadingIcon =
                        if (localMaleOnly) {
                            {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                    shape = RoundedCornerShape(20.dp),
                    border = null,
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                )

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(16.dp))
            }

            // ─── Section 4: Genre ───
            Text(
                text = "Thể loại",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            if (activeSource != SourceIds.WIKIDICH && hasKeyword) {
                Text(
                    text = "Lưu ý: Nguồn này chỉ lọc theo thể loại khi không nhập từ khóa",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                genres.forEach { genre ->
                    FilterChip(
                        selected = localGenre?.slug == genre.slug,
                        onClick = {
                            localGenre = if (localGenre?.slug == genre.slug) null else genre
                        },
                        label = {
                            Text(genre.name, style = MaterialTheme.typography.labelMedium)
                        },
                        shape = RoundedCornerShape(20.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = { onApply(localGenre, localChapterFilter, localCompleted, localMaleOnly) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Áp dụng bộ lọc", style = MaterialTheme.typography.labelLarge)
            }

            if (hasAnyFilter) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onClearAll,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text("Xóa tất cả bộ lọc", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
