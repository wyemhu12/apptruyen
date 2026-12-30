package com.personal.apptruyen.ui.downloads

import com.personal.apptruyen.data.local.entity.DownloadStats
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.repository.IDownloadRepository
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {

    private lateinit var downloadRepository: IDownloadRepository
    private lateinit var viewModel: DownloadsViewModel
    private val dispatcher = UnconfinedTestDispatcher()

    private val sampleStory =
        Story(
            id = "test.1",
            slug = "test",
            title = "Truyen Da Tai",
            author = "Author",
            totalChapters = 30,
            url = "https://example.com/test.1/",
            coverImageUrl = "https://example.com/cover.jpg",
        )

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(dispatcher)
        downloadRepository = mockk(relaxed = true)

        every { downloadRepository.getDownloadedStories() } returns flowOf(listOf(sampleStory))
        every { downloadRepository.getDownloadStats() } returns
            flowOf(
                listOf(DownloadStats(storyId = "test.1", downloadedCount = 10, totalSize = 50000L)),
            )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `displays downloaded stories with counts and sizes`() =
        runTest {
            viewModel = DownloadsViewModel(downloadRepository)
            advanceUntilIdle()

            val stories = viewModel.stories.value
            assertEquals(1, stories.size)
            assertEquals("Truyen Da Tai", stories[0].story.title)
            assertEquals(10, stories[0].downloadedCount)
            assertEquals(50000L, stories[0].estimatedSizeBytes)
        }

    @Test
    fun `search query filters stories`() =
        runTest {
            viewModel = DownloadsViewModel(downloadRepository)
            advanceUntilIdle()

            viewModel.updateSearchQuery("xyz")
            advanceUntilIdle()

            val filtered = viewModel.filteredStories.first()
            assertTrue(filtered.isEmpty())
        }

    @Test
    fun `deleteDownloads calls repository deleteAllDownloads`() =
        runTest {
            coEvery { downloadRepository.deleteAllDownloads(any()) } just Runs

            viewModel = DownloadsViewModel(downloadRepository)
            advanceUntilIdle()

            viewModel.deleteDownloads("test.1")
            advanceUntilIdle()

            coVerify { downloadRepository.deleteAllDownloads("test.1") }
        }

    @Test
    fun `updateSearchQuery updates searchQuery state`() =
        runTest {
            viewModel = DownloadsViewModel(downloadRepository)
            advanceUntilIdle()

            viewModel.updateSearchQuery("test query")
            assertEquals("test query", viewModel.searchQuery.value)

            viewModel.updateSearchQuery("")
            assertEquals("", viewModel.searchQuery.value)
        }

    @Test
    fun `deleteDownloads and deleteEntireStory catch exceptions and emit Vietnamese errorMessage`() =
        runTest {
            coEvery { downloadRepository.deleteAllDownloads("test.1") } throws RuntimeException("SQLite disk I/O error")
            coEvery { downloadRepository.deleteStory("test.1") } throws RuntimeException("SQLite disk I/O error")

            viewModel = DownloadsViewModel(downloadRepository)
            advanceUntilIdle()
            assertNull(viewModel.errorMessage.value)

            viewModel.deleteDownloads("test.1")
            advanceUntilIdle()
            assertEquals("Không xóa được các chương đã tải. Vui lòng thử lại.", viewModel.errorMessage.value)

            viewModel.clearError()
            assertNull(viewModel.errorMessage.value)

            viewModel.deleteEntireStory("test.1")
            advanceUntilIdle()
            assertEquals("Không xóa được truyện. Vui lòng thử lại.", viewModel.errorMessage.value)
        }

    @Test
    fun `isLoading flips false on emission, sortOption reorders downloads, and delete emits snackbar`() =
        runTest {
            val s1 = sampleStory.copy(id = "s1", title = "Zeta", url = "https://sstruyen.pics/s1")
            val s2 = sampleStory.copy(id = "s2", title = "Alpha", url = "https://sstruyen.pics/s2")
            val stats =
                listOf(
                    com.personal.apptruyen.data.local.entity
                        .DownloadStats("s1", 10, 50_000L),
                    com.personal.apptruyen.data.local.entity
                        .DownloadStats("s2", 30, 20_000L),
                )
            every { downloadRepository.getDownloadedStories() } returns flowOf(listOf(s1, s2))
            every { downloadRepository.getDownloadStats() } returns flowOf(stats)
            coEvery { downloadRepository.deleteAllDownloads("s1") } just Runs

            viewModel = DownloadsViewModel(downloadRepository)
            advanceUntilIdle()

            assertFalse(viewModel.isLoading.value)
            assertEquals(listOf("s1", "s2"), viewModel.filteredStories.first().map { it.story.id })

            viewModel.setSortOption(DownloadSortOption.ALPHA_ASC)
            assertEquals(listOf("s2", "s1"), viewModel.filteredStories.first().map { it.story.id })

            viewModel.setSortOption(DownloadSortOption.SIZE_DESC)
            assertEquals(listOf("s1", "s2"), viewModel.filteredStories.first().map { it.story.id })

            viewModel.setSortOption(DownloadSortOption.CHAPTERS_DESC)
            assertEquals(listOf("s2", "s1"), viewModel.filteredStories.first().map { it.story.id })

            viewModel.deleteDownloads("s1")
            advanceUntilIdle()
            assertEquals("Đã xóa các chương đã tải", viewModel.snackbarMessage.value)
            viewModel.clearSnackbarMessage()
            assertNull(viewModel.snackbarMessage.value)
        }
}
