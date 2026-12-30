package com.personal.apptruyen.ui.explore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.remote.ScraperException
import com.personal.apptruyen.data.repository.ISourceAuthRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class ExploreViewModel
    @Inject
    constructor(
        private val repository: IStoryRepository,
        private val authRepository: ISourceAuthRepository,
    ) : ViewModel() {

        data class ExploreState(
            val stories: ImmutableList<Story> = persistentListOf(),
            val genres: ImmutableList<Genre> = persistentListOf(),
            val selectedGenre: Genre? = null,
            val maleOnly: Boolean = true,
            val isLoading: Boolean = false,
            val isLoadingMore: Boolean = false,
            val isRefreshing: Boolean = false,
            val error: String? = null,
            val loadMoreError: String? = null,
            val refreshError: String? = null,
            val currentPage: Int = 1,
            val canLoadMore: Boolean = true,
            val activeSource: String = SourceIds.DEFAULT_SINGLE_SOURCE,
        )

        private val _state = MutableStateFlow(ExploreState())
        val state: StateFlow<ExploreState> = _state.asStateFlow()
        private var loadJob: Job? = null
        private var loadMoreJob: Job? = null
        private var lastObservedSource: String? = null

        val loginRequiredSources: StateFlow<Set<String>> =
            authRepository.loginRequiredSources
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

        fun dismissLoginPrompt(sourceId: String) {
            authRepository.clearLoginRequired(sourceId)
        }

        init {
            loadGenres()
            loadFirstPage()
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
            val currentGenre = _state.value.selectedGenre
            val validGenre = currentGenre?.takeIf { g -> newGenres.any { it.slug == g.slug } }
            _state.update {
                it.copy(
                    genres = newGenres,
                    selectedGenre = validGenre,
                    error = null,
                    loadMoreError = null,
                )
            }
            loadFirstPage()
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
                    val genres = repository.getGenreList()
                    _state.update { it.copy(genres = genres.toImmutableList()) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.w(e, "Failed to load genres for Explore")
                }
            }
        }

        fun selectGenre(genre: Genre?) {
            if (_state.value.selectedGenre == genre) return
            _state.update { it.copy(selectedGenre = genre) }
            loadFirstPage()
        }

        fun toggleMaleOnly() {
            _state.update { it.copy(maleOnly = !it.maleOnly) }
            loadFirstPage()
        }

        fun loadFirstPage() {
            loadJob?.cancel()
            loadMoreJob?.cancel()
            loadJob =
                viewModelScope.launch {
                    val genre = _state.value.selectedGenre
                    val maleOnly = _state.value.maleOnly
                    _state.update {
                        it.copy(
                            isLoading = true,
                            stories = persistentListOf(),
                            error = null,
                            loadMoreError = null,
                            refreshError = null,
                        )
                    }
                    try {
                        val stories =
                            if (genre != null) {
                                repository.getStoriesByGenre(
                                    genre.slug,
                                    page = 1,
                                    completedOnly = true,
                                    maleOnly = maleOnly,
                                )
                            } else {
                                repository.getCompletedStories(
                                    page = 1,
                                    maleOnly = maleOnly,
                                )
                            }
                        _state.update {
                            it.copy(
                                stories = stories.toImmutableList(),
                                isLoading = false,
                                currentPage = 1,
                                canLoadMore = stories.isNotEmpty(),
                            )
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _state.update {
                            it.copy(
                                isLoading = false,
                                error = (e as? ScraperException)?.message ?: "Không thể kết nối. Vui lòng kiểm tra mạng và thử lại.",
                            )
                        }
                    }
                }
        }

        fun loadMore() {
            if (_state.value.isLoadingMore || !_state.value.canLoadMore) return

            loadMoreJob?.cancel()
            loadMoreJob =
                viewModelScope.launch {
                    _state.update { it.copy(isLoadingMore = true, loadMoreError = null) }
                    try {
                        val genre = _state.value.selectedGenre
                        val maleOnly = _state.value.maleOnly
                        val nextPage = _state.value.currentPage + 1
                        val moreStories =
                            if (genre != null) {
                                repository.getStoriesByGenre(
                                    genre.slug,
                                    page = nextPage,
                                    completedOnly = true,
                                    maleOnly = maleOnly,
                                )
                            } else {
                                repository.getCompletedStories(
                                    page = nextPage,
                                    maleOnly = maleOnly,
                                )
                            }
                        _state.update {
                            val merged = deduplicateStories(it.stories + moreStories)
                            val hasNewItems = merged.size > it.stories.size
                            it.copy(
                                stories = merged.toImmutableList(),
                                isLoadingMore = false,
                                loadMoreError = null,
                                currentPage = if (hasNewItems) nextPage else it.currentPage,
                                canLoadMore = moreStories.isNotEmpty() && hasNewItems,
                            )
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _state.update {
                            it.copy(
                                isLoadingMore = false,
                                canLoadMore = false,
                                loadMoreError = (e as? ScraperException)?.message ?: "Không thể tải thêm truyện. Vui lòng thử lại.",
                            )
                        }
                    }
                }
        }

        fun retryLoadMore() {
            if (_state.value.isLoadingMore || _state.value.loadMoreError == null) return
            _state.update { it.copy(canLoadMore = true, loadMoreError = null) }
            loadMore()
        }

        fun clearRefreshError() {
            _state.update { it.copy(refreshError = null) }
        }

        fun refresh() {
            loadFirstPage()
        }

        fun pullToRefresh() {
            loadJob?.cancel()
            loadMoreJob?.cancel()
            loadJob =
                viewModelScope.launch {
                    _state.update { it.copy(isRefreshing = true, error = null, loadMoreError = null, refreshError = null) }
                    try {
                        val genre = _state.value.selectedGenre
                        val maleOnly = _state.value.maleOnly
                        val stories =
                            if (genre != null) {
                                repository.getStoriesByGenre(
                                    genre.slug,
                                    page = 1,
                                    completedOnly = true,
                                    maleOnly = maleOnly,
                                )
                            } else {
                                repository.getCompletedStories(
                                    page = 1,
                                    maleOnly = maleOnly,
                                )
                            }
                        _state.update {
                            it.copy(
                                stories = stories.toImmutableList(),
                                isRefreshing = false,
                                currentPage = 1,
                                canLoadMore = stories.isNotEmpty(),
                                loadMoreError = null,
                            )
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        val message =
                            (e as? ScraperException)?.message
                                ?: "Không thể làm mới dữ liệu. Vui lòng kiểm tra mạng và thử lại."
                        _state.update {
                            if (it.stories.isNotEmpty()) {
                                it.copy(
                                    isRefreshing = false,
                                    refreshError = message,
                                )
                            } else {
                                it.copy(
                                    isRefreshing = false,
                                    error = message,
                                )
                            }
                        }
                    }
                }
        }

        /** Dedup stories by compound key (sourceId:id) to prevent LazyGrid duplicate key crash */
        private fun deduplicateStories(stories: List<Story>): List<Story> {
            val seen = mutableSetOf<String>()
            return stories.filter { story ->
                val compoundKey = "${story.sourceId}:${story.id}"
                seen.add(compoundKey)
            }
        }
    }
