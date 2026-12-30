package com.personal.apptruyen.ui.detail

import com.personal.apptruyen.data.repository.ITextReplacementRepository
import com.personal.apptruyen.util.TextReplacementHelper
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Manages per-story text replacement rules and story-settings sheet visibility for StoryDetailViewModel.
 */
internal class StoryDetailReplacementDelegate(
    private val textReplacementRepository: ITextReplacementRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<StoryDetailViewModel.DetailState>,
    private val effectiveStoryIdProvider: () -> String,
) {
    fun loadStoryReplacements(targetId: String = effectiveStoryIdProvider()) {
        if (targetId.isBlank()) return
        scope.launch {
            val data = textReplacementRepository.getStoryReplacements(targetId)
            if (data != null) {
                state.update { s ->
                    s.copy(
                        storyReplacementsEnabled = data.storyReplacementsEnabled,
                        storyReplacements =
                            TextReplacementHelper
                                .parseCustomReplacements(
                                    data.storyCustomReplacements,
                                ).toImmutableList(),
                    )
                }
            }
        }
    }

    fun toggleStoryReplacements() {
        val newValue = !state.value.storyReplacementsEnabled
        state.update { it.copy(storyReplacementsEnabled = newValue) }
        scope.launch {
            textReplacementRepository.setStoryReplacementsEnabled(effectiveStoryIdProvider(), newValue)
        }
    }

    fun addStoryReplacement(
        from: String,
        to: String,
    ) {
        scope.launch {
            val targetId = effectiveStoryIdProvider()
            textReplacementRepository.addStoryReplacement(targetId, from, to)
            loadStoryReplacements(targetId)
        }
    }

    fun removeStoryReplacement(index: Int) {
        scope.launch {
            val targetId = effectiveStoryIdProvider()
            textReplacementRepository.removeStoryReplacement(targetId, index)
            loadStoryReplacements(targetId)
        }
    }

    /**
     * Gửi 1 cặp thay thế từ per-story sang cài đặt tổng (global DataStore).
     * @return true nếu thêm thành công, false nếu đã tồn tại
     */
    suspend fun sendReplacementToGlobal(
        from: String,
        to: String,
    ): Boolean = textReplacementRepository.sendReplacementToGlobal(from, to)

    fun toggleStorySettings() {
        state.update { it.copy(showStorySettings = !it.showStorySettings) }
    }
}
