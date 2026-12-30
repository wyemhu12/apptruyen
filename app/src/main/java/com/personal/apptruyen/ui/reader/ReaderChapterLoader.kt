package com.personal.apptruyen.ui.reader

import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ChapterContentResult
import com.personal.apptruyen.data.model.ReadingProgress
import com.personal.apptruyen.data.remote.ScraperException
import com.personal.apptruyen.data.repository.IReadingProgressRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.util.StoryTtsEndSkipConfig
import com.personal.apptruyen.util.TextFormatHelper
import com.personal.apptruyen.util.TextReplacementHelper
import com.personal.apptruyen.util.TextReplacementItem
import com.personal.apptruyen.util.TtsAuthorNoteSkipHelper
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

internal data class ProcessedChapterData(
    val content: String,
    val paragraphs: ImmutableList<String>,
    val ttsContent: String,
    val ttsParagraphCount: Int,
    val ttsSkippedParagraphCount: Int,
    val ttsSkippedInlineIndices: Set<Int> = emptySet(),
)

/**
 * Handles chapter list observation, loading, in-memory prefetch cache, text processing,
 * and chapter-to-chapter navigation for ReaderViewModel.
 */
internal class ReaderChapterLoader(
    private val storyId: String,
    initialChapterUrl: String,
    private val repository: IStoryRepository,
    private val readingProgressRepository: IReadingProgressRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ReaderViewModel.ReaderState>,
    private val contentCache: ConcurrentHashMap<Int, ChapterContentResult>,
    private val ttsController: ReaderTtsController,
    private val settingsDelegate: ReaderSettingsDelegate,
    private val sessionTracker: ReaderSessionTracker,
    private val workDispatcherProvider: () -> CoroutineDispatcher,
) {
    private var chapters: List<Chapter> = emptyList()
    private var currentChapterUrl: String = initialChapterUrl
    private var loadChapterJob: Job? = null
    private var reprocessJob: Job? = null
    private var prefetchJob: Job? = null

    fun loadChapterList() {
        scope.launch {
            repository.observeChapters(storyId).collect { list ->
                if (list.isNotEmpty()) {
                    chapters = list
                    val maxChapter = list.maxOf { it.chapterNumber }
                    state.update {
                        it.copy(
                            totalChapters = maxChapter,
                            hasNextChapter = it.currentChapterNumber < maxChapter,
                            hasPrevChapter = it.currentChapterNumber > 1,
                            chapterList = list.toImmutableList(),
                        )
                    }
                }
            }
        }
    }

    fun loadChapter(
        number: Int,
        url: String,
        autoPlay: Boolean = false,
        scrollToEnd: Boolean = false,
        restoreSavedScroll: Boolean = false,
        pausedTts: Boolean = false,
    ) {
        loadChapterJob?.cancel()
        reprocessJob?.cancel()
        settingsDelegate.cancelPokemonMatchJob()

        val isSameChapter = number == state.value.currentChapterNumber
        if (!isSameChapter || scrollToEnd) {
            sessionTracker.currentScrollPosition = 0
        }
        val resolvedUrl = chapters.find { it.chapterNumber == number }?.url?.takeIf { it.isNotBlank() } ?: url
        currentChapterUrl = resolvedUrl

        state.update {
            it.copy(
                currentChapterNumber = number,
                isLoading = true,
                error = null,
                isLoadingNextChapter = false,
                scrollToEnd = false,
                initialScrollIndex = 0,
                selectedPokemon = null,
                paragraphPokemonMatches = persistentMapOf(),
            )
        }

        loadChapterJob =
            scope.launch {
                try {
                    val cachedResult = contentCache[number]
                    val result =
                        cachedResult ?: repository.getChapterContent(storyId, number, resolvedUrl).also { fetched ->
                            contentCache[number] = fetched
                            trimContentCache(number)
                        }

                    settingsDelegate.settingsLoadedDeferred.await()

                    if (restoreSavedScroll && !scrollToEnd) {
                        val savedProgress =
                            runCatching {
                                readingProgressRepository.getReadingProgress(storyId)
                            }.getOrNull()
                        if (savedProgress != null &&
                            savedProgress.lastChapterNumber == number &&
                            savedProgress.scrollPosition > 0
                        ) {
                            sessionTracker.currentScrollPosition = savedProgress.scrollPosition
                        }
                    } else if (!isSameChapter || scrollToEnd) {
                        sessionTracker.currentScrollPosition = 0
                    }

                    val currentState = state.value
                    val processedChapter =
                        processRawChapterContent(
                            rawContent = result.content,
                            autoFormat = currentState.autoFormatEnabled,
                            textReplace = currentState.textReplacementEnabled,
                            globalCustom = settingsDelegate.customReplacements,
                            storyReplace = settingsDelegate.storyReplacementsEnabled,
                            storyCustom = settingsDelegate.storyCustomReplacements,
                            globalSkipEnabled = currentState.ttsSkipAuthorNoteEnabled,
                            storyConfig = currentState.storyTtsEndSkipConfig,
                        )

                    val chapter = chapters.find { it.chapterNumber == number }
                    val title =
                        result.title?.takeIf { it.isNotBlank() }
                            ?: chapter?.title ?: "Chương $number"
                    val maxChapter = if (chapters.isNotEmpty()) chapters.maxOf { it.chapterNumber } else 0
                    ttsController.applyLoadedChapterMetadata(processedChapter)
                    state.update {
                        it.copy(
                            chapterTitle = title,
                            content = processedChapter.content,
                            paragraphs = processedChapter.paragraphs,
                            ttsSkippedParagraphCount = processedChapter.ttsSkippedParagraphCount,
                            isLoading = false,
                            isLoadingPrevChapter = false,
                            scrollToEnd = scrollToEnd,
                            initialScrollIndex = sessionTracker.currentScrollPosition,
                            currentChapterNumber = number,
                            hasNextChapter = maxChapter == 0 || number < maxChapter,
                            hasPrevChapter = number > 1,
                        )
                    }
                    settingsDelegate.refreshPokemonMatches(
                        processedChapter.paragraphs,
                        state.value.pokemonLookupEnabled,
                    )

                    ttsController.syncLoadedChapterContent(processedChapter, title, autoPlay, pausedTts)

                    readingProgressRepository.saveReadingProgress(
                        ReadingProgress(
                            storyId = storyId,
                            lastChapterNumber = number,
                            scrollPosition = sessionTracker.currentScrollPosition,
                        ),
                    )

                    prefetchAhead(number)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    state.update {
                        it.copy(
                            isLoading = false,
                            isLoadingNextChapter = false,
                            isLoadingPrevChapter = false,
                            error =
                                (e as? ScraperException)?.message
                                    ?: "Không thể tải nội dung chương. Vui lòng kiểm tra kết nối mạng.",
                        )
                    }
                }
            }
    }

    fun reprocessCurrentChapter() {
        val currentNum = state.value.currentChapterNumber
        val cachedRaw = contentCache[currentNum]
        if (cachedRaw == null) {
            if (!state.value.isLoading) {
                loadChapter(currentNum, currentChapterUrl)
            }
            return
        }
        reprocessJob?.cancel()
        reprocessJob =
            scope.launch {
                try {
                    settingsDelegate.settingsLoadedDeferred.await()
                    val s = state.value
                    val processedChapter =
                        processRawChapterContent(
                            rawContent = cachedRaw.content,
                            autoFormat = s.autoFormatEnabled,
                            textReplace = s.textReplacementEnabled,
                            globalCustom = settingsDelegate.customReplacements,
                            storyReplace = settingsDelegate.storyReplacementsEnabled,
                            storyCustom = settingsDelegate.storyCustomReplacements,
                            globalSkipEnabled = s.ttsSkipAuthorNoteEnabled,
                            storyConfig = s.storyTtsEndSkipConfig,
                        )
                    val syncState =
                        ttsController.applyReprocessedChapterState(
                            processedChapter = processedChapter,
                            currentScrollPosition = sessionTracker.currentScrollPosition,
                            hasPreviousParagraphs = s.paragraphs.isNotEmpty(),
                        )
                    settingsDelegate.refreshPokemonMatches(
                        processedChapter.paragraphs,
                        state.value.pokemonLookupEnabled,
                    )
                    ttsController.pushReprocessedContent(processedChapter, state.value.chapterTitle, syncState)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.tag("ReaderVM").w(e, "Failed to reprocess current chapter")
                }
            }
    }

    fun retryLoadChapter() {
        loadChapter(
            state.value.currentChapterNumber,
            currentChapterUrl,
            restoreSavedScroll = sessionTracker.currentScrollPosition == 0,
        )
    }

    fun autoNextChapter() {
        val nextNum = state.value.currentChapterNumber + 1
        val nextChapter = chapters.find { it.chapterNumber == nextNum }
        if (!state.value.hasNextChapter && nextChapter == null) return
        val targetUrl = nextChapter?.url ?: tryConstructChapterUrl(currentChapterUrl, nextNum) ?: return
        sessionTracker.recordChapterReadOnTransition(nextNum)
        loadChapter(nextNum, targetUrl, autoPlay = true)
    }

    fun nextChapter() {
        val nextNum = state.value.currentChapterNumber + 1
        val nextChapter = chapters.find { it.chapterNumber == nextNum }
        if (!state.value.hasNextChapter && nextChapter == null) {
            state.update { it.copy(snackbarMessage = "Bạn đang ở chương cuối cùng") }
            return
        }
        val (wasPlaying, wasPaused) = ttsController.prepareForChapterNavigation()
        val targetUrl = nextChapter?.url ?: tryConstructChapterUrl(currentChapterUrl, nextNum) ?: return
        sessionTracker.recordChapterReadOnTransition(nextNum)
        loadChapter(nextNum, targetUrl, autoPlay = wasPlaying, pausedTts = wasPaused)
    }

    fun prevChapter() {
        val prevNum = state.value.currentChapterNumber - 1
        if (prevNum < 1) return
        val prevChapter = chapters.find { it.chapterNumber == prevNum }
        val (wasPlaying, wasPaused) = ttsController.prepareForChapterNavigation()
        val targetUrl = prevChapter?.url ?: tryConstructChapterUrl(currentChapterUrl, prevNum) ?: return
        sessionTracker.recordChapterReadOnTransition(prevNum)
        loadChapter(prevNum, targetUrl, autoPlay = wasPlaying, pausedTts = wasPaused)
    }

    fun loadNextChapterOnScroll() {
        if (state.value.isLoadingNextChapter || state.value.isLoading) return
        val nextNum = state.value.currentChapterNumber + 1
        val nextChapter = chapters.find { it.chapterNumber == nextNum }
        if (!state.value.hasNextChapter && nextChapter == null) return
        state.update { it.copy(isLoadingNextChapter = true, scrollToEnd = false) }
        ttsController.ttsStop()
        val targetUrl = nextChapter?.url ?: tryConstructChapterUrl(currentChapterUrl, nextNum)
        if (targetUrl != null) {
            sessionTracker.recordChapterReadOnTransition(nextNum)
            loadChapter(nextNum, targetUrl, autoPlay = false)
        } else {
            state.update { it.copy(isLoadingNextChapter = false, hasNextChapter = false) }
        }
    }

    fun loadPrevChapterOnScroll() {
        if (state.value.isLoadingPrevChapter || state.value.isLoading || state.value.isLoadingNextChapter) return
        val currentNum = state.value.currentChapterNumber
        if (currentNum <= 1) return
        val prevNum = currentNum - 1
        val prevChapter = chapters.find { it.chapterNumber == prevNum }
        state.update { it.copy(isLoadingPrevChapter = true, scrollToEnd = true) }
        ttsController.ttsStop()
        val targetUrl = prevChapter?.url ?: tryConstructChapterUrl(currentChapterUrl, prevNum)
        if (targetUrl != null) {
            sessionTracker.recordChapterReadOnTransition(prevNum)
            loadChapter(prevNum, targetUrl, autoPlay = false, scrollToEnd = true)
        } else {
            state.update { it.copy(isLoadingPrevChapter = false) }
        }
    }

    fun navigateToChapter(chapter: Chapter) {
        if (chapter.chapterNumber == state.value.currentChapterNumber &&
            !state.value.isLoading &&
            state.value.error == null
        ) {
            state.update { it.copy(showChapterList = false) }
            return
        }
        val (wasPlaying, wasPaused) = ttsController.prepareForChapterNavigation()
        state.update { it.copy(showChapterList = false) }
        sessionTracker.recordChapterReadOnTransition(chapter.chapterNumber)
        loadChapter(chapter.chapterNumber, chapter.url, autoPlay = wasPlaying, pausedTts = wasPaused)
    }

    private suspend fun processRawChapterContent(
        rawContent: String,
        autoFormat: Boolean,
        textReplace: Boolean,
        globalCustom: List<TextReplacementItem>,
        storyReplace: Boolean,
        storyCustom: List<TextReplacementItem>,
        globalSkipEnabled: Boolean,
        storyConfig: StoryTtsEndSkipConfig,
    ): ProcessedChapterData =
        withContext(workDispatcherProvider()) {
            var processed = rawContent
            if (autoFormat) {
                processed = TextFormatHelper.formatChapter(processed)
            }
            val replaceTransform: (String) -> String = { input ->
                TextReplacementHelper.applyAllReplacementItems(
                    input,
                    textReplace,
                    globalCustom,
                    storyReplace,
                    storyCustom,
                )
            }
            processed = replaceTransform(processed)
            val splitParagraphs =
                if (processed.isBlank()) persistentListOf() else TtsManager.splitIntoParagraphs(processed).toImmutableList()
            val ttsFiltered =
                TtsAuthorNoteSkipHelper.filterChapterForTts(
                    processedContent = processed,
                    splitParagraphs = splitParagraphs,
                    globalSkipEnabled = globalSkipEnabled,
                    storyConfig = storyConfig,
                    rawContent = rawContent,
                    autoFormatEnabled = autoFormat,
                    textReplacementTransform = replaceTransform,
                )
            ProcessedChapterData(
                content = processed,
                paragraphs = splitParagraphs,
                ttsContent = ttsFiltered.ttsContent,
                ttsParagraphCount = ttsFiltered.ttsParagraphs.size,
                ttsSkippedParagraphCount = ttsFiltered.skippedParagraphCount,
                ttsSkippedInlineIndices = ttsFiltered.skippedInlineIndices,
            )
        }

    private fun trimContentCache(protectedChapterNumber: Int) {
        val maxCacheEntries = maxOf(settingsDelegate.prefetchCount + 3, 5)
        while (contentCache.size > maxCacheEntries) {
            val oldest =
                contentCache
                    .keys()
                    .toList()
                    .filter { it != protectedChapterNumber }
                    .minOrNull() ?: break
            contentCache.remove(oldest)
        }
    }

    private fun prefetchAhead(currentNumber: Int) {
        val prefetchCount = settingsDelegate.prefetchCount
        if (prefetchCount <= 0) return
        prefetchJob?.cancel()
        prefetchJob =
            scope.launch {
                for (offset in 1..prefetchCount) {
                    val nextNum = currentNumber + offset
                    if (contentCache.containsKey(nextNum)) continue
                    val nextChapter = chapters.find { it.chapterNumber == nextNum } ?: continue
                    try {
                        val result = repository.getChapterContent(storyId, nextNum, nextChapter.url)
                        contentCache[nextNum] = result
                        trimContentCache(state.value.currentChapterNumber)
                        Timber.tag("ReaderVM").d("Prefetched chapter %d into memory cache", nextNum)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Timber.tag("ReaderVM").d("Prefetch chapter %d failed: %s", nextNum, e.message)
                        break
                    }
                }
            }
    }

    private fun tryConstructChapterUrl(
        currentUrl: String,
        targetNumber: Int,
    ): String? =
        try {
            if (CHAPTER_URL_REGEX.containsMatchIn(currentUrl)) {
                currentUrl.replace(CHAPTER_URL_REGEX, "/chuong-$targetNumber")
            } else {
                null
            }
        } catch (e: Exception) {
            Timber.tag("ReaderVM").w(e, "Failed to construct chapter URL for #%d", targetNumber)
            null
        }

    companion object {
        // Matches both simple pattern /chuong-N and hash pattern /chuong-N-hashId
        private val CHAPTER_URL_REGEX = Regex("/chuong-\\d+(-[A-Za-z0-9_!-]+)?")
    }
}
