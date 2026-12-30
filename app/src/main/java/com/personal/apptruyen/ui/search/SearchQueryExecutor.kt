package com.personal.apptruyen.ui.search

import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.remote.ScraperException
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.data.repository.SearchHistoryRepository
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Executes keyword searches, genre/filter browsing, and pagination for SearchViewModel.
 */
internal class SearchQueryExecutor(
    private val repository: IStoryRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<SearchViewModel.SearchState>,
) {
    private var searchJob: Job? = null
    private var lastSubmittedQuery: String = ""

    fun search() {
        val query = state.value.query.trim()
        if (query.isBlank()) return

        lastSubmittedQuery = query
        searchJob?.cancel()
        searchJob =
            scope.launch {
                state.update {
                    it.copy(
                        isLoading = true,
                        error = null,
                        loadMoreError = null,
                        currentPage = 1,
                        canLoadMore = false,
                    )
                }
                try {
                    val snapshot = state.value
                    val isWikidich = snapshot.activeSource == SourceIds.WIKIDICH
                    val rawResults =
                        if (isWikidich) {
                            repository.searchStories(
                                keyword = query,
                                completedOnly = snapshot.completedOnly,
                                page = 1,
                                maleOnly = snapshot.maleOnly,
                                genreSlug = snapshot.selectedGenre?.slug,
                            )
                        } else {
                            // Keyword search trên TTV / SsTruyện luôn pass completedOnly=false
                            // vì HTML kết quả không có status đầy đủ, lọc client-side qua applyLocalFilters.
                            repository.searchStories(query, completedOnly = false)
                        }
                    val after = state.value
                    val filtered =
                        SearchFilterProcessor
                            .applyLocalFilters(
                                stories = rawResults,
                                genre = after.selectedGenre,
                                chapterFilter = after.chapterFilter,
                                completedOnly = after.completedOnly,
                                maleOnly = after.maleOnly,
                            ).toImmutableList()
                    val canLoadMore =
                        isWikidich &&
                            rawResults.isNotEmpty() &&
                            after.chapterFilter == ChapterCountFilter.NONE
                    state.update {
                        it.copy(
                            results = filtered,
                            isLoading = false,
                            hasSearched = true,
                            submittedQuery = query,
                            currentPage = 1,
                            canLoadMore = canLoadMore,
                            error = null,
                        )
                    }
                    if (rawResults.isNotEmpty()) {
                        searchHistoryRepository.saveSearch(query)
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    state.update {
                        it.copy(
                            isLoading = false,
                            hasSearched = true,
                            error =
                                (e as? ScraperException)?.message
                                    ?: "Không thể kết nối. Vui lòng kiểm tra mạng và thử lại.",
                        )
                    }
                }
            }
    }

    /**
     * Browse by genre from server (no keyword).
     */
    fun browseByGenre(
        genre: Genre,
        chapterFilter: ChapterCountFilter,
    ) {
        lastSubmittedQuery = ""
        searchJob?.cancel()
        searchJob =
            scope.launch {
                state.update {
                    it.copy(
                        isLoading = true,
                        error = null,
                        loadMoreError = null,
                        submittedQuery = "",
                        currentPage = 1,
                        canLoadMore = false,
                    )
                }
                try {
                    val snapshot = state.value
                    val results =
                        repository.getStoriesByGenre(
                            genre.slug,
                            page = 1,
                            minChapters = chapterFilter.minChapters,
                            completedOnly = snapshot.completedOnly,
                            maleOnly = snapshot.maleOnly,
                        )
                    state.update {
                        it.copy(
                            results = results.toImmutableList(),
                            isLoading = false,
                            hasSearched = true,
                            canLoadMore = results.isNotEmpty(),
                            error = null,
                        )
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    state.update {
                        it.copy(
                            isLoading = false,
                            hasSearched = true,
                            error =
                                (e as? ScraperException)?.message
                                    ?: "Không thể tải danh sách truyện. Vui lòng thử lại.",
                        )
                    }
                }
            }
    }

    /**
     * Browse stories when only chapter count, completion status, or male filter is selected (no keyword, no genre).
     */
    fun browseByFilterOnly(chapterFilter: ChapterCountFilter) {
        lastSubmittedQuery = ""
        searchJob?.cancel()
        searchJob =
            scope.launch {
                state.update {
                    it.copy(
                        isLoading = true,
                        error = null,
                        loadMoreError = null,
                        hasSearched = true,
                        submittedQuery = "",
                        currentPage = 1,
                        canLoadMore = false,
                    )
                }
                try {
                    val rawStories =
                        repository.getCompletedStories(
                            page = 1,
                            maleOnly = state.value.maleOnly,
                        )
                    val after = state.value
                    val filtered =
                        SearchFilterProcessor.applyLocalFilters(
                            stories = rawStories,
                            genre = after.selectedGenre,
                            chapterFilter = after.chapterFilter,
                            completedOnly = after.completedOnly,
                            maleOnly = after.maleOnly,
                        )
                    state.update {
                        it.copy(
                            results = filtered.toImmutableList(),
                            isLoading = false,
                            currentPage = 1,
                            canLoadMore = rawStories.isNotEmpty() && chapterFilter == ChapterCountFilter.NONE,
                            error = null,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    state.update {
                        it.copy(
                            isLoading = false,
                            hasSearched = true,
                            error =
                                (e as? ScraperException)?.message
                                    ?: "Không thể tải danh sách truyện. Vui lòng thử lại.",
                        )
                    }
                }
            }
    }

    fun loadMoreFilterResults() {
        val current = state.value
        if (current.isLoading ||
            current.isLoadingMore ||
            !current.canLoadMore ||
            (!current.isFilterActive && !current.hasSearched)
        ) {
            return
        }

        val nextPage = current.currentPage + 1
        val minChapters = current.chapterFilter.minChapters

        searchJob?.cancel()
        searchJob =
            scope.launch {
                state.update { it.copy(isLoadingMore = true, loadMoreError = null) }
                try {
                    val moreResults =
                        when {
                            lastSubmittedQuery.isNotBlank() -> {
                                val rawMore =
                                    repository.searchStories(
                                        keyword = lastSubmittedQuery,
                                        completedOnly = current.completedOnly,
                                        page = nextPage,
                                        maleOnly = current.maleOnly,
                                        genreSlug = current.selectedGenre?.slug,
                                    )
                                SearchFilterProcessor.applyLocalFilters(
                                    stories = rawMore,
                                    genre = current.selectedGenre,
                                    chapterFilter = current.chapterFilter,
                                    completedOnly = current.completedOnly,
                                    maleOnly = current.maleOnly,
                                )
                            }
                            current.selectedGenre != null -> {
                                repository.getStoriesByGenre(
                                    current.selectedGenre.slug,
                                    page = nextPage,
                                    minChapters = minChapters,
                                    completedOnly = current.completedOnly,
                                    maleOnly = current.maleOnly,
                                )
                            }
                            current.isFilterActive -> {
                                val rawMore =
                                    repository.getCompletedStories(
                                        page = nextPage,
                                        maleOnly = current.maleOnly,
                                    )
                                SearchFilterProcessor.applyLocalFilters(
                                    stories = rawMore,
                                    genre = current.selectedGenre,
                                    chapterFilter = current.chapterFilter,
                                    completedOnly = current.completedOnly,
                                    maleOnly = current.maleOnly,
                                )
                            }
                            else -> emptyList()
                        }
                    state.update {
                        val merged = SearchFilterProcessor.deduplicateStories(it.results + moreResults)
                        val hasNewItems = merged.size > it.results.size
                        it.copy(
                            results = merged.toImmutableList(),
                            isLoadingMore = false,
                            loadMoreError = null,
                            currentPage = if (hasNewItems) nextPage else it.currentPage,
                            canLoadMore = moreResults.isNotEmpty() && hasNewItems,
                        )
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    state.update {
                        it.copy(
                            isLoadingMore = false,
                            canLoadMore = false,
                            loadMoreError =
                                (e as? ScraperException)?.message
                                    ?: "Không thể tải thêm truyện. Vui lòng thử lại.",
                        )
                    }
                }
            }
    }

    fun retryLoadMore() {
        if (state.value.isLoadingMore || state.value.loadMoreError == null) return
        state.update { it.copy(canLoadMore = true, loadMoreError = null) }
        loadMoreFilterResults()
    }

    fun cancelAndReset() {
        searchJob?.cancel()
        lastSubmittedQuery = ""
        state.value = SearchViewModel.SearchState(activeSource = state.value.activeSource)
    }
}
