package com.personal.apptruyen.ui.reader

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.lifecycle.SavedStateHandle
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ChapterContentResult
import com.personal.apptruyen.data.model.PokemonEntry
import com.personal.apptruyen.data.model.PokemonForm
import com.personal.apptruyen.data.model.PokemonMatchRange
import com.personal.apptruyen.data.model.PokemonSelection
import com.personal.apptruyen.data.model.ReadingProgress
import com.personal.apptruyen.data.remote.ScraperException
import com.personal.apptruyen.data.repository.IPokemonRepository
import com.personal.apptruyen.data.repository.IReadingProgressRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.data.repository.ITextReplacementRepository
import com.personal.apptruyen.data.repository.ReadingStatsRepository
import com.personal.apptruyen.tts.ISystemTtsInspector
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.tts.TtsVoiceOption
import com.personal.apptruyen.tts.vieneu.IVieNeuModelManager
import com.personal.apptruyen.ui.navigation.NavigationUtils
import io.mockk.*
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {

    private lateinit var repository: IStoryRepository
    private lateinit var textReplacementRepository: ITextReplacementRepository
    private lateinit var readingProgressRepository: IReadingProgressRepository
    private lateinit var readingStatsRepository: ReadingStatsRepository
    private lateinit var pokemonRepository: IPokemonRepository
    private lateinit var ttsManager: TtsManager
    private lateinit var systemTtsInspector: ISystemTtsInspector
    private lateinit var vieNeuModelManager: IVieNeuModelManager
    private lateinit var dataStore: DataStore<Preferences>
    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val samplePikachuEntry =
        PokemonEntry(
            id = 25,
            nameCn = "皮卡丘",
            nameVn = "Pikachu",
            nameHv = "Bì Khả Khâu",
            nameEn = "Pikachu",
            nameJp = "ピカチュウ",
            aliases = listOf("Tỷ Ca Khâu"),
            forms =
                listOf(
                    PokemonForm(
                        formCn = "皮卡丘",
                        formVn = "Pikachu",
                        formHv = "Bì Khả Khâu",
                        imageUrl = "https://vn.portal-pokemon.com/play/resources/pokedex/img/pm/2b3f6ff00db7a1efae21d85cfb8995eaff2da8d8.png",
                        types = listOf("Điện"),
                    ),
                ),
        )

    private val savedStateHandle =
        SavedStateHandle(
            mapOf(
                "storyId" to "test-story",
                "chapterNumber" to 1,
                "chapterUrl" to "https://example.com/chap-1",
            ),
        )

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        ReaderViewModel.defaultWorkDispatcher = testDispatcher
        mockkObject(NavigationUtils)
        every { NavigationUtils.decodeUrl(any()) } answers { firstArg() }

        repository = mockk(relaxed = true)
        textReplacementRepository = mockk(relaxed = true)
        readingProgressRepository = mockk(relaxed = true)
        readingStatsRepository = mockk(relaxed = true)
        pokemonRepository = mockk(relaxed = true)
        ttsManager = mockk(relaxed = true)
        systemTtsInspector = mockk(relaxed = true)
        vieNeuModelManager = mockk(relaxed = true)
        dataStore = mockk(relaxed = true)

        every { dataStore.data } returns flowOf(emptyPreferences())
        every { repository.observeChapters(any()) } returns flowOf(emptyList())
        coEvery { textReplacementRepository.getStoryReplacements(any()) } returns null
        coEvery { readingProgressRepository.getReadingProgress(any()) } returns null
        coEvery { pokemonRepository.findMatchesInParagraphs(any()) } returns persistentMapOf()
        every { ttsManager.state } returns MutableStateFlow(TtsService.TtsState())
        every { ttsManager.skipEvent } returns MutableStateFlow(TtsService.ChapterSkipEvent.NONE)
        coEvery { systemTtsInspector.getOfflineVietnameseVoices(any()) } returns emptyList()
        every { vieNeuModelManager.availableVoices } returns MutableStateFlow(emptyList())
        every { vieNeuModelManager.isModelReady() } returns false
        every { vieNeuModelManager.isNativeG2pAvailable() } returns false
    }

    @AfterEach
    fun tearDown() {
        ReaderViewModel.defaultWorkDispatcher = Dispatchers.Default
        unmockkObject(NavigationUtils)
        Dispatchers.resetMain()
    }

    private fun createViewModel(): ReaderViewModel =
        ReaderViewModel(
            savedStateHandle = savedStateHandle,
            repository = repository,
            textReplacementRepository = textReplacementRepository,
            readingProgressRepository = readingProgressRepository,
            readingStatsRepository = readingStatsRepository,
            pokemonRepository = pokemonRepository,
            ttsManager = ttsManager,
            dataStore = dataStore,
            appScope = testScope,
            systemTtsInspector = systemTtsInspector,
            vieNeuModelManager = vieNeuModelManager,
        )

    @Test
    fun `loadChapter displays error when repository throws exception for unsupported source`() =
        runTest {
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } throws ScraperException.ParseException("Nguồn truyện này không còn hoạt động hoặc không được hỗ trợ", "https://example.com/chap-1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            val state = viewModel.state.value
            assertFalse(state.isLoading)
            assertNotNull(state.error)
            assertTrue(state.error?.contains("không còn hoạt động") == true)
        }

    @Test
    fun `loadChapter loads content successfully`() =
        runTest {
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = "Nội dung chương 1.", title = "Chương 1: Mở Đầu")

            val viewModel = createViewModel()
            advanceUntilIdle()

            val state = viewModel.state.value
            assertFalse(state.isLoading)
            assertNull(state.error)
            assertEquals("Chương 1: Mở Đầu", state.chapterTitle)
            assertTrue(state.content.contains("Nội dung chương 1."))
        }

    @Test
    fun `onIntent RetryLoad re-attempts loading chapter`() =
        runTest {
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } throws RuntimeException("Network fail") andThen
                ChapterContentResult(content = "Nội dung thử lại thành công.", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertTrue(viewModel.state.value.error != null)

            viewModel.onIntent(ReaderIntent.RetryLoad)
            advanceUntilIdle()

            val state = viewModel.state.value
            assertFalse(state.isLoading)
            assertNull(state.error)
            assertTrue(state.content.contains("thành công"))
        }

    @Test
    fun `TC-07 pokemonLookupEnabled defaults to true and loadChapter populates matches without altering TTS content`() =
        runTest {
            val rawParagraph = "Tiểu Trí gọi Bì Khả Khâu sử dụng Thập Vạn Phục Đặc."
            val expectedMatch =
                PokemonMatchRange(
                    start = 13,
                    end = 24,
                    matchedText = "Bì Khả Khâu",
                    entry = samplePikachuEntry,
                )
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = rawParagraph, title = "Chương 1")
            coEvery {
                pokemonRepository.findMatchesInParagraphs(any())
            } returns persistentMapOf(0 to persistentListOf(expectedMatch))

            val viewModel = createViewModel()
            advanceUntilIdle()

            val state = viewModel.state.value
            assertTrue(state.pokemonLookupEnabled)
            assertEquals(1, state.paragraphPokemonMatches.size)
            assertEquals("Bì Khả Khâu", state.paragraphPokemonMatches[0]?.first()?.matchedText)
            assertTrue(state.content.contains("Bì Khả Khâu"))
            verify {
                ttsManager.setContent(state.content, "Chương 1")
            }
        }

    @Test
    fun `TC-08 TogglePokemonLookup updates state and clears or recomputes matches`() =
        runTest {
            val rawParagraph = "Bì Khả Khâu xuất chiến."
            val expectedMatch =
                PokemonMatchRange(
                    start = 0,
                    end = 11,
                    matchedText = "Bì Khả Khâu",
                    entry = samplePikachuEntry,
                )
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = rawParagraph, title = "Chương 1")
            coEvery {
                pokemonRepository.findMatchesInParagraphs(any())
            } returns persistentMapOf(0 to persistentListOf(expectedMatch))

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onIntent(ReaderIntent.SelectPokemon(expectedMatch))
            assertNotNull(viewModel.state.value.selectedPokemon)

            viewModel.onIntent(ReaderIntent.TogglePokemonLookup)
            advanceUntilIdle()

            assertFalse(viewModel.state.value.pokemonLookupEnabled)
            assertTrue(
                viewModel.state.value.paragraphPokemonMatches
                    .isEmpty(),
            )
            assertNull(viewModel.state.value.selectedPokemon)

            viewModel.onIntent(ReaderIntent.TogglePokemonLookup)
            advanceUntilIdle()

            assertTrue(viewModel.state.value.pokemonLookupEnabled)
            assertEquals(1, viewModel.state.value.paragraphPokemonMatches.size)
        }

    @Test
    fun `TC-09 SelectPokemon and DismissPokemonDialog update selectedPokemon state`() =
        runTest {
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = "Nội dung chương 1.", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            val match =
                PokemonMatchRange(
                    start = 0,
                    end = 11,
                    matchedText = "Bì Khả Khâu",
                    entry = samplePikachuEntry,
                    initialFormIndex = 0,
                )
            viewModel.onIntent(ReaderIntent.SelectPokemon(match))
            assertEquals(
                PokemonSelection(
                    entry = samplePikachuEntry,
                    matchedText = "Bì Khả Khâu",
                    initialFormIndex = 0,
                ),
                viewModel.state.value.selectedPokemon,
            )

            viewModel.onIntent(ReaderIntent.DismissPokemonDialog)
            assertNull(viewModel.state.value.selectedPokemon)
        }

    @Test
    fun `loadChapter restores initialScrollIndex when savedProgress matches current chapter and resets when chapter differs`() =
        runTest {
            val ch1 = Chapter(storyId = "test-story", chapterNumber = 1, title = "Chương 1", url = "https://example.com/chap-1")
            val ch2 = Chapter(storyId = "test-story", chapterNumber = 2, title = "Chương 2", url = "https://example.com/chap-2")
            every { repository.observeChapters("test-story") } returns flowOf(listOf(ch1, ch2))
            coEvery {
                readingProgressRepository.getReadingProgress("test-story")
            } returns ReadingProgress(storyId = "test-story", lastChapterNumber = 1, scrollPosition = 14)
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")
            coEvery {
                repository.getChapterContent("test-story", 2, any())
            } returns ChapterContentResult(content = "Chương 2 đoạn 1\n\nChương 2 đoạn 2", title = "Chương 2")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(14, viewModel.state.value.initialScrollIndex)
            coVerify {
                readingProgressRepository.saveReadingProgress(
                    match { it.storyId == "test-story" && it.lastChapterNumber == 1 && it.scrollPosition == 14 },
                )
            }

            // Navigate to chapter 2 -> scrollPosition should reset to 0
            viewModel.onIntent(ReaderIntent.NextChapter)
            advanceUntilIdle()

            assertEquals(2, viewModel.state.value.currentChapterNumber)
            assertEquals(0, viewModel.state.value.initialScrollIndex)
            coVerify {
                readingProgressRepository.saveReadingProgress(
                    match { it.storyId == "test-story" && it.lastChapterNumber == 2 && it.scrollPosition == 0 },
                )
            }
        }

    @Test
    fun `SaveScrollPosition updates currentScrollPosition and onCleared preserves it`() =
        runTest {
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onIntent(ReaderIntent.SaveScrollPosition(22))
            assertEquals(22, viewModel.state.value.initialScrollIndex)

            val onClearedMethod = ReaderViewModel::class.java.getDeclaredMethod("onCleared")
            onClearedMethod.isAccessible = true
            onClearedMethod.invoke(viewModel)

            coVerify(atLeast = 2) {
                readingProgressRepository.saveReadingProgress(
                    match { it.storyId == "test-story" && it.lastChapterNumber == 1 && it.scrollPosition == 22 },
                )
            }
        }

    @Test
    fun `init awaits loadDefaultSettings before processing first chapter content`() =
        runTest {
            val prefsGate = CompletableDeferred<Preferences>()
            every { dataStore.data } returns flow { emit(prefsGate.await()) }
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = "Bì Khả Khâu phóng điện.", title = "Chương 1")

            val viewModel = createViewModel()
            // Before settings finish loading, chapter processing should wait at settingsLoadedDeferred
            assertTrue(viewModel.state.value.isLoading)

            prefsGate.complete(
                preferencesOf(
                    SettingsKeys.TEXT_REPLACEMENT_ENABLED to true,
                    SettingsKeys.CUSTOM_REPLACEMENTS to "[{\"from\":\"Bì Khả Khâu\",\"to\":\"Pikachu\"}]",
                ),
            )
            advanceUntilIdle()

            assertFalse(viewModel.state.value.isLoading)
            assertTrue(
                viewModel.state.value.content
                    .contains("Pikachu"),
            )
        }

    @Test
    fun `rapid chapter navigation cancels previous loadChapterJob and settles on latest chapter`() =
        runTest {
            val ch1 = Chapter(storyId = "test-story", chapterNumber = 1, title = "Chương 1", url = "https://example.com/chuong-1")
            val ch2 = Chapter(storyId = "test-story", chapterNumber = 2, title = "Chương 2", url = "https://example.com/chuong-2")
            val ch3 = Chapter(storyId = "test-story", chapterNumber = 3, title = "Chương 3", url = "https://example.com/chuong-3")
            every { repository.observeChapters("test-story") } returns flowOf(listOf(ch1, ch2, ch3))

            val ch2Gate = CompletableDeferred<ChapterContentResult>()
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Nội dung 1", title = "Chương 1")
            coEvery {
                repository.getChapterContent("test-story", 2, any())
            } coAnswers { ch2Gate.await() }
            coEvery {
                repository.getChapterContent("test-story", 3, any())
            } returns ChapterContentResult(content = "Nội dung 3", title = "Chương 3")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // First NextChapter starts loading chapter 2 (which suspends on ch2Gate)
            viewModel.onIntent(ReaderIntent.NextChapter)
            assertEquals(2, viewModel.state.value.currentChapterNumber)
            assertTrue(viewModel.state.value.isLoading)

            // Immediately press NextChapter again -> moves to chapter 3 and cancels chapter 2 job
            viewModel.onIntent(ReaderIntent.NextChapter)
            advanceUntilIdle()

            assertEquals(3, viewModel.state.value.currentChapterNumber)
            assertFalse(viewModel.state.value.isLoading)
            assertEquals("Chương 3", viewModel.state.value.chapterTitle)
            assertTrue(
                viewModel.state.value.content
                    .contains("Nội dung 3"),
            )
        }

    @Test
    fun `ToggleAutoFormat and ToggleTextReplacement reprocess from raw cache without refetching network`() =
        runTest {
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Câu 1.Câu 2 của Bổn tọa.", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.getChapterContent("test-story", 1, any()) }

            viewModel.onIntent(ReaderIntent.ToggleAutoFormat)
            advanceUntilIdle()
            viewModel.onIntent(ReaderIntent.ToggleTextReplacement)
            advanceUntilIdle()

            // Still only 1 network/repo call because reprocessCurrentChapter uses raw contentCache
            coVerify(exactly = 1) { repository.getChapterContent("test-story", 1, any()) }
            assertFalse(viewModel.state.value.autoFormatEnabled)
            assertFalse(viewModel.state.value.textReplacementEnabled)
        }

    @Test
    fun `OnReaderPaused flushes reading session and excludes background duration before OnReaderResumed`() =
        runTest {
            var fakeNow = 1_000_000L
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = "Nội dung chương 1.", title = "Chương 1")

            val viewModel = createViewModel()
            viewModel.timeProvider = { fakeNow }
            // Reset session start with fakeNow via Pause -> Resume
            viewModel.onIntent(ReaderIntent.OnReaderPaused)
            viewModel.onIntent(ReaderIntent.OnReaderResumed)

            // Read for 10 seconds -> Pause
            fakeNow += 10_000L
            viewModel.onIntent(ReaderIntent.OnReaderPaused)

            // App stays in background for 1 hour -> Resume -> Read 6 seconds -> Pause
            fakeNow += 3_600_000L
            viewModel.onIntent(ReaderIntent.OnReaderResumed)
            fakeNow += 6_000L
            viewModel.onIntent(ReaderIntent.OnReaderPaused)

            coVerify(exactly = 1) { readingStatsRepository.recordReadingSession(10_000L, "test-story") }
            coVerify(exactly = 1) { readingStatsRepository.recordReadingSession(6_000L, "test-story") }
        }

    @Test
    fun `recordChapterRead is called across NextChapter LoadNextOnScroll NavigateToChapter and TTS autoNextChapter`() =
        runTest {
            val ttsStateFlow = MutableStateFlow(TtsService.TtsState())
            every { ttsManager.state } returns ttsStateFlow
            val chapters =
                (1..5).map { num ->
                    Chapter(storyId = "test-story", chapterNumber = num, title = "Chương $num", url = "https://example.com/chuong-$num")
                }
            every { repository.observeChapters("test-story") } returns flowOf(chapters)
            coEvery {
                repository.getChapterContent(any(), any(), any())
            } returns ChapterContentResult(content = "Nội dung", title = "Chương")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // 1. NextChapter (1 -> 2)
            viewModel.onIntent(ReaderIntent.NextChapter)
            advanceUntilIdle()

            // 2. LoadNextOnScroll (2 -> 3)
            viewModel.onIntent(ReaderIntent.LoadNextOnScroll)
            advanceUntilIdle()

            // 3. NavigateToChapter (3 -> 4)
            viewModel.onIntent(ReaderIntent.NavigateToChapter(chapters[3]))
            advanceUntilIdle()

            // Navigating to the SAME chapter (4 -> 4) should NOT increment recordChapterRead
            viewModel.onIntent(ReaderIntent.NavigateToChapter(chapters[3]))
            advanceUntilIdle()

            // 4. TTS autoNextChapter (4 -> 5): playing at last paragraph -> stopped
            ttsStateFlow.value =
                TtsService.TtsState(
                    isPlaying = true,
                    isPaused = false,
                    currentParagraph = 2,
                    totalParagraphs = 3,
                )
            ttsStateFlow.value =
                TtsService.TtsState(
                    isPlaying = false,
                    isPaused = false,
                    currentParagraph = 2,
                    totalParagraphs = 3,
                )
            advanceUntilIdle()

            coVerify(exactly = 4) { readingStatsRepository.recordChapterRead() }
        }

    @Test
    fun `SendReplacementToGlobal updates in-memory replacements reprocesses chapter and emits Vietnamese snackbarMessage`() =
        runTest {
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Hắn nhìn nàn mỉm cười.", title = "Chương 1")
            coEvery { textReplacementRepository.sendReplacementToGlobal("nàn", "nàng") } returnsMany listOf(true, false)

            val viewModel = createViewModel()
            advanceUntilIdle()

            // First time: added = true
            viewModel.onIntent(ReaderIntent.SendReplacementToGlobal("nàn", "nàng"))
            advanceUntilIdle()

            assertEquals(
                "Đã thêm \"nàn\" → \"nàng\" vào cài đặt thay chữ chung",
                viewModel.state.value.snackbarMessage,
            )
            assertTrue(
                viewModel.state.value.content
                    .contains("Hắn nhìn nàng mỉm cười."),
            )

            // Second time: added = false (already exists)
            viewModel.onIntent(ReaderIntent.SendReplacementToGlobal("nàn", "nàng"))
            advanceUntilIdle()

            assertEquals(
                "Từ \"nàn\" → \"nàng\" đã tồn tại trong cài đặt chung",
                viewModel.state.value.snackbarMessage,
            )

            viewModel.onIntent(ReaderIntent.ClearSnackbar)
            assertNull(viewModel.state.value.snackbarMessage)
        }

    @Test
    fun `loadNextChapterOnScroll resets initialScrollIndex to zero lowers isLoadingNextChapter and allows consecutive swipe`() =
        runTest {
            val ch1 = Chapter(storyId = "test-story", chapterNumber = 1, title = "Chương 1", url = "https://example.com/chuong-1")
            val ch2 = Chapter(storyId = "test-story", chapterNumber = 2, title = "Chương 2", url = "https://example.com/chuong-2")
            val ch3 = Chapter(storyId = "test-story", chapterNumber = 3, title = "Chương 3", url = "https://example.com/chuong-3")
            every { repository.observeChapters("test-story") } returns flowOf(listOf(ch1, ch2, ch3))
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")
            coEvery {
                repository.getChapterContent("test-story", 2, any())
            } returns ChapterContentResult(content = "Chương 2 đoạn 1\n\nChương 2 đoạn 2", title = "Chương 2")
            coEvery {
                repository.getChapterContent("test-story", 3, any())
            } returns ChapterContentResult(content = "Chương 3 đoạn 1\n\nChương 3 đoạn 2", title = "Chương 3")

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onIntent(ReaderIntent.SaveScrollPosition(45, 1))
            assertEquals(45, viewModel.state.value.initialScrollIndex)

            // Giả lập DB có sẵn tiến độ cũ của chương 2 ở cuối chương (88)
            coEvery {
                readingProgressRepository.getReadingProgress("test-story")
            } returns ReadingProgress(storyId = "test-story", lastChapterNumber = 2, scrollPosition = 88)

            // Vuốt lần 1: Chương 1 -> Chương 2
            viewModel.onIntent(ReaderIntent.LoadNextOnScroll)
            advanceUntilIdle()

            assertEquals(2, viewModel.state.value.currentChapterNumber)
            assertEquals(0, viewModel.state.value.initialScrollIndex)
            assertFalse(viewModel.state.value.isLoadingNextChapter)
            assertFalse(viewModel.state.value.scrollToEnd)
            coVerify {
                readingProgressRepository.saveReadingProgress(
                    match { it.storyId == "test-story" && it.lastChapterNumber == 2 && it.scrollPosition == 0 },
                )
            }

            // Vuốt lần 2 liên tiếp: Chương 2 -> Chương 3
            viewModel.onIntent(ReaderIntent.LoadNextOnScroll)
            advanceUntilIdle()

            assertEquals(3, viewModel.state.value.currentChapterNumber)
            assertEquals(0, viewModel.state.value.initialScrollIndex)
            assertFalse(viewModel.state.value.isLoadingNextChapter)
        }

    @Test
    fun `nextChapter resets initialScrollIndex to zero and does not restore old scroll position`() =
        runTest {
            val ch1 = Chapter(storyId = "test-story", chapterNumber = 1, title = "Chương 1", url = "https://example.com/chuong-1")
            val ch2 = Chapter(storyId = "test-story", chapterNumber = 2, title = "Chương 2", url = "https://example.com/chuong-2")
            every { repository.observeChapters("test-story") } returns flowOf(listOf(ch1, ch2))
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")
            coEvery {
                repository.getChapterContent("test-story", 2, any())
            } returns ChapterContentResult(content = "Chương 2 đoạn 1\n\nChương 2 đoạn 2", title = "Chương 2")

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onIntent(ReaderIntent.SaveScrollPosition(30, 1))
            coEvery {
                readingProgressRepository.getReadingProgress("test-story")
            } returns ReadingProgress(storyId = "test-story", lastChapterNumber = 2, scrollPosition = 60)

            viewModel.onIntent(ReaderIntent.NextChapter)
            advanceUntilIdle()

            assertEquals(2, viewModel.state.value.currentChapterNumber)
            assertEquals(0, viewModel.state.value.initialScrollIndex)
        }

    @Test
    fun `saveScrollPosition ignores stale event from previous chapterNumber or while loading or on error state`() =
        runTest {
            val ch1 = Chapter(storyId = "test-story", chapterNumber = 1, title = "Chương 1", url = "https://example.com/chuong-1")
            val ch2 = Chapter(storyId = "test-story", chapterNumber = 2, title = "Chương 2", url = "https://example.com/chuong-2")
            val ch3 = Chapter(storyId = "test-story", chapterNumber = 3, title = "Chương 3", url = "https://example.com/chuong-3")
            every { repository.observeChapters("test-story") } returns flowOf(listOf(ch1, ch2, ch3))
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")
            coEvery {
                repository.getChapterContent("test-story", 2, any())
            } returns ChapterContentResult(content = "Chương 2 đoạn 1\n\nChương 2 đoạn 2", title = "Chương 2")
            coEvery {
                repository.getChapterContent("test-story", 3, any())
            } throws RuntimeException("Network error on chapter 3")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // Chuyển sang chương 2
            viewModel.onIntent(ReaderIntent.LoadNextOnScroll)
            advanceUntilIdle()
            assertEquals(2, viewModel.state.value.currentChapterNumber)
            assertEquals(0, viewModel.state.value.initialScrollIndex)

            clearMocks(readingProgressRepository, answers = false)

            // Sự kiện trễ từ chương 1 gửi tới khi đang ở chương 2 -> phải bị bỏ qua
            viewModel.onIntent(ReaderIntent.SaveScrollPosition(position = 55, chapterNumber = 1))
            assertEquals(0, viewModel.state.value.initialScrollIndex)
            coVerify(exactly = 0) { readingProgressRepository.saveReadingProgress(any()) }

            // Chuyển sang chương 3 bị lỗi mạng (error != null) -> SaveScrollPosition phải bị bỏ qua
            viewModel.onIntent(ReaderIntent.NextChapter)
            advanceUntilIdle()
            assertNotNull(viewModel.state.value.error)

            viewModel.onIntent(ReaderIntent.SaveScrollPosition(position = 0, chapterNumber = 3))
            coVerify(exactly = 0) { readingProgressRepository.saveReadingProgress(any()) }
        }

    @Test
    fun `reprocessCurrentChapter on cache miss and retryLoadChapter preserve in-memory scrollPosition of same chapter`() =
        runTest {
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2\n\nĐoạn 3", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onIntent(ReaderIntent.SaveScrollPosition(28, 1))
            assertEquals(28, viewModel.state.value.initialScrollIndex)

            // Gọi RetryLoad trên cùng chương 1 khi đã cuộn tới đoạn 28 -> giữ nguyên vị trí 28
            viewModel.onIntent(ReaderIntent.RetryLoad)
            advanceUntilIdle()
            assertEquals(28, viewModel.state.value.initialScrollIndex)

            // Xóa contentCache qua reflection để mô phỏng cache miss khi reprocessCurrentChapter chạy
            val cacheField = ReaderViewModel::class.java.getDeclaredField("contentCache")
            cacheField.isAccessible = true
            val cacheMap = cacheField.get(viewModel) as MutableMap<*, *>
            cacheMap.clear()

            viewModel.onIntent(ReaderIntent.ToggleAutoFormat)
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.currentChapterNumber)
            assertEquals(28, viewModel.state.value.initialScrollIndex)
        }

    @Test
    fun `initial load on screen open still restores saved scrollPosition from DB`() =
        runTest {
            coEvery {
                readingProgressRepository.getReadingProgress("test-story")
            } returns ReadingProgress(storyId = "test-story", lastChapterNumber = 1, scrollPosition = 25)
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(25, viewModel.state.value.initialScrollIndex)
        }

    @Test
    fun `saveScrollPosition persists via appScope even when viewModelScope is cancelled on back press`() =
        runTest {
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            clearMocks(readingProgressRepository, answers = false)

            // Mô phỏng onDispose gọi SaveScrollPosition(42, 1) khi rời màn hình
            viewModel.onIntent(ReaderIntent.SaveScrollPosition(position = 42, chapterNumber = 1))
            val onClearedMethod = ReaderViewModel::class.java.getDeclaredMethod("onCleared")
            onClearedMethod.isAccessible = true
            onClearedMethod.invoke(viewModel)
            advanceUntilIdle()

            coVerify(atLeast = 1) {
                readingProgressRepository.saveReadingProgress(
                    match { it.storyId == "test-story" && it.lastChapterNumber == 1 && it.scrollPosition == 42 },
                )
            }
        }

    @Test
    fun `UpdateStoryReplacement toggles caseSensitive and reprocesses current chapter from cache without network call`() =
        runTest {
            var storedJson =
                """[{"from":"Mây tía","to":"Tử Vân","caseSensitive":false}]"""
            coEvery {
                textReplacementRepository.getStoryReplacements("test-story")
            } answers {
                com.personal.apptruyen.data.local.StoryReplacementData(
                    storyReplacementsEnabled = true,
                    storyCustomReplacements = storedJson,
                )
            }
            coEvery {
                textReplacementRepository.updateStoryReplacement(
                    storyId = "test-story",
                    index = 0,
                    from = "Mây tía",
                    to = "Tử Vân",
                    caseSensitive = true,
                    expected = any(),
                )
            } answers {
                storedJson = """[{"from":"Mây tía","to":"Tử Vân","caseSensitive":true}]"""
            }
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "mây tía và Mây tía", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // Initial: caseSensitive = false -> both replaced
            assertTrue(
                viewModel.state.value.content
                    .contains("Tử Vân và Tử Vân"),
            )

            clearMocks(repository, answers = false)

            // Toggle caseSensitive to true via UpdateStoryReplacement
            viewModel.onIntent(
                ReaderIntent.UpdateStoryReplacement(
                    index = 0,
                    from = "Mây tía",
                    to = "Tử Vân",
                    caseSensitive = true,
                ),
            )
            advanceUntilIdle()

            // Reprocessed from cache: only exact case "Mây tía" is replaced
            assertTrue(
                viewModel.state.value.content
                    .contains("mây tía và Tử Vân"),
            )
            coVerify(exactly = 0) { repository.getChapterContent(any(), any(), any()) }
        }

    @Test
    fun `SendReplacementToGlobal updates existing in-memory item when caseSensitive changes and reprocesses chapter`() =
        runTest {
            every { dataStore.data } returns
                flowOf(
                    preferencesOf(
                        SettingsKeys.TEXT_REPLACEMENT_ENABLED to true,
                        SettingsKeys.CUSTOM_REPLACEMENTS to
                            """[{"from":"Mây tía","to":"Tử Vân","caseSensitive":true}]""",
                    ),
                )
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = "mây tía và Mây tía", title = "Chương 1")
            coEvery {
                textReplacementRepository.sendReplacementToGlobal("Mây tía", "Tử Vân")
            } returns true

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.content
                    .contains("mây tía và Tử Vân"),
            )

            // Send same (from, to) with caseSensitive = false -> updates in-memory list and reprocesses
            viewModel.onIntent(
                ReaderIntent.SendReplacementToGlobal(
                    from = "Mây tía",
                    to = "Tử Vân",
                    caseSensitive = false,
                ),
            )
            advanceUntilIdle()

            assertEquals(
                "Đã cập nhật chế độ hoa thường cho \"Mây tía\" → \"Tử Vân\" trong cài đặt chung",
                viewModel.state.value.snackbarMessage,
            )
            assertTrue(
                viewModel.state.value.content
                    .contains("Tử Vân và Tử Vân"),
            )
        }

    @Test
    fun `TC-16 loadChapter preserves full visual paragraphs while truncating author note in ttsManager setContent`() =
        runTest {
            val chapterParagraphs =
                listOf(
                    "Đoạn 1: Hàn Lập bước vào mật thất.",
                    "Đoạn 2: Hắn lấy bình đan dược từ trong túi trữ vật ra.",
                    "Đoạn 3: Một viên đan dược tròn trịa tỏa hương thơm ngát.",
                    "Đoạn 4: Hắn nuốt viên đan dược rồi nhắm mắt vận công.",
                    "Đoạn 5: Linh khí hóa thành dòng chảy ấm áp đi khắp kinh mạch.",
                    "PS: Cầu nguyệt phiếu!",
                )
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = chapterParagraphs.joinToString("\n\n"), title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            val state = viewModel.state.value
            // Visual UI retains all 6 paragraphs including "PS: Cầu nguyệt phiếu!"
            assertEquals(6, state.paragraphs.size)
            assertTrue(state.content.contains("PS: Cầu nguyệt phiếu!"))
            assertTrue(state.paragraphs.last().contains("PS: Cầu nguyệt phiếu!"))
            assertEquals(1, state.ttsSkippedParagraphCount)

            // TTS receives only the first 5 story paragraphs
            val expectedTtsText = chapterParagraphs.dropLast(1).joinToString("\n\n")
            verify(atLeast = 1) {
                ttsManager.setContent(
                    match { !it.contains("PS:") && it == expectedTtsText },
                    "Chương 1",
                )
            }
        }

    @Test
    fun `TC-17 toggling TTS author note skip and per-story config reprocesses chapter from cache and updates idle TTS`() =
        runTest {
            val prefsFlow = MutableStateFlow<Preferences>(emptyPreferences())
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            val chapterParagraphs =
                listOf(
                    "Đoạn 1: Hàn Lập bước vào mật thất.",
                    "Đoạn 2: Hắn lấy bình đan dược từ trong túi trữ vật ra.",
                    "Đoạn 3: Một viên đan dược tròn trịa tỏa hương thơm ngát.",
                    "Đoạn 4: Hắn nuốt viên đan dược rồi nhắm mắt vận công.",
                    "Đoạn 5: Linh khí tràn ngập khắp đan điền.",
                    "PS: Kịch trường nhỏ cuối chương!",
                )
            val fullText = chapterParagraphs.joinToString("\n\n")
            val truncatedOneText = chapterParagraphs.dropLast(1).joinToString("\n\n")
            val truncatedTwoText = chapterParagraphs.dropLast(2).joinToString("\n\n")

            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = fullText, title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.ttsSkippedParagraphCount)
            clearMocks(repository, ttsManager, answers = false)

            // 1. Toggle global skip OFF while TTS is idle -> reprocesses without network call and sends full text to TTS
            viewModel.onIntent(ReaderIntent.ToggleTtsSkipAuthorNote)
            advanceUntilIdle()

            assertFalse(viewModel.state.value.ttsSkipAuthorNoteEnabled)
            assertEquals(false, prefsFlow.value[SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED])
            assertEquals(0, viewModel.state.value.ttsSkippedParagraphCount)
            coVerify(exactly = 0) { repository.getChapterContent(any(), any(), any()) }
            verify(atLeast = 1) {
                ttsManager.setContent(fullText, "Chương 1")
            }

            // 2. Enable per-story config and add custom marker "Kịch trường" while global skip is still OFF
            viewModel.onIntent(ReaderIntent.ToggleStoryTtsEndSkip)
            viewModel.onIntent(ReaderIntent.AddStoryTtsCustomMarker("Kịch trường"))
            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.storyTtsEndSkipConfig.enabled,
            )
            assertEquals(
                listOf("Kịch trường"),
                viewModel.state.value.storyTtsEndSkipConfig.customMarkers,
            )
            assertEquals(1, viewModel.state.value.ttsSkippedParagraphCount)
            verify(atLeast = 1) {
                ttsManager.setContent(truncatedOneText, "Chương 1")
            }

            // 3. Set skipLastParagraphs = 2 and remove custom marker "Kịch trường"
            viewModel.onIntent(ReaderIntent.SetStoryTtsSkipLastParagraphs(2))
            viewModel.onIntent(ReaderIntent.RemoveStoryTtsCustomMarker("Kịch trường"))
            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.storyTtsEndSkipConfig.customMarkers
                    .isEmpty(),
            )
            assertEquals(
                2,
                viewModel.state.value.storyTtsEndSkipConfig.skipLastParagraphs,
            )
            assertEquals(2, viewModel.state.value.ttsSkippedParagraphCount)
            verify(atLeast = 1) {
                ttsManager.setContent(truncatedTwoText, "Chương 1")
            }
        }

    @Test
    fun `TC-18 ttsSeekAndPlay on a skipped paragraph reloads full chapter content before seeking`() =
        runTest {
            val chapterParagraphs =
                listOf(
                    "Đoạn 1: Nội dung truyện chính.",
                    "Đoạn 2: Nội dung truyện chính tiếp theo.",
                    "Đoạn 3: Nội dung truyện chính thứ ba.",
                    "Đoạn 4: Nội dung truyện chính thứ tư.",
                    "Đoạn 5: Nội dung truyện chính kết thúc.",
                    "PS: Lời tác giả cuối chương.",
                )
            val fullText = chapterParagraphs.joinToString("\n\n")
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = fullText, title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.ttsSkippedParagraphCount)
            clearMocks(ttsManager, answers = false)

            // User long-presses directly on the skipped paragraph (index 5) to listen to it
            viewModel.ttsSeekAndPlay(5)
            advanceUntilIdle()

            assertEquals(0, viewModel.state.value.ttsSkippedParagraphCount)
            verifyOrder {
                ttsManager.setContent(fullText, "Chương 1")
                ttsManager.seekAndPlay(5)
            }
        }

    @Test
    fun `TC-19 toggling skip while TTS is playing preserves appliedTtsParagraphCount and seek on 2-para chapter does not autoNextChapter`() =
        runTest {
            val ttsStateFlow = MutableStateFlow(TtsService.TtsState())
            every { ttsManager.state } returns ttsStateFlow

            // Part (a): 6-paragraph chapter where index 5 is cut (appliedTtsParagraphCount = 5, isPlaying = true)
            val sixParagraphs =
                listOf(
                    "Đoạn 1: Nội dung chương truyện.",
                    "Đoạn 2: Nội dung chương truyện.",
                    "Đoạn 3: Nội dung chương truyện.",
                    "Đoạn 4: Nội dung chương truyện.",
                    "Đoạn 5: Nội dung chương truyện.",
                    "PS: Cảm ơn độc giả đã đọc chương này.",
                )
            val fullSixParaText = sixParagraphs.joinToString("\n\n")
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = fullSixParaText, title = "Chương 1")
            every {
                repository.observeChapters("test-story")
            } returns
                flowOf(
                    listOf(
                        Chapter("test-story", 1, "Chương 1", "https://example.com/chap-1"),
                        Chapter("test-story", 2, "Chương 2", "https://example.com/chap-2"),
                    ),
                )

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.ttsSkippedParagraphCount)

            // Simulate TTS actively playing paragraph 2 of 5 loaded paragraphs
            ttsStateFlow.value =
                TtsService.TtsState(
                    isPlaying = true,
                    isPaused = false,
                    currentParagraph = 2,
                    totalParagraphs = 5,
                )
            advanceUntilIdle()

            clearMocks(ttsManager, repository, answers = false)
            every { ttsManager.state } returns ttsStateFlow

            // User turns OFF skip while TTS is playing -> reprocessCurrentChapter syncs via updateContentPreservingState
            // without calling setContent, updating ttsSkippedParagraphCount = 0 immediately
            viewModel.onIntent(ReaderIntent.ToggleTtsSkipAuthorNote)
            advanceUntilIdle()

            assertEquals(0, viewModel.state.value.ttsSkippedParagraphCount)
            verify(exactly = 0) { ttsManager.setContent(any(), any()) }
            verify(exactly = 1) { ttsManager.updateContentPreservingState(fullSixParaText, "Chương 1", 2) }

            // User now long-presses index 5 -> all 6 paragraphs are already synced, so seekAndPlay(5) is called directly
            viewModel.ttsSeekAndPlay(5)
            advanceUntilIdle()

            assertEquals(0, viewModel.state.value.ttsSkippedParagraphCount)
            verifyOrder {
                ttsManager.updateContentPreservingState(fullSixParaText, "Chương 1", 2)
                ttsManager.seekAndPlay(5)
            }

            // Part (b): 2-paragraph chapter where index 1 is cut (appliedTtsParagraphCount = 1, isPlaying = true, currentParagraph = 0, totalParagraphs = 1)
            val twoParagraphs =
                listOf(
                    "Đoạn 1: Nội dung chương ngắn.",
                    "PS: Tác giả xin nghỉ.",
                )
            val fullTwoParaText = twoParagraphs.joinToString("\n\n")
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = fullTwoParaText, title = "Chương 1")

            val ttsStateFlow2 = MutableStateFlow(TtsService.TtsState())
            every { ttsManager.state } returns ttsStateFlow2
            val viewModel2 = createViewModel()
            advanceUntilIdle()

            assertEquals(1, viewModel2.state.value.ttsSkippedParagraphCount)

            // Start playing paragraph 0 of 1 loaded paragraph
            ttsStateFlow2.value =
                TtsService.TtsState(
                    isPlaying = true,
                    isPaused = false,
                    currentParagraph = 0,
                    totalParagraphs = 1,
                )
            advanceUntilIdle()

            clearMocks(ttsManager, repository, answers = false)
            every { ttsManager.state } returns ttsStateFlow2
            every {
                ttsManager.setContent(any(), any())
            } answers {
                // Simulate TtsService.setContent internally calling stop() at currentParagraph = 0, totalParagraphs = 1
                ttsStateFlow2.value =
                    TtsService.TtsState(
                        isPlaying = false,
                        isPaused = false,
                        currentParagraph = 0,
                        totalParagraphs = 1,
                    )
            }
            every { ttsManager.seekAndPlay(any()) } answers {
                ttsStateFlow2.value =
                    TtsService.TtsState(
                        isPlaying = true,
                        isPaused = false,
                        currentParagraph = firstArg(),
                        totalParagraphs = 2,
                    )
            }

            viewModel2.ttsSeekAndPlay(1)
            advanceUntilIdle()

            // Verify full content was reloaded for index 1 and chapter did NOT auto-advance to chapter 2
            verifyOrder {
                ttsManager.setContent(fullTwoParaText, "Chương 1")
                ttsManager.seekAndPlay(1)
            }
            assertEquals(1, viewModel2.state.value.currentChapterNumber)
            coVerify(exactly = 0) { repository.getChapterContent("test-story", 2, any()) }
        }

    @Test
    fun `onCleared does not overwrite saved progress when chapter is still loading or empty`() =
        runTest {
            val deferred = CompletableDeferred<ChapterContentResult>()
            coEvery { repository.getChapterContent("test-story", 1, any()) } coAnswers { deferred.await() }

            val viewModel = createViewModel()
            // Still loading, paragraphs empty
            assertTrue(viewModel.state.value.isLoading)
            assertTrue(
                viewModel.state.value.paragraphs
                    .isEmpty(),
            )

            clearMocks(readingProgressRepository, answers = false)

            val onClearedMethod = ReaderViewModel::class.java.getDeclaredMethod("onCleared")
            onClearedMethod.isAccessible = true
            onClearedMethod.invoke(viewModel)
            advanceUntilIdle()

            coVerify(exactly = 0) { readingProgressRepository.saveReadingProgress(any()) }
            deferred.cancel()
        }

    @Test
    fun `nextChapter when TTS is paused calls setContentPaused and does not auto-play`() =
        runTest {
            val ttsStateFlow = MutableStateFlow(TtsService.TtsState())
            every { ttsManager.state } returns ttsStateFlow
            every { repository.observeChapters("test-story") } returns
                flowOf(
                    listOf(
                        Chapter("test-story", 1, "Chương 1", "https://example.com/chap-1"),
                        Chapter("test-story", 2, "Chương 2", "https://example.com/chap-2"),
                    ),
                )
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Đoạn 1 chương 1", title = "Chương 1")
            coEvery { repository.getChapterContent("test-story", 2, any()) } returns
                ChapterContentResult(content = "Đoạn 1 chương 2", title = "Chương 2")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // Simulate TTS paused
            ttsStateFlow.value =
                TtsService.TtsState(
                    isPlaying = false,
                    isPaused = true,
                    currentParagraph = 0,
                    totalParagraphs = 1,
                )
            advanceUntilIdle()

            clearMocks(ttsManager, answers = false)
            every { ttsManager.state } returns ttsStateFlow

            viewModel.onIntent(ReaderIntent.NextChapter)
            advanceUntilIdle()

            verify(exactly = 1) { ttsManager.setContentPaused("Đoạn 1 chương 2", "Chương 2") }
            verify(exactly = 0) { ttsManager.play() }
        }

    @Test
    fun `SetTtsVoice intent updates selectedVoiceName and calls ttsManager setVoice`() =
        runTest {
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Nội dung chương 1", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onIntent(ReaderIntent.SetTtsVoice("vi-vn-x-gda-local"))
            advanceUntilIdle()

            assertEquals("vi-vn-x-gda-local", viewModel.state.value.selectedVoiceName)
            verify(exactly = 1) { ttsManager.setVoice("vi-vn-x-gda-local") }
        }

    @Test
    fun `ttsSeekAndPlay on normal paragraph does not wipe skip filter when serviceTotal is stale from shorter chapter`() =
        runTest {
            val ttsStateFlow =
                MutableStateFlow(
                    TtsService.TtsState(
                        isPlaying = false,
                        isPaused = false,
                        currentParagraph = 0,
                        totalParagraphs = 2, // Stale totalParagraphs from a previous shorter chapter
                    ),
                )
            every { ttsManager.state } returns ttsStateFlow

            val sixParagraphs =
                listOf(
                    "Đoạn 1: Nội dung chương mới.",
                    "Đoạn 2: Nội dung chương mới.",
                    "Đoạn 3: Nội dung chương mới.",
                    "Đoạn 4: Nội dung chương mới.",
                    "Đoạn 5: Nội dung chương mới.",
                    "PS. Quyển sách này cho điểm vấn đề...... Cà chua sửa lại cho điểm hệ thống.",
                )
            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = sixParagraphs.joinToString("\n\n"), title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.ttsSkippedParagraphCount)
            clearMocks(ttsManager, answers = false)
            every { ttsManager.state } returns ttsStateFlow

            // User long-presses paragraph 3 (index 3 < appliedTtsParagraphCount = 5, even though stale serviceTotal = 2)
            viewModel.ttsSeekAndPlay(3)
            advanceUntilIdle()

            // Must keep ttsSkippedParagraphCount = 1 and NOT reload unfiltered content
            assertEquals(1, viewModel.state.value.ttsSkippedParagraphCount)
            verify(exactly = 0) { ttsManager.setContent(any(), any()) }
            verify(exactly = 1) { ttsManager.seekAndPlay(3) }
        }

    @Test
    fun `TC-14 inline and tail credit skipping wires initial load seek and atomic active-TTS toggle OFF to ON`() =
        runTest {
            val prefsFlow = MutableStateFlow<Preferences>(emptyPreferences())
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            val ttsStateFlow = MutableStateFlow(TtsService.TtsState())
            every { ttsManager.state } returns ttsStateFlow

            val paragraphs =
                listOf(
                    "Truyện được nhúng bởi Wikidich.",
                    "Đoạn 1: Hàn Lập bước vào mật thất.",
                    "Đoạn 2: Hắn vận công hấp thu linh khí.",
                    "Đoạn 3: Ánh sáng xanh dịu nhẹ tỏa ra.",
                    "Đoạn 4: Một đạo kiếm khí bay vút lên trời.",
                    "PS. Quyển sách này cho điểm vấn đề...",
                )
            val fullText = paragraphs.joinToString("\n\n")
            val filteredText = paragraphs.dropLast(1).joinToString("\n\n")

            coEvery {
                repository.getChapterContent("test-story", 1, any())
            } returns ChapterContentResult(content = fullText, title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // (a) Visual paragraphs keep all 6, inline index 0 skipped, tail index 5 dropped -> count == 2
            assertEquals(6, viewModel.state.value.paragraphs.size)
            assertEquals(2, viewModel.state.value.ttsSkippedParagraphCount)
            verifyOrder {
                ttsManager.setContent(filteredText, "Chương 1")
                ttsManager.setSkippedParagraphIndices(setOf(0))
            }

            clearMocks(ttsManager, answers = false)
            every { ttsManager.state } returns ttsStateFlow

            // (b) Long-press normal index 2 preserves count == 2 and does not reload full content
            viewModel.ttsSeekAndPlay(2)
            advanceUntilIdle()
            assertEquals(2, viewModel.state.value.ttsSkippedParagraphCount)
            verify(exactly = 0) { ttsManager.setContent(any(), any()) }
            verify(exactly = 1) { ttsManager.seekAndPlay(2) }

            // Long-press inline-skipped index 0 decrements count to 1 without reloading full content or wiping tail cut
            viewModel.ttsSeekAndPlay(0)
            advanceUntilIdle()
            assertEquals(1, viewModel.state.value.ttsSkippedParagraphCount)
            verify(exactly = 0) { ttsManager.setContent(any(), any()) }
            verify(exactly = 1) { ttsManager.seekAndPlay(0) }

            // (c) Simulate TTS actively playing index 0 and toggle skip OFF -> ON
            ttsStateFlow.value =
                TtsService.TtsState(
                    isPlaying = true,
                    isPaused = false,
                    currentParagraph = 0,
                    totalParagraphs = 5,
                )
            advanceUntilIdle()
            clearMocks(ttsManager, answers = false)
            every { ttsManager.state } returns ttsStateFlow

            // Toggle OFF -> 3-arg updateContentPreservingState, count == 0
            viewModel.onIntent(ReaderIntent.ToggleTtsSkipAuthorNote)
            advanceUntilIdle()
            assertFalse(viewModel.state.value.ttsSkipAuthorNoteEnabled)
            assertEquals(0, viewModel.state.value.ttsSkippedParagraphCount)
            verify(exactly = 1) { ttsManager.updateContentPreservingState(fullText, "Chương 1", 0) }
            verify(exactly = 0) { ttsManager.updateContentPreservingState(any(), any(), any(), any()) }

            // Toggle ON while playing at index 0 -> atomic 4-arg updateContentPreservingState(..., setOf(0)) and count == 2
            viewModel.onIntent(ReaderIntent.ToggleTtsSkipAuthorNote)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.ttsSkipAuthorNoteEnabled)
            assertEquals(2, viewModel.state.value.ttsSkippedParagraphCount)
            verify(exactly = 1) {
                ttsManager.updateContentPreservingState(filteredText, "Chương 1", 0, setOf(0))
            }
        }

    @Test
    fun `TC-02 SetTtsVoice isolates System vs VieNeu voice routing when unbound and after runtime fallback`() =
        runTest {
            val prefsFlow =
                MutableStateFlow<Preferences>(
                    preferencesOf(
                        SettingsKeys.TTS_ENGINE_MODE to "vieneu_turbo",
                        SettingsKeys.TTS_VOICE to "vi-vn-x-gda-local",
                        SettingsKeys.TTS_VIENEU_VOICE to "minh_quan_pro",
                    ),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            // Start with unbound TtsManager (isInitialized = false, default activeEngineMode = SYSTEM)
            val ttsStateFlow = MutableStateFlow(TtsService.TtsState(isInitialized = false))
            every { ttsManager.state } returns ttsStateFlow
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Nội dung chương 1", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // Must NOT replay System TTS_VOICE onto VieNeu on load
            verify(exactly = 0) { ttsManager.setVoice("vi-vn-x-gda-local") }
            verify(exactly = 1) {
                ttsManager.setVoice("minh_quan_pro", com.personal.apptruyen.tts.TtsEngineMode.VIENEU_TURBO)
            }

            // 1. Unbound selection while configured mode is VIENEU_TURBO -> writes TTS_VIENEU_VOICE only
            viewModel.onIntent(ReaderIntent.SetTtsVoice("ngoc_huyen_pro"))
            advanceUntilIdle()
            assertEquals("ngoc_huyen_pro", prefsFlow.value[SettingsKeys.TTS_VIENEU_VOICE])
            assertEquals("vi-vn-x-gda-local", prefsFlow.value[SettingsKeys.TTS_VOICE])
            verify(exactly = 1) {
                ttsManager.setVoice("ngoc_huyen_pro", com.personal.apptruyen.tts.TtsEngineMode.VIENEU_TURBO)
            }

            // 2. Runtime fallback (isInitialized = true, activeEngineMode = SYSTEM) -> writes TTS_VOICE only
            ttsStateFlow.value =
                TtsService.TtsState(
                    isInitialized = true,
                    configuredEngineMode = com.personal.apptruyen.tts.TtsEngineMode.VIENEU_TURBO,
                    activeEngineMode = com.personal.apptruyen.tts.TtsEngineMode.SYSTEM,
                )
            viewModel.onIntent(ReaderIntent.SetTtsVoice("vi-vn-x-gdb-local"))
            advanceUntilIdle()

            assertEquals("vi-vn-x-gdb-local", prefsFlow.value[SettingsKeys.TTS_VOICE])
            assertEquals("ngoc_huyen_pro", prefsFlow.value[SettingsKeys.TTS_VIENEU_VOICE])
            verify(exactly = 1) { ttsManager.setVoice("vi-vn-x-gdb-local") }
        }

    @Test
    fun `nextChapter and loadNextChapterOnScroll guard end of story without fetching non-existent chapter`() =
        runTest {
            val chapter1 = Chapter(storyId = "test-story", chapterNumber = 1, title = "Chương 1", url = "https://example.com/chuong-1")
            every { repository.observeChapters("test-story") } returns flowOf(listOf(chapter1))
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Nội dung chương cuối", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertFalse(viewModel.state.value.hasNextChapter)

            viewModel.onIntent(ReaderIntent.NextChapter)
            advanceUntilIdle()
            assertEquals("Bạn đang ở chương cuối cùng", viewModel.state.value.snackbarMessage)
            coVerify(exactly = 0) { repository.getChapterContent("test-story", 2, any()) }

            viewModel.onIntent(ReaderIntent.LoadNextOnScroll)
            advanceUntilIdle()
            assertFalse(viewModel.state.value.isLoadingNextChapter)
            coVerify(exactly = 0) { repository.getChapterContent("test-story", 2, any()) }
        }

    @Test
    fun `TTS MVI intents dispatch cleanly to TtsManager and persist speed and pitch`() =
        runTest {
            val prefsFlow = MutableStateFlow<Preferences>(emptyPreferences())
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Đoạn 1\n\nĐoạn 2", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onIntent(ReaderIntent.TtsPlay)
            viewModel.onIntent(ReaderIntent.TtsPause)
            viewModel.onIntent(ReaderIntent.TtsStop)
            viewModel.onIntent(ReaderIntent.TtsCycleSpeed)
            viewModel.onIntent(ReaderIntent.TtsSetSpeed(1.35f))
            viewModel.onIntent(ReaderIntent.TtsSetPitch(0.9f))
            viewModel.onIntent(ReaderIntent.TtsSeekAndPlay(0))
            advanceUntilIdle()

            verify(exactly = 1) { ttsManager.play() }
            verify(exactly = 1) { ttsManager.pause() }
            verify(exactly = 1) { ttsManager.stop() }
            verify(exactly = 1) { ttsManager.cycleSpeed() }
            verify(exactly = 1) { ttsManager.setSpeed(1.35f) }
            verify(exactly = 1) { ttsManager.setPitch(0.9f) }
            verify(exactly = 1) { ttsManager.seekAndPlay(0) }
            assertEquals(1.35f, prefsFlow.value[SettingsKeys.TTS_SPEED])
            assertEquals(0.9f, prefsFlow.value[SettingsKeys.TTS_PITCH])
        }

    @Test
    fun `TtsPlay disables copyMode and autoScroll and ToggleAutoScroll pauses active TTS`() =
        runTest {
            val ttsStateFlow = MutableStateFlow(TtsService.TtsState(isPlaying = true))
            every { ttsManager.state } returns ttsStateFlow
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Đoạn 1", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            // Enabling auto-scroll pauses playing TTS
            viewModel.onIntent(ReaderIntent.ToggleAutoScroll)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.autoScrollEnabled)
            verify(atLeast = 1) { ttsManager.pause() }

            // Enabling copyMode + calling TtsPlay disables both
            viewModel.onIntent(ReaderIntent.ToggleCopyMode)
            assertTrue(viewModel.state.value.copyMode)

            viewModel.onIntent(ReaderIntent.TtsPlay)
            assertFalse(viewModel.state.value.copyMode)
            assertFalse(viewModel.state.value.autoScrollEnabled)
            assertEquals("Đã tắt Chế độ Copy để phát giọng đọc", viewModel.state.value.snackbarMessage)
        }

    @Test
    fun `catalogVoiceOptions preloads voices from systemTtsInspector before playback`() =
        runTest {
            val expectedVoices = listOf(TtsVoiceOption("vi-vn-x-gda-local", "Tiếng Việt (Nữ)"))
            coEvery { systemTtsInspector.getOfflineVietnameseVoices("") } returns expectedVoices
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Đoạn 1", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(
                expectedVoices,
                viewModel.state.value.catalogVoiceOptions
                    .toList(),
            )
        }

    @Test
    fun `offline Vietnamese voice dialog opens when system TTS lacks vi voice and switches to VieNeu when ready`() =
        runTest {
            val prefsFlow = MutableStateFlow<Preferences>(emptyPreferences())
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }
            every { vieNeuModelManager.isModelReady() } returns true
            every { vieNeuModelManager.isNativeG2pAvailable() } returns true
            val ttsStateFlow = MutableStateFlow(TtsService.TtsState(isInitialized = false))
            every { ttsManager.state } returns ttsStateFlow
            coEvery { repository.getChapterContent("test-story", 1, any()) } returns
                ChapterContentResult(content = "Đoạn 1", title = "Chương 1")

            val viewModel = createViewModel()
            advanceUntilIdle()
            assertFalse(viewModel.state.value.isOfflineVoiceDialogVisible)

            ttsStateFlow.value =
                TtsService.TtsState(
                    isInitialized = true,
                    activeEngineMode = TtsEngineMode.SYSTEM,
                    hasVietnameseVoice = false,
                )
            advanceUntilIdle()
            assertTrue(viewModel.state.value.isOfflineVoiceDialogVisible)
            assertTrue(viewModel.state.value.canSwitchToVieNeu)

            viewModel.onIntent(ReaderIntent.SwitchToVieNeuFromDialog)
            advanceUntilIdle()
            assertFalse(viewModel.state.value.isOfflineVoiceDialogVisible)
            assertEquals(TtsEngineMode.VIENEU_TURBO.storageValue, prefsFlow.value[SettingsKeys.TTS_ENGINE_MODE])
            assertEquals("Đã chuyển sang giọng đọc VieNeu AI (Offline)", viewModel.state.value.snackbarMessage)

            // Re-emitting same unready state does not pop dialog again in same session
            ttsStateFlow.value =
                TtsService.TtsState(
                    isInitialized = true,
                    activeEngineMode = TtsEngineMode.SYSTEM,
                    hasVietnameseVoice = false,
                )
            advanceUntilIdle()
            viewModel.onIntent(ReaderIntent.DismissOfflineVoiceDialog)
            assertFalse(viewModel.state.value.isOfflineVoiceDialogVisible)
        }
}
