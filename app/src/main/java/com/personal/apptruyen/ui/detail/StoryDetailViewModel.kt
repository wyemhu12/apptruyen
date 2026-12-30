package com.personal.apptruyen.ui.detail

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ReadingProgress
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.remote.ScraperException
import com.personal.apptruyen.data.repository.DownloadProgress
import com.personal.apptruyen.data.repository.IReadingProgressRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.data.repository.ITextReplacementRepository
import com.personal.apptruyen.ui.navigation.NavigationUtils
import com.personal.apptruyen.ui.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class StoryDetailViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val repository: IStoryRepository,
        private val textReplacementRepository: ITextReplacementRepository,
        private val readingProgressRepository: IReadingProgressRepository,
        private val application: Application,
    ) : ViewModel() {

        private val storyId: String = NavigationUtils.decodeRouteParam(savedStateHandle["storyId"] ?: "")
        private val storyUrl: String = savedStateHandle["storyUrl"] ?: ""

        data class DetailState(
            val story: Story? = null,
            val chapters: ImmutableList<Chapter> = persistentListOf(), // toàn bộ (dùng cho download)
            val displayedChapters: ImmutableList<Chapter> = persistentListOf(), // hiển thị (lazy paged)
            val displayedChapterLimit: Int = 100,
            val isChapterSortDescending: Boolean = false,
            val chapterSearchQuery: String = "",
            val totalChapterCount: Int = 0,
            val downloadedChapterCount: Int = 0,
            val canLoadMoreChapters: Boolean = false,
            val isLoadingMoreChapters: Boolean = false,
            val readingProgress: ReadingProgress? = null,
            val isLoading: Boolean = true,
            val error: String? = null,
            val snackbarMessage: String? = null,
            val isPreparingDownload: Boolean = false,
            val isDownloading: Boolean = false,
            val downloadProgress: DownloadProgress? = null,
            // Per-story text replacement
            val storyReplacementsEnabled: Boolean = false,
            val storyReplacements: ImmutableList<Pair<String, String>> = persistentListOf(),
            val showStorySettings: Boolean = false,
        ) {
            val lastReadChapter: Int?
                get() = readingProgress?.lastChapterNumber?.takeIf { it > 0 }

            val effectiveTotalChapters: Int
                get() = maxOf(story?.totalChapters ?: 0, totalChapterCount)

            val downloadedSummaryText: String?
                get() =
                    when {
                        downloadedChapterCount <= 0 -> null
                        effectiveTotalChapters > 0 -> "Đã tải $downloadedChapterCount / $effectiveTotalChapters chương"
                        else -> "$downloadedChapterCount chương đã tải"
                    }
        }

        private val _state = MutableStateFlow(DetailState())
        val state: StateFlow<DetailState> = _state.asStateFlow()

        private var observerJob: Job? = null
        private var backgroundCrawlJob: Job? = null
        private var progressObserverJob: Job? = null
        private var storyObserverJob: Job? = null
        private var isLoadingMoreChapters: Boolean = false
        private val chapterPageSize = 100

        private val replacementDelegate =
            StoryDetailReplacementDelegate(
                textReplacementRepository = textReplacementRepository,
                scope = viewModelScope,
                state = _state,
                effectiveStoryIdProvider = { effectiveStoryId() },
            )

        private val downloadDelegate =
            StoryDetailDownloadDelegate(
                storyId = storyId,
                repository = repository,
                application = application,
                scope = viewModelScope,
                state = _state,
                effectiveStoryIdProvider = { effectiveStoryId() },
                backgroundCrawlJobProvider = { backgroundCrawlJob },
            )

        init {
            loadStoryDetail()
            downloadDelegate.observeDownloadService()
            replacementDelegate.loadStoryReplacements()
        }

        private fun effectiveStoryId(): String =
            _state.value.story
                ?.id
                ?.ifBlank { storyId }
                ?: storyId

        fun toggleChapterSort() {
            _state.update { s ->
                val newDescending = !s.isChapterSortDescending
                val (newDisplayed, canLoadMore) =
                    filterAndSortChapters(
                        allChapters = s.chapters,
                        query = s.chapterSearchQuery,
                        isDescending = newDescending,
                        limit = s.displayedChapterLimit,
                    )
                s.copy(
                    isChapterSortDescending = newDescending,
                    displayedChapters = newDisplayed,
                    canLoadMoreChapters = canLoadMore,
                )
            }
        }

        fun onChapterSearchQueryChange(query: String) {
            _state.update { s ->
                val (newDisplayed, canLoadMore) =
                    filterAndSortChapters(
                        allChapters = s.chapters,
                        query = query,
                        isDescending = s.isChapterSortDescending,
                        limit = s.displayedChapterLimit,
                    )
                s.copy(
                    chapterSearchQuery = query,
                    displayedChapters = newDisplayed,
                    canLoadMoreChapters = canLoadMore,
                )
            }
        }

        fun toggleStoryReplacements() = replacementDelegate.toggleStoryReplacements()

        fun addStoryReplacement(
            from: String,
            to: String,
        ) = replacementDelegate.addStoryReplacement(from, to)

        fun removeStoryReplacement(index: Int) = replacementDelegate.removeStoryReplacement(index)

        suspend fun sendReplacementToGlobal(
            from: String,
            to: String,
        ): Boolean = replacementDelegate.sendReplacementToGlobal(from, to)

        fun toggleStorySettings() = replacementDelegate.toggleStorySettings()

        private fun loadStoryDetail() {
            viewModelScope.launch {
                _state.update { it.copy(isLoading = true, error = null) }
                try {
                    val decodedUrl = Screen.StoryDetail.decodeUrl(storyUrl)
                    val story = repository.getStoryDetail(decodedUrl)
                    if (story.id.isNotBlank() && story.id != storyId) {
                        replacementDelegate.loadStoryReplacements(story.id)
                    }

                    // Phase 1: First page chapters + reading progress in parallel → display INSTANTLY
                    val (chapterListResult, progress) =
                        coroutineScope {
                            val chaptersDeferred = async { repository.getFirstPageChapterList(decodedUrl, story.id) }
                            val progressDeferred = async { readingProgressRepository.getReadingProgress(story.id) }
                            chaptersDeferred.await() to progressDeferred.await()
                        }
                    val (firstPageChapters, totalPages) = chapterListResult

                    val totalCount = repository.getChapterCount(story.id)
                    val displayPage = repository.getChaptersPaged(story.id, chapterPageSize, 0)
                    val initialDownloadedCount =
                        maxOf(
                            firstPageChapters.count { it.isDownloaded },
                            displayPage.count { it.isDownloaded },
                        )

                    _state.update { s ->
                        val initialAllChapters =
                            if (firstPageChapters.size >= displayPage.size) firstPageChapters else displayPage
                        val (initialDisplayed, canLoadMoreFromFilter) =
                            filterAndSortChapters(
                                allChapters = initialAllChapters,
                                query = s.chapterSearchQuery,
                                isDescending = s.isChapterSortDescending,
                                limit = s.displayedChapterLimit,
                            )
                        s.copy(
                            story = story,
                            chapters = initialAllChapters.toImmutableList(),
                            displayedChapters = initialDisplayed,
                            totalChapterCount = totalCount,
                            downloadedChapterCount = initialDownloadedCount,
                            canLoadMoreChapters =
                                if (s.chapterSearchQuery.isBlank() && !s.isChapterSortDescending) {
                                    initialDisplayed.size < maxOf(totalCount, initialAllChapters.size)
                                } else {
                                    canLoadMoreFromFilter
                                },
                            readingProgress = progress,
                            isLoading = false,
                        )
                    }

                    observeStoryData(story.id)

                    // Phase 2: Background crawl remaining pages (2..totalPages)
                    if (totalPages > 1) {
                        backgroundCrawlJob?.cancel()
                        backgroundCrawlJob =
                            viewModelScope.launch {
                                try {
                                    repository.loadRemainingChapters(decodedUrl, story.id, totalPages)
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    Timber.tag("StoryDetail").d(e, "Background chapter crawl failed")
                                }
                            }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.tag("StoryDetail").e(e, "Failed to load story detail for %s", storyUrl)
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error =
                                (e as? ScraperException)?.message
                                    ?: "Không thể tải thông tin truyện. Vui lòng kiểm tra mạng và thử lại.",
                        )
                    }
                }
            }
        }

        private fun observeStoryData(id: String) {
            observerJob?.cancel()
            observerJob =
                repository
                    .observeChapters(id)
                    .onEach { updatedChapters ->
                        _state.update { s ->
                            val limit = s.displayedChapterLimit.coerceAtLeast(chapterPageSize)
                            val (newDisplayed, canLoadMore) =
                                filterAndSortChapters(
                                    allChapters = updatedChapters,
                                    query = s.chapterSearchQuery,
                                    isDescending = s.isChapterSortDescending,
                                    limit = limit,
                                )
                            s.copy(
                                chapters = updatedChapters.toImmutableList(),
                                totalChapterCount = updatedChapters.size,
                                downloadedChapterCount = updatedChapters.count { it.isDownloaded },
                                displayedChapterLimit = limit,
                                displayedChapters = newDisplayed,
                                canLoadMoreChapters = canLoadMore,
                            )
                        }
                    }.launchIn(viewModelScope)

            // Observe reading progress — tự cập nhật khi user quay lại từ ReaderScreen
            progressObserverJob?.cancel()
            progressObserverJob =
                readingProgressRepository
                    .observeReadingProgress(id)
                    .onEach { updatedProgress ->
                        _state.update { s -> s.copy(readingProgress = updatedProgress) }
                    }.launchIn(viewModelScope)

            storyObserverJob?.cancel()
            storyObserverJob =
                repository
                    .observeStory(id)
                    .onEach { updatedStory ->
                        if (updatedStory != null) {
                            _state.update { s -> s.copy(story = updatedStory) }
                        }
                    }.launchIn(viewModelScope)
        }

        fun loadMoreChapters() {
            val currentState = _state.value
            if (!currentState.canLoadMoreChapters || isLoadingMoreChapters) return
            isLoadingMoreChapters = true
            _state.update { it.copy(isLoadingMoreChapters = true) }

            viewModelScope.launch {
                try {
                    val id = currentState.story?.id ?: return@launch
                    val offset = currentState.displayedChapters.size
                    val nextPage =
                        if (currentState.chapters.size < currentState.totalChapterCount &&
                            currentState.chapterSearchQuery.isBlank() &&
                            !currentState.isChapterSortDescending
                        ) {
                            repository.getChaptersPaged(id, chapterPageSize, offset)
                        } else {
                            emptyList()
                        }
                    _state.update { s ->
                        val mergedChapters =
                            if (nextPage.isNotEmpty()) {
                                (s.chapters + nextPage).distinctBy { it.chapterNumber }.toImmutableList()
                            } else {
                                s.chapters
                            }
                        val newLimit = s.displayedChapterLimit + chapterPageSize
                        val (newDisplayed, canLoadMoreFromFilter) =
                            filterAndSortChapters(
                                allChapters = mergedChapters,
                                query = s.chapterSearchQuery,
                                isDescending = s.isChapterSortDescending,
                                limit = newLimit,
                            )
                        val canLoadMore =
                            if (s.chapterSearchQuery.isBlank() && !s.isChapterSortDescending) {
                                newDisplayed.size < maxOf(s.totalChapterCount, mergedChapters.size)
                            } else {
                                canLoadMoreFromFilter
                            }
                        s.copy(
                            chapters = mergedChapters,
                            displayedChapterLimit = newLimit,
                            displayedChapters = newDisplayed,
                            canLoadMoreChapters = canLoadMore,
                        )
                    }
                } finally {
                    isLoadingMoreChapters = false
                    _state.update { it.copy(isLoadingMoreChapters = false) }
                }
            }
        }

        fun downloadChapters(count: Int) = downloadDelegate.downloadChapters(count)

        fun downloadAll() = downloadDelegate.downloadAll()

        fun downloadRange(
            from: Int,
            to: Int,
        ) = downloadDelegate.downloadRange(from, to)

        fun clearSnackbarMessage() = _state.update { it.copy(snackbarMessage = null) }

        fun cancelDownload() = downloadDelegate.cancelDownload()

        fun resolveChapterUrlForReading(chapterNumber: Int): String =
            StoryDetailChapterHelper.resolveChapterUrlForReading(
                chapters = _state.value.chapters,
                storyUrl = _state.value.story?.url,
                fallbackRouteUrl = Screen.StoryDetail.decodeUrl(storyUrl),
                chapterNumber = chapterNumber,
            )

        fun retry() {
            loadStoryDetail()
        }

        companion object {
            fun filterAndSortChapters(
                allChapters: List<Chapter>,
                query: String,
                isDescending: Boolean,
                limit: Int,
            ): Pair<ImmutableList<Chapter>, Boolean> =
                StoryDetailChapterHelper.filterAndSortChapters(
                    allChapters = allChapters,
                    query = query,
                    isDescending = isDescending,
                    limit = limit,
                )
        }
    }
