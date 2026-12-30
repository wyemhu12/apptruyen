package com.personal.apptruyen.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.repository.ISourceAuthRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.data.repository.SearchHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class SearchViewModel
    @Inject
    constructor(
        private val repository: IStoryRepository,
        private val searchHistoryRepository: SearchHistoryRepository,
        private val authRepository: ISourceAuthRepository,
    ) : ViewModel() {

        data class SearchState(
            val query: String = "",
            val results: ImmutableList<Story> = persistentListOf(),
            val isLoading: Boolean = false,
            val isLoadingMore: Boolean = false,
            val error: String? = null,
            val loadMoreError: String? = null,
            val hasSearched: Boolean = false,
            val submittedQuery: String = "",
            // Filter state
            val selectedGenre: Genre? = null,
            val chapterFilter: ChapterCountFilter = ChapterCountFilter.NONE,
            val completedOnly: Boolean = true, // Mặc định chỉ hiện truyện Full
            val maleOnly: Boolean = true, // Mặc định lọc Truyện nam trên Wikidich
            val isFilterActive: Boolean = false,
            val currentPage: Int = 1,
            val canLoadMore: Boolean = false,
            val activeSource: String = SourceIds.DEFAULT_SINGLE_SOURCE,
        )

        private val _state = MutableStateFlow(SearchState())
        val state: StateFlow<SearchState> = _state.asStateFlow()

        private val _genres = MutableStateFlow<ImmutableList<Genre>>(persistentListOf())
        val genres: StateFlow<ImmutableList<Genre>> = _genres.asStateFlow()

        private val queryExecutor =
            SearchQueryExecutor(
                repository = repository,
                searchHistoryRepository = searchHistoryRepository,
                scope = viewModelScope,
                state = _state,
            )

        val recentSearches: StateFlow<List<String>> =
            searchHistoryRepository
                .getRecentSearches()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        val loginRequiredSources: StateFlow<Set<String>> =
            authRepository.loginRequiredSources
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

        fun dismissLoginPrompt(sourceId: String) {
            authRepository.clearLoginRequired(sourceId)
        }

        /** Autocomplete suggestions: filter recentSearches by current query (>= 2 chars) */
        val searchSuggestions: StateFlow<List<String>> =
            combine(
                _state.map { it.query },
                recentSearches,
            ) { query, history ->
                if (query.length < 2) {
                    emptyList()
                } else {
                    history.filter { it.contains(query, ignoreCase = true) && !it.equals(query, ignoreCase = true) }
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        private var lastObservedSource: String? = null
        private var appliedInitialQuery: String? = null

        init {
            loadGenres()
            observeActiveSourceChanges()
        }

        private fun observeActiveSourceChanges() {
            viewModelScope.launch {
                repository.observeActiveSource().collectLatest { sourceId ->
                    val previous = lastObservedSource
                    lastObservedSource = sourceId
                    _state.update { it.copy(activeSource = sourceId) }
                    if (previous != null && previous != sourceId) {
                        handleActiveSourceSwitched()
                    }
                }
            }
        }

        private suspend fun handleActiveSourceSwitched() {
            val newGenres =
                try {
                    repository.getGenreList().toImmutableList()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to reload genres after source switch")
                    persistentListOf()
                }
            _genres.value = newGenres
            val current = _state.value
            val validGenre = current.selectedGenre?.takeIf { g -> newGenres.any { it.slug == g.slug } }
            val filterActive =
                SearchFilterProcessor.hasAnyNonDefaultFilter(
                    genre = validGenre,
                    chapterFilter = current.chapterFilter,
                    completedOnly = current.completedOnly,
                    maleOnly = current.maleOnly,
                    activeSource = current.activeSource,
                )
            _state.update {
                it.copy(
                    selectedGenre = validGenre,
                    isFilterActive = filterActive,
                    error = null,
                )
            }
            val s = _state.value
            if (s.query.trim().isNotBlank() && s.hasSearched) {
                search()
            } else if (s.selectedGenre != null) {
                queryExecutor.browseByGenre(s.selectedGenre, s.chapterFilter)
            } else if (s.isFilterActive) {
                queryExecutor.browseByFilterOnly(s.chapterFilter)
            } else if (s.hasSearched || (current.selectedGenre != null && validGenre == null)) {
                clearFilter()
            }
        }

        fun selectSource(sourceId: String) {
            if (sourceId !in SourceIds.ALL_ACTIVE_SOURCES || sourceId == _state.value.activeSource) return
            viewModelScope.launch {
                repository.setActiveSource(sourceId)
            }
        }

        private fun loadGenres() {
            viewModelScope.launch {
                try {
                    _genres.value = repository.getGenreList().toImmutableList()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.w(e, "Failed to load genres for search screen")
                }
            }
        }

        fun onQueryChange(query: String) {
            _state.update { it.copy(query = query) }
        }

        /**
         * Apply initial route query at most once per ViewModel lifecycle so Back navigation
         * never re-triggers search or wipes scroll position.
         */
        fun initializeQueryIfNeeded(initialQuery: String) {
            val trimmed = initialQuery.trim()
            if (trimmed.isBlank() || appliedInitialQuery == trimmed) return
            appliedInitialQuery = trimmed
            onQueryChange(trimmed)
            search()
        }

        fun search() = queryExecutor.search()

        fun applyFilter(
            genre: Genre?,
            chapterFilter: ChapterCountFilter = ChapterCountFilter.NONE,
        ) {
            applyAllFilters(
                genre = genre,
                chapterFilter = chapterFilter,
                completedOnly = _state.value.completedOnly,
                maleOnly = _state.value.maleOnly,
            )
        }

        /**
         * Apply all filters at once from the unified FilterBottomSheet.
         * completedOnly=true và maleOnly=true là default, nên chỉ tính "active filter" khi user TẮT (=false).
         */
        fun applyAllFilters(
            genre: Genre?,
            chapterFilter: ChapterCountFilter,
            completedOnly: Boolean,
            maleOnly: Boolean,
        ) {
            val hasKeyword =
                _state.value.query
                    .trim()
                    .isNotBlank()
            val hasAnyFilter =
                SearchFilterProcessor.hasAnyNonDefaultFilter(
                    genre = genre,
                    chapterFilter = chapterFilter,
                    completedOnly = completedOnly,
                    maleOnly = maleOnly,
                    activeSource = _state.value.activeSource,
                )

            _state.update {
                it.copy(
                    selectedGenre = genre,
                    chapterFilter = chapterFilter,
                    completedOnly = completedOnly,
                    maleOnly = maleOnly,
                    isFilterActive = hasAnyFilter,
                )
            }

            if (hasKeyword) {
                search()
            } else if (genre != null) {
                queryExecutor.browseByGenre(genre, chapterFilter)
            } else if (hasAnyFilter) {
                queryExecutor.browseByFilterOnly(chapterFilter)
            } else if (_state.value.hasSearched) {
                clearFilter()
            }
        }

        /**
         * Clear all filters but preserve query text.
         */
        fun clearAllFilters() {
            val currentQuery = _state.value.query
            val hadSearched = _state.value.hasSearched
            _state.update {
                it.copy(
                    selectedGenre = null,
                    chapterFilter = ChapterCountFilter.NONE,
                    completedOnly = true, // Reset về default (Full)
                    maleOnly = true, // Reset về default (Truyện nam)
                    isFilterActive = false,
                )
            }
            if (currentQuery.trim().isNotBlank() && hadSearched) {
                search()
            } else if (hadSearched) {
                clearFilter()
            }
        }

        fun toggleCompletedFilter() {
            val newValue = !_state.value.completedOnly
            // completedOnly=true là default → tắt nó (=false) mới là active filter
            _state.update {
                it.copy(
                    completedOnly = newValue,
                    isFilterActive =
                        SearchFilterProcessor.hasAnyNonDefaultFilter(
                            genre = it.selectedGenre,
                            chapterFilter = it.chapterFilter,
                            completedOnly = newValue,
                            maleOnly = it.maleOnly,
                            activeSource = it.activeSource,
                        ),
                )
            }
            reapplyAfterFilterToggle()
        }

        fun toggleMaleFilter() {
            val newValue = !_state.value.maleOnly
            _state.update {
                it.copy(
                    maleOnly = newValue,
                    isFilterActive =
                        SearchFilterProcessor.hasAnyNonDefaultFilter(
                            genre = it.selectedGenre,
                            chapterFilter = it.chapterFilter,
                            completedOnly = it.completedOnly,
                            maleOnly = newValue,
                            activeSource = it.activeSource,
                        ),
                )
            }
            reapplyAfterFilterToggle()
        }

        private fun reapplyAfterFilterToggle() {
            val s = _state.value
            if (!s.hasSearched) return
            val hasKeyword = s.query.trim().isNotBlank()
            when {
                hasKeyword -> search()
                s.selectedGenre != null -> queryExecutor.browseByGenre(s.selectedGenre, s.chapterFilter)
                s.isFilterActive -> queryExecutor.browseByFilterOnly(s.chapterFilter)
                else -> clearFilter()
            }
        }

        fun loadMore() = loadMoreFilterResults()

        fun loadMoreFilterResults() = queryExecutor.loadMoreFilterResults()

        fun retryLoadMore() = queryExecutor.retryLoadMore()

        fun clearFilter() = queryExecutor.cancelAndReset()

        fun searchFromHistory(query: String) {
            onQueryChange(query)
            search()
        }

        fun deleteHistoryItem(query: String) {
            viewModelScope.launch {
                searchHistoryRepository.deleteSearch(query)
            }
        }

        fun clearHistory() {
            viewModelScope.launch {
                searchHistoryRepository.clearSearchHistory()
            }
        }
    }
