package com.personal.apptruyen.ui.detail

import android.app.Application
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.download.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Coordinates chapter downloads and DownloadService progress observation for StoryDetailViewModel.
 */
internal class StoryDetailDownloadDelegate(
    private val storyId: String,
    private val repository: IStoryRepository,
    private val application: Application,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<StoryDetailViewModel.DetailState>,
    private val effectiveStoryIdProvider: () -> String,
    private val backgroundCrawlJobProvider: () -> Job?,
) {
    fun downloadChapters(count: Int) {
        scope.launch {
            val latestChapters = awaitCrawlAndGetLatestChapters()
            val undownloaded =
                latestChapters
                    .filter { !it.isDownloaded }
                    .sortedBy { it.chapterNumber }
                    .take(count)
            if (undownloaded.isEmpty()) {
                state.update { it.copy(snackbarMessage = "Các chương này đã được tải đầy đủ") }
                return@launch
            }
            performDownload(undownloaded)
        }
    }

    fun downloadAll() {
        scope.launch {
            val latestChapters = awaitCrawlAndGetLatestChapters()
            val undownloaded =
                latestChapters
                    .filter { !it.isDownloaded }
                    .sortedBy { it.chapterNumber }
            if (undownloaded.isEmpty()) {
                state.update { it.copy(snackbarMessage = "Các chương này đã được tải đầy đủ") }
                return@launch
            }
            performDownload(undownloaded)
        }
    }

    fun downloadRange(
        from: Int,
        to: Int,
    ) {
        scope.launch {
            val latestChapters = awaitCrawlAndGetLatestChapters()
            val chapters =
                latestChapters
                    .filter { it.chapterNumber in from..to && !it.isDownloaded }
                    .sortedBy { it.chapterNumber }
            if (chapters.isEmpty()) {
                state.update { it.copy(snackbarMessage = "Các chương này đã được tải đầy đủ") }
                return@launch
            }
            performDownload(chapters)
        }
    }

    fun cancelDownload() {
        DownloadService.cancelDownload(application)
    }

    /**
     * Observe DownloadService static StateFlow — cập nhật UI khi service báo progress.
     * Service chạy độc lập, ViewModel chỉ observe.
     */
    fun observeDownloadService() {
        DownloadService.downloadState
            .onEach { downloadState ->
                val matchesCurrentStory = { targetId: String ->
                    targetId == storyId || targetId == state.value.story?.id
                }
                when (downloadState) {
                    is DownloadService.DownloadState.Idle -> {
                        state.update { it.copy(isDownloading = false, downloadProgress = null) }
                    }
                    is DownloadService.DownloadState.Downloading -> {
                        if (matchesCurrentStory(downloadState.storyId)) {
                            state.update {
                                it.copy(
                                    isDownloading = true,
                                    downloadProgress = downloadState.progress,
                                )
                            }
                        }
                    }
                    is DownloadService.DownloadState.Completed -> {
                        if (matchesCurrentStory(downloadState.storyId)) {
                            state.update { it.copy(isDownloading = false, downloadProgress = null) }
                        }
                    }
                    is DownloadService.DownloadState.Cancelled -> {
                        if (matchesCurrentStory(downloadState.storyId)) {
                            state.update { it.copy(isDownloading = false, downloadProgress = null) }
                        }
                    }
                }
            }.launchIn(scope)
    }

    private suspend fun awaitCrawlAndGetLatestChapters(): List<Chapter> {
        state.update { it.copy(isPreparingDownload = true) }
        try {
            val crawlJob = backgroundCrawlJobProvider()
            if (crawlJob?.isActive == true) {
                val completed =
                    withTimeoutOrNull(15_000L) {
                        crawlJob.join()
                        true
                    }
                if (completed == null) {
                    Timber.tag("StoryDetail").w("Crawl job join timed out after 15s")
                }
            }
            val targetId = effectiveStoryIdProvider()
            val dbChapters =
                if (targetId.isNotBlank()) {
                    runCatching { repository.observeChapters(targetId).firstOrNull().orEmpty() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            return if (dbChapters.size >= state.value.chapters.size && dbChapters.isNotEmpty()) {
                dbChapters
            } else {
                state.value.chapters
            }
        } finally {
            state.update { it.copy(isPreparingDownload = false) }
        }
    }

    /**
     * Khởi chạy DownloadService foreground thay vì download trong viewModelScope.
     * Service chạy với WakeLock → tiếp tục tải khi tắt màn hình hoặc chuyển app.
     * Không xung đột với TtsService (khác notification ID, channel, foregroundServiceType).
     */
    private fun performDownload(chapters: List<Chapter>) {
        val story = state.value.story ?: return
        val chapterNumbers = chapters.map { it.chapterNumber }.toIntArray()

        scope.launch {
            repository.addToLibrary(story.id)
        }

        val started =
            DownloadService.startDownload(
                context = application,
                storyId = story.id,
                storyTitle = story.title,
                chapterNumbers = chapterNumbers,
            )
        if (!started) {
            state.update {
                it.copy(
                    snackbarMessage = "Không thể khởi chạy dịch vụ tải nền. Vui lòng giữ ứng dụng trên màn hình và thử lại.",
                )
            }
        }
    }
}
