package com.personal.apptruyen.ui.reader

import com.personal.apptruyen.data.model.ReadingProgress
import com.personal.apptruyen.data.repository.IReadingProgressRepository
import com.personal.apptruyen.data.repository.ReadingStatsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Tracks reader scroll position, reading session duration, and chapter-read statistics.
 */
internal class ReaderSessionTracker(
    private val storyId: String,
    private val readingProgressRepository: IReadingProgressRepository,
    private val readingStatsRepository: ReadingStatsRepository,
    private val scope: CoroutineScope,
    private val appScope: CoroutineScope,
    private val state: MutableStateFlow<ReaderViewModel.ReaderState>,
    private val timeProvider: () -> Long,
) {
    @Volatile
    var currentScrollPosition: Int = 0
    private var sessionStartTime: Long = timeProvider()

    fun recordChapterReadOnTransition(targetChapterNumber: Int) {
        if (targetChapterNumber == state.value.currentChapterNumber) return
        scope.launch {
            try {
                readingStatsRepository.recordChapterRead()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.tag("ReaderVM").w(e, "Failed to record chapter read stat")
            }
        }
    }

    fun saveScrollPosition(
        position: Int,
        chapterNumber: Int = -1,
    ) {
        val currentState = state.value
        if (currentState.isLoading ||
            currentState.isLoadingNextChapter ||
            currentState.isLoadingPrevChapter ||
            currentState.error != null ||
            currentState.paragraphs.isEmpty()
        ) {
            return
        }
        if (chapterNumber != -1 && chapterNumber != currentState.currentChapterNumber) {
            return
        }
        val safePos = position.coerceAtLeast(0)
        currentScrollPosition = safePos
        state.update { it.copy(initialScrollIndex = safePos) }
        val chapterNum = currentState.currentChapterNumber
        // Dùng appScope thay vì viewModelScope vì khi user bấm Back,
        // viewModelScope bị cancel trong onCleared() TRƯỚC KHI DisposableEffect
        // onDispose() kịp gọi saveScrollPosition() → progress mất.
        appScope.launch {
            try {
                readingProgressRepository.saveReadingProgress(
                    ReadingProgress(
                        storyId = storyId,
                        lastChapterNumber = chapterNum,
                        scrollPosition = safePos,
                    ),
                )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.tag("ReaderVM").w(e, "Failed to save scroll position")
            }
        }
    }

    fun flushReadingSession() {
        val start = sessionStartTime
        if (start <= 0L) return
        val now = timeProvider()
        sessionStartTime = 0L
        val durationMs = now - start
        if (durationMs >= ReaderViewModel.MIN_READING_SESSION_MS) {
            appScope.launch {
                try {
                    readingStatsRepository.recordReadingSession(durationMs, storyId)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.tag("ReaderVM").w(e, "Failed to record reading session")
                }
            }
        }
    }

    fun onReaderResumed() {
        if (sessionStartTime <= 0L) {
            sessionStartTime = timeProvider()
        }
    }

    fun onReaderPaused() {
        flushReadingSession()
    }

    fun saveFinalProgressOnCleared() {
        val currentState = state.value
        if (!currentState.isLoading &&
            !currentState.isLoadingNextChapter &&
            !currentState.isLoadingPrevChapter &&
            currentState.error == null &&
            currentState.paragraphs.isNotEmpty()
        ) {
            val chapterNum = currentState.currentChapterNumber
            val scrollPos = currentScrollPosition
            // Final save reading progress — backup vì DisposableEffect onDispose()
            // có thể không kịp chạy trước onCleared()
            appScope.launch {
                try {
                    readingProgressRepository.saveReadingProgress(
                        ReadingProgress(
                            storyId = storyId,
                            lastChapterNumber = chapterNum,
                            scrollPosition = scrollPos,
                        ),
                    )
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.tag("ReaderVM").w(e, "Failed to save final reading progress")
                }
            }
        }
    }
}
