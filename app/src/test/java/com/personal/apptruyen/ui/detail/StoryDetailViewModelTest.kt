package com.personal.apptruyen.ui.detail

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import com.personal.apptruyen.data.local.StoryReplacementData
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ReadingProgress
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.repository.DownloadProgress
import com.personal.apptruyen.data.repository.IReadingProgressRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.data.repository.ITextReplacementRepository
import com.personal.apptruyen.download.DownloadService
import com.personal.apptruyen.ui.navigation.Screen
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/**
 * Unit tests for StoryDetailViewModel data classes and state.
 * Full VM integration tests require Android instrumented testing
 * due to Application + Service dependencies.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StoryDetailViewModelTest {

    @Test
    fun `DetailState default has correct values`() {
        val state = StoryDetailViewModel.DetailState()
        assertTrue(state.isLoading)
        assertNull(state.story)
        assertTrue(state.chapters.isEmpty())
        assertTrue(state.displayedChapters.isEmpty())
        assertEquals(0, state.totalChapterCount)
        assertFalse(state.canLoadMoreChapters)
        assertNull(state.readingProgress)
        assertNull(state.error)
        assertFalse(state.isDownloading)
        assertNull(state.downloadProgress)
        assertFalse(state.storyReplacementsEnabled)
        assertTrue(state.storyReplacements.isEmpty())
        assertFalse(state.showStorySettings)
    }

    @Test
    fun `DetailState copy updates correctly`() {
        val story =
            Story(
                id = "test.1",
                slug = "test",
                title = "Test",
                author = "Author",
                totalChapters = 10,
                url = "https://example.com",
                coverImageUrl = "",
            )
        val state =
            StoryDetailViewModel.DetailState(
                story = story,
                isLoading = false,
                totalChapterCount = 50,
            )
        assertEquals("Test", state.story?.title)
        assertFalse(state.isLoading)
        assertEquals(50, state.totalChapterCount)
    }

    @Test
    fun `DownloadProgress data class works`() {
        val progress =
            DownloadProgress(
                current = 5,
                total = 10,
                currentChapterTitle = "Chương 5",
                errors = 1,
            )
        assertEquals(5, progress.current)
        assertEquals(10, progress.total)
        assertEquals("Chương 5", progress.currentChapterTitle)
        assertEquals(1, progress.errors)
    }

    @Test
    fun `lastReadChapter reflects readingProgress even when chapter is not in first page chapters`() {
        val stateWithoutProgress = StoryDetailViewModel.DetailState()
        assertNull(stateWithoutProgress.lastReadChapter)

        val stateWithZero =
            StoryDetailViewModel.DetailState(
                readingProgress = ReadingProgress(storyId = "s1", lastChapterNumber = 0),
            )
        assertNull(stateWithZero.lastReadChapter)

        val stateWithBeyondFirstPage =
            StoryDetailViewModel.DetailState(
                readingProgress = ReadingProgress(storyId = "s1", lastChapterNumber = 150, scrollPosition = 8),
            )
        assertEquals(150, stateWithBeyondFirstPage.lastReadChapter)
    }

    @Test
    fun `resolveChapterUrlForReading returns exact chapter url or constructs fallback url safely`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory =
                    Story(
                        id = "sstruyen_abc",
                        slug = "abc",
                        title = "Truyện Test",
                        url = "https://sstruyen.pics/truyen/abc",
                        totalChapters = 200,
                    )
                val page1Chapters =
                    listOf(
                        Chapter(storyId = "sstruyen_abc", chapterNumber = 1, title = "Chương 1", url = "https://sstruyen.pics/truyen/abc/chuong-1"),
                        Chapter(storyId = "sstruyen_abc", chapterNumber = 2, title = "Chương 2", url = "https://sstruyen.pics/truyen/abc/chuong-2"),
                    )
                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (page1Chapters to 1)
                coEvery { progressRepo.getReadingProgress(any()) } returns ReadingProgress(storyId = "sstruyen_abc", lastChapterNumber = 150)
                coEvery { repo.getChapterCount(any()) } returns 200
                coEvery { repo.getChaptersPaged(any(), any(), any()) } returns page1Chapters
                every { repo.observeChapters(any()) } returns emptyFlow()
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "sstruyen_abc", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                assertEquals("https://sstruyen.pics/truyen/abc/chuong-2", vm.resolveChapterUrlForReading(2))
                assertEquals("https://sstruyen.pics/truyen/abc/chuong-150", vm.resolveChapterUrlForReading(150))
            } finally {
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `downloadRange filters chapters within bounds and ignores empty range when chapters list is empty`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            mockkObject(DownloadService.Companion)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                every { DownloadService.startDownload(any(), any(), any(), any()) } returns true

                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory =
                    Story(
                        id = "s1",
                        slug = "s1",
                        title = "Truyện 1",
                        url = "https://sstruyen.pics/truyen/s1",
                        totalChapters = 3,
                    )
                val chapters =
                    listOf(
                        Chapter(storyId = "s1", chapterNumber = 1, title = "Chương 1", url = "u1", isDownloaded = true),
                        Chapter(storyId = "s1", chapterNumber = 2, title = "Chương 2", url = "u2", isDownloaded = false),
                        Chapter(storyId = "s1", chapterNumber = 3, title = "Chương 3", url = "u3", isDownloaded = false),
                    )
                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (chapters to 1)
                coEvery { repo.getChapterCount(any()) } returns 3
                coEvery { repo.getChaptersPaged(any(), any(), any()) } returns chapters
                every { repo.observeChapters(any()) } returns emptyFlow()
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                // Range 1..1 only has already-downloaded chapter 1 -> should not trigger startDownload
                vm.downloadRange(1, 1)
                verify(exactly = 0) { DownloadService.startDownload(any(), any(), any(), any()) }

                // Range 1..3 should filter out downloaded chapter 1 and start download for [2, 3]
                vm.downloadRange(1, 3)
                advanceUntilIdle()
                coVerify { repo.addToLibrary("s1") }
                verify(exactly = 1) {
                    DownloadService.startDownload(
                        context = app,
                        storyId = "s1",
                        storyTitle = "Truyện 1",
                        chapterNumbers = match { it.contentEquals(intArrayOf(2, 3)) },
                    )
                }
            } finally {
                unmockkObject(DownloadService.Companion)
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `loadMoreChapters appends next paged batch and updates canLoadMoreChapters`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory = Story(id = "s1", slug = "s1", title = "Truyện 1", url = "https://sstruyen.pics/truyen/s1", totalChapters = 150)
                val page1 = (1..100).map { Chapter("s1", it, "Chương $it", "u$it") }
                val page2 = (101..150).map { Chapter("s1", it, "Chương $it", "u$it") }
                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (page1 to 1)
                coEvery { repo.getChapterCount("s1") } returns 150
                coEvery { repo.getChaptersPaged("s1", 100, 0) } returns page1
                coEvery { repo.getChaptersPaged("s1", 100, 100) } returns page2
                every { repo.observeChapters(any()) } returns emptyFlow()
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()
                assertEquals(100, vm.state.value.displayedChapters.size)
                assertTrue(vm.state.value.canLoadMoreChapters)

                vm.loadMoreChapters()
                advanceUntilIdle()
                assertEquals(150, vm.state.value.displayedChapters.size)
                assertFalse(vm.state.value.canLoadMoreChapters)
            } finally {
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `toggleStoryReplacements and addStoryReplacement call repository and update state`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory = Story(id = "s1", slug = "s1", title = "Truyện 1", url = "https://sstruyen.pics/truyen/s1", totalChapters = 10)
                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (emptyList<Chapter>() to 1)
                coEvery { textRepo.getStoryReplacements("s1") } returnsMany
                    listOf(
                        StoryReplacementData(false, "[]"),
                        StoryReplacementData(true, """[{"from":"lão","to":"ông"}]"""),
                    )
                every { repo.observeChapters(any()) } returns emptyFlow()
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                vm.toggleStoryReplacements()
                vm.addStoryReplacement("lão", "ông")
                advanceUntilIdle()

                coVerify { textRepo.setStoryReplacementsEnabled("s1", true) }
                coVerify { textRepo.addStoryReplacement("s1", "lão", "ông") }
                assertTrue(vm.state.value.storyReplacementsEnabled)
                assertEquals(1, vm.state.value.storyReplacements.size)
            } finally {
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `downloadChapters and downloadAll sort undownloaded chapters ascending by chapterNumber`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            mockkObject(DownloadService.Companion)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                every { DownloadService.startDownload(any(), any(), any(), any()) } returns true
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory =
                    Story(
                        id = "story-1",
                        slug = "story-1",
                        title = "Truyện Kiểm Thử",
                        url = "https://sstruyen.pics/truyen/story-1",
                        totalChapters = 5,
                    )
                val unorderedChapters =
                    listOf(
                        Chapter("story-1", 5, "Chương 5", "https://sstruyen.pics/c5", isDownloaded = false),
                        Chapter("story-1", 1, "Chương 1", "https://sstruyen.pics/c1", isDownloaded = true),
                        Chapter("story-1", 2, "Chương 2", "https://sstruyen.pics/c2", isDownloaded = false),
                        Chapter("story-1", 3, "Chương 3", "https://sstruyen.pics/c3", isDownloaded = true),
                    )
                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (unorderedChapters to 1)
                coEvery { textRepo.getStoryReplacements("story-1") } returns StoryReplacementData(false, "[]")
                every { repo.observeChapters("story-1") } returns kotlinx.coroutines.flow.flowOf(unorderedChapters)
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "story-1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                vm.downloadChapters(1)
                advanceUntilIdle()

                verify(exactly = 1) {
                    DownloadService.startDownload(
                        any(),
                        eq("story-1"),
                        any(),
                        match { it.contentEquals(intArrayOf(2)) },
                    )
                }

                vm.downloadAll()
                advanceUntilIdle()

                verify(exactly = 1) {
                    DownloadService.startDownload(
                        any(),
                        eq("story-1"),
                        any(),
                        match { it.contentEquals(intArrayOf(2, 5)) },
                    )
                }
            } finally {
                unmockkObject(DownloadService.Companion)
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `loadStoryDetail catches exception thrown inside async getFirstPageChapterList without crashing parent coroutine`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory =
                    Story(
                        id = "wikidich_test",
                        slug = "test",
                        title = "Truyện Wikidich",
                        url = "https://wikicv.org/truyen/test",
                        totalChapters = 100,
                    )
                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } throws Exception("Không có kết nối mạng và chưa có dữ liệu cache")
                every { repo.observeChapters(any()) } returns emptyFlow()
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "wikidich_test", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                assertFalse(vm.state.value.isLoading)
                assertEquals(
                    "Không thể tải thông tin truyện. Vui lòng kiểm tra mạng và thử lại.",
                    vm.state.value.error,
                )
            } finally {
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `DetailState downloadedSummaryText formats correctly for zero, known total and unknown total`() {
        val zeroState =
            StoryDetailViewModel.DetailState(
                downloadedChapterCount = 0,
                totalChapterCount = 100,
            )
        assertEquals(0, zeroState.downloadedChapterCount)
        assertNull(zeroState.downloadedSummaryText)

        val knownTotalState =
            StoryDetailViewModel.DetailState(
                story = Story(id = "s1", slug = "s1", title = "Truyện 1", url = "https://example.com", totalChapters = 200),
                totalChapterCount = 100,
                downloadedChapterCount = 45,
            )
        assertEquals(200, knownTotalState.effectiveTotalChapters)
        assertEquals("Đã tải 45 / 200 chương", knownTotalState.downloadedSummaryText)

        val unknownTotalState =
            StoryDetailViewModel.DetailState(
                story = Story(id = "s1", slug = "s1", title = "Truyện 1", url = "https://example.com", totalChapters = 0),
                totalChapterCount = 0,
                downloadedChapterCount = 12,
            )
        assertEquals(0, unknownTotalState.effectiveTotalChapters)
        assertEquals("12 chương đã tải", unknownTotalState.downloadedSummaryText)
    }

    @Test
    fun `loadStoryDetail sets initial downloadedChapterCount in Phase 1 and updates reactively via observeChapters`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory =
                    Story(
                        id = "s1",
                        slug = "s1",
                        title = "Truyện 1",
                        url = "https://sstruyen.pics/truyen/s1",
                        totalChapters = 3,
                    )
                val initialChapters =
                    listOf(
                        Chapter(storyId = "s1", chapterNumber = 1, title = "Chương 1", url = "u1", isDownloaded = true),
                        Chapter(storyId = "s1", chapterNumber = 2, title = "Chương 2", url = "u2", isDownloaded = false),
                        Chapter(storyId = "s1", chapterNumber = 3, title = "Chương 3", url = "u3", isDownloaded = false),
                    )
                val chaptersFlow = MutableSharedFlow<List<Chapter>>()

                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (initialChapters to 1)
                coEvery { repo.getChapterCount("s1") } returns 3
                coEvery { repo.getChaptersPaged("s1", any(), any()) } returns initialChapters
                every { repo.observeChapters("s1") } returns chaptersFlow
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                // Phase 1 state before observeChapters emits
                assertEquals(1, vm.state.value.downloadedChapterCount)
                assertEquals("Đã tải 1 / 3 chương", vm.state.value.downloadedSummaryText)

                // Reactive update when Room DB emits all 3 chapters downloaded
                val allDownloaded = initialChapters.map { it.copy(isDownloaded = true) }
                chaptersFlow.emit(allDownloaded)
                advanceUntilIdle()

                assertEquals(3, vm.state.value.downloadedChapterCount)
                assertEquals("Đã tải 3 / 3 chương", vm.state.value.downloadedSummaryText)
                val displayed = vm.state.value.displayedChapters
                assertTrue(displayed.all { it.isDownloaded })
            } finally {
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `observeDownloadService updates isDownloading and does not override Room downloadedChapterCount`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            mockkObject(DownloadService.Companion)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val fakeDownloadState =
                    MutableStateFlow<DownloadService.DownloadState>(DownloadService.DownloadState.Idle)
                every { DownloadService.downloadState } returns fakeDownloadState

                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val notifHelper = mockk<DownloadNotificationHelper>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory =
                    Story(
                        id = "s1",
                        slug = "s1",
                        title = "Truyện 1",
                        url = "https://sstruyen.pics/truyen/s1",
                        totalChapters = 5,
                    )
                val undownloadedChapters =
                    (1..5).map {
                        Chapter(storyId = "s1", chapterNumber = it, title = "Chương $it", url = "u$it", isDownloaded = false)
                    }
                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (undownloadedChapters to 1)
                coEvery { repo.getChapterCount("s1") } returns 5
                coEvery { repo.getChaptersPaged("s1", any(), any()) } returns undownloadedChapters
                every { repo.observeChapters("s1") } returns flowOf(undownloadedChapters)
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                fakeDownloadState.value =
                    DownloadService.DownloadState.Downloading(
                        storyId = "s1",
                        storyTitle = "Truyện 1",
                        progress = DownloadProgress(current = 2, total = 5, currentChapterTitle = "Chương 2", errors = 0),
                    )
                advanceUntilIdle()
                assertTrue(vm.state.value.isDownloading)
                val currentProgress = vm.state.value.downloadProgress
                assertEquals(2, currentProgress?.current)

                fakeDownloadState.value =
                    DownloadService.DownloadState.Completed(
                        storyId = "s1",
                        storyTitle = "Truyện 1",
                        downloaded = 5,
                        errors = 0,
                    )
                advanceUntilIdle()
                assertFalse(vm.state.value.isDownloading)
                assertNull(vm.state.value.downloadProgress)
                assertEquals(0, vm.state.value.downloadedChapterCount)

                fakeDownloadState.value =
                    DownloadService.DownloadState.Cancelled(
                        storyId = "s1",
                        storyTitle = "Truyện 1",
                        downloaded = 5,
                    )
                advanceUntilIdle()
                assertFalse(vm.state.value.isDownloading)
                assertNull(vm.state.value.downloadProgress)
                assertEquals(0, vm.state.value.downloadedChapterCount)
            } finally {
                unmockkObject(DownloadService.Companion)
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `filterAndSortChapters filters by query sorts descending and computes canLoadMoreChapters accurately`() {
        val chapters =
            (1..75).map { num ->
                Chapter(
                    storyId = "s1",
                    chapterNumber = num,
                    title = "Chương $num: Đại chiến",
                    url = "https://example.com/c$num",
                )
            }

        // L3: 75 chapters with limit 100 -> canLoadMoreChapters must be false
        val (page75, canLoadMore75) =
            StoryDetailViewModel.filterAndSortChapters(
                allChapters = chapters,
                query = "",
                isDescending = false,
                limit = 100,
            )
        assertEquals(75, page75.size)
        assertFalse(canLoadMore75)
        assertEquals(1, page75.first().chapterNumber)

        // UX-5: descending sort
        val (descPage, descCanLoadMore) =
            StoryDetailViewModel.filterAndSortChapters(
                allChapters = chapters,
                query = "",
                isDescending = true,
                limit = 50,
            )
        assertEquals(50, descPage.size)
        assertTrue(descCanLoadMore)
        assertEquals(75, descPage.first().chapterNumber)
        assertEquals(26, descPage.last().chapterNumber)

        // UX-5: search by chapter number
        val (filtered, filteredCanLoadMore) =
            StoryDetailViewModel.filterAndSortChapters(
                allChapters = chapters,
                query = "75",
                isDescending = false,
                limit = 100,
            )
        assertEquals(1, filtered.size)
        assertEquals(75, filtered.first().chapterNumber)
        assertFalse(filteredCanLoadMore)
    }

    @Test
    fun `toggleChapterSort and onChapterSearchQueryChange are preserved when observeChapters emits new background crawl batch`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val app = mockk<Application>(relaxed = true)

                val sampleStory =
                    Story(
                        id = "s1",
                        slug = "s1",
                        title = "Truyện 1",
                        url = "https://sstruyen.pics/truyen/s1",
                        totalChapters = 5,
                    )
                val batch1 = (1..3).map { Chapter("s1", it, "Chương $it", "u$it") }
                val batch2 = (1..5).map { Chapter("s1", it, "Chương $it", "u$it") }
                val chaptersFlow = MutableStateFlow(batch1)

                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns (batch1 to 1)
                coEvery { repo.getChapterCount("s1") } returns 3
                coEvery { repo.getChaptersPaged("s1", any(), any()) } returns batch1
                every { repo.observeChapters("s1") } returns chaptersFlow
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()
                every { repo.observeStory(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                vm.toggleChapterSort()
                assertTrue(vm.state.value.isChapterSortDescending)
                assertEquals(
                    listOf(3, 2, 1),
                    vm.state.value.displayedChapters
                        .map { it.chapterNumber },
                )

                // Background crawl emits chapters 1..5 -> descending order must be preserved!
                chaptersFlow.value = batch2
                advanceUntilIdle()

                assertEquals(
                    listOf(5, 4, 3, 2, 1),
                    vm.state.value.displayedChapters
                        .map { it.chapterNumber },
                )

                vm.onChapterSearchQueryChange("Chương 4")
                assertEquals(
                    listOf(4),
                    vm.state.value.displayedChapters
                        .map { it.chapterNumber },
                )
            } finally {
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `downloadAll emits snackbar when already downloaded and when DownloadService start fails`() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(testDispatcher)
            mockkObject(Screen.StoryDetail)
            mockkObject(DownloadService)
            try {
                every { Screen.StoryDetail.decodeUrl(any()) } answers { firstArg() }
                val repo = mockk<IStoryRepository>(relaxed = true)
                val textRepo = mockk<ITextReplacementRepository>(relaxed = true)
                val progressRepo = mockk<IReadingProgressRepository>(relaxed = true)
                val app = mockk<Application>(relaxed = true)
                val sampleStory = Story(id = "s1", slug = "s1", title = "Truyện 1", url = "https://sstruyen.pics/truyen/s1", totalChapters = 1)
                val downloadedOnly = listOf(Chapter("s1", 1, "Chương 1", "https://sstruyen.pics/c1", isDownloaded = true))
                val chaptersFlow = MutableStateFlow(downloadedOnly)

                coEvery { repo.getStoryDetail(any()) } returns sampleStory
                coEvery { repo.getFirstPageChapterList(any(), any()) } returns Pair(downloadedOnly, 1)
                every { repo.observeChapters("s1") } returns chaptersFlow
                every { repo.observeStory(any()) } returns emptyFlow()
                coEvery { progressRepo.getReadingProgress(any()) } returns null
                every { progressRepo.observeReadingProgress(any()) } returns emptyFlow()

                val vm =
                    StoryDetailViewModel(
                        savedStateHandle = SavedStateHandle(mapOf("storyId" to "s1", "storyUrl" to sampleStory.url)),
                        repository = repo,
                        textReplacementRepository = textRepo,
                        readingProgressRepository = progressRepo,
                        application = app,
                    )
                advanceUntilIdle()

                // All chapters downloaded -> snackbar message (no error wipe)
                vm.downloadAll()
                advanceUntilIdle()
                assertEquals("Các chương này đã được tải đầy đủ", vm.state.value.snackbarMessage)
                assertNull(vm.state.value.error)
                vm.clearSnackbarMessage()
                assertNull(vm.state.value.snackbarMessage)

                // Start fails -> snackbar message instead of full-screen error
                chaptersFlow.value = listOf(Chapter("s1", 1, "Chương 1", "https://sstruyen.pics/c1", isDownloaded = false))
                every { DownloadService.startDownload(any(), any(), any(), any()) } returns false
                vm.downloadAll()
                advanceUntilIdle()
                assertNotNull(vm.state.value.snackbarMessage)
                assertNull(vm.state.value.error)
            } finally {
                unmockkObject(DownloadService)
                unmockkObject(Screen.StoryDetail)
                Dispatchers.resetMain()
            }
        }
}
