package com.personal.apptruyen.ui.reader

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.ui.theme.rememberReaderThemeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    // Force new LazyListState khi chương thay đổi → scroll position luôn bắt đầu từ 0 trước khi khôi phục initialScrollIndex
    val listState = remember(state.currentChapterNumber) { LazyListState() }
    val hapticTop = LocalHapticFeedback.current

    // Độ sáng màn hình đặt ở cấp gốc ReaderScreen để không bị reset khi đóng bảng Cài đặt
    val currentActivity = LocalActivity.current
    val view = LocalView.current
    var brightness by rememberSaveable {
        val windowBrightness = currentActivity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (windowBrightness in 0.01f..1f) windowBrightness else -1f)
    }
    LaunchedEffect(currentActivity, brightness) {
        if (brightness in 0.01f..1f) {
            currentActivity?.window?.let { window ->
                val lp = window.attributes
                lp.screenBrightness = brightness
                window.attributes = lp
            }
        }
    }
    DisposableEffect(currentActivity) {
        onDispose {
            currentActivity?.window?.let { window ->
                val lp = window.attributes
                lp.screenBrightness = -1f
                window.attributes = lp
            }
        }
    }
    // Sync status/navigation bar icon contrast with ReaderTheme and restore on exit
    DisposableEffect(currentActivity, view, state.readerTheme) {
        val window = currentActivity?.window
        val controller = if (window != null) WindowCompat.getInsetsController(window, view) else null
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        val lightBars = state.readerTheme != ReaderViewModel.ReaderTheme.DARK
        controller?.isAppearanceLightStatusBars = lightBars
        controller?.isAppearanceLightNavigationBars = lightBars
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    var nextSwipeCount by remember(state.currentChapterNumber) { mutableIntStateOf(0) }
    var prevSwipeCount by remember(state.currentChapterNumber) { mutableIntStateOf(0) }
    val overscrollThreshold: Float = with(LocalDensity.current) { 80.dp.toPx() }

    val paragraphs =
        if (state.paragraphs.isNotEmpty()) {
            state.paragraphs
        } else {
            remember(state.content) {
                if (state.content.isBlank()) {
                    emptyList()
                } else {
                    TtsManager.splitIntoParagraphs(state.content)
                }
            }
        }

    // Khôi phục vị trí cuộn sau khi chương tải xong, sau đó mới lắng nghe snapshotFlow để lưu debounce
    LaunchedEffect(state.currentChapterNumber, state.isLoading) {
        if (state.isLoading || state.error != null || paragraphs.isEmpty()) return@LaunchedEffect
        val effectChapterNumber = state.currentChapterNumber
        if (state.scrollToEnd) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }
                .first { it > 2 }
            listState.scrollToItem(listState.layoutInfo.totalItemsCount - 1)
        } else if (state.initialScrollIndex > 0) {
            val maxItemIndex = (paragraphs.size + 1).coerceAtLeast(0)
            listState.scrollToItem(state.initialScrollIndex.coerceIn(0, maxItemIndex))
        } else if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
            listState.scrollToItem(0)
        }
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .drop(1)
            .collectLatest { index ->
                delay(1000L)
                viewModel.onIntent(ReaderIntent.SaveScrollPosition(index, effectChapterNumber))
            }
    }

    // Lưu vị trí cuộn và chốt phiên đọc khi ON_PAUSE / onDispose; mở lại phiên khi ON_RESUME
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentState by rememberUpdatedState(state)
    val currentParagraphs by rememberUpdatedState(paragraphs)
    val currentListState by rememberUpdatedState(listState)
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        viewModel.onIntent(ReaderIntent.OnReaderResumed)
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        if (!currentState.isLoading && currentState.error == null && currentParagraphs.isNotEmpty()) {
                            viewModel.onIntent(
                                ReaderIntent.SaveScrollPosition(
                                    currentListState.firstVisibleItemIndex,
                                    currentState.currentChapterNumber,
                                ),
                            )
                        }
                        viewModel.onIntent(ReaderIntent.OnReaderPaused)
                    }
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!currentState.isLoading && currentState.error == null && currentParagraphs.isNotEmpty()) {
                viewModel.onIntent(
                    ReaderIntent.SaveScrollPosition(
                        currentListState.firstVisibleItemIndex,
                        currentState.currentChapterNumber,
                    ),
                )
            }
            viewModel.onIntent(ReaderIntent.OnReaderPaused)
        }
    }

    // Auto-scroll to current paragraph when TTS is playing or paused (resume)
    LaunchedEffect(ttsState.currentParagraph, ttsState.isPlaying, ttsState.isPaused) {
        if ((ttsState.isPlaying || ttsState.isPaused) && paragraphs.isNotEmpty()) {
            // +2 because item 0 is PrevChapterSection, item 1 is chapter title
            listState.animateScrollToItem(ttsState.currentParagraph + 2)
        }
    }

    // Auto-scroll — VSYNC-aligned, pauses during TTS / dialogs / panels, auto-stops at chapter end
    if (state.autoScrollEnabled &&
        !state.showSettings &&
        !state.showChapterList &&
        !state.isLoading &&
        !ttsState.isPlaying &&
        state.selectedPokemon == null
    ) {
        LaunchedEffect(state.autoScrollSpeed, state.autoScrollEnabled, state.currentChapterNumber) {
            val speedPxPerSec = state.autoScrollSpeed * 24f
            var lastFrameTimeNanos = 0L
            while (isActive) {
                withFrameNanos { frameTimeNanos ->
                    if (listState.layoutInfo.totalItemsCount > 0 && !listState.canScrollForward) {
                        viewModel.onIntent(ReaderIntent.ToggleAutoScroll)
                        return@withFrameNanos
                    }
                    if (lastFrameTimeNanos != 0L) {
                        val dt = (frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f
                        if (!listState.isScrollInProgress) {
                            listState.dispatchRawDelta(speedPxPerSec * dt)
                        }
                    }
                    lastFrameTimeNanos = frameTimeNanos
                }
                if (listState.layoutInfo.totalItemsCount > 0 && !listState.canScrollForward) {
                    break
                }
            }
        }
    }

    val nestedScrollConnection =
        remember(state.currentChapterNumber) {
            object : NestedScrollConnection {
                private var bottomAccum = 0f
                private var topAccum = 0f

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    when {
                        available.y < 0f -> {
                            if (currentState.hasNextChapter) {
                                bottomAccum += abs(available.y)
                                if (bottomAccum >= overscrollThreshold) {
                                    nextSwipeCount++
                                    bottomAccum = 0f
                                }
                            }
                        }
                        available.y > 0f -> {
                            if (currentState.hasPrevChapter) {
                                topAccum += available.y
                                if (topAccum >= overscrollThreshold) {
                                    prevSwipeCount++
                                    topAccum = 0f
                                }
                            }
                        }
                    }
                    if (consumed.y > 0f) bottomAccum = 0f
                    if (consumed.y < 0f) topAccum = 0f
                    return Offset.Zero
                }
            }
        }

    LaunchedEffect(nextSwipeCount) {
        if (nextSwipeCount >= 2 && currentState.hasNextChapter) {
            nextSwipeCount = 0
            viewModel.onIntent(ReaderIntent.LoadNextOnScroll)
        } else if (nextSwipeCount == 1) {
            delay(3000L)
            nextSwipeCount = 0
        }
    }
    LaunchedEffect(prevSwipeCount) {
        if (prevSwipeCount >= 2 && currentState.hasPrevChapter) {
            prevSwipeCount = 0
            viewModel.onIntent(ReaderIntent.LoadPrevOnScroll)
        } else if (prevSwipeCount == 1) {
            delay(3000L)
            prevSwipeCount = 0
        }
    }

    val readerColors = rememberReaderThemeColors(state.readerTheme)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topPadding = statusBarTop + 64.dp
    val bottomPadding = navBarBottom + 140.dp

    LaunchedEffect(state.showSettings) {
        if (state.showSettings && !state.areBarsVisible) {
            viewModel.onIntent(ReaderIntent.ToggleBars)
        }
    }

    BackHandler(enabled = state.showSettings || state.showChapterList) {
        when {
            state.showSettings -> viewModel.onIntent(ReaderIntent.ToggleSettings)
            state.showChapterList -> viewModel.onIntent(ReaderIntent.ToggleChapterList)
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(readerColors.backgroundColor),
    ) {
        ReaderContentArea(
            state = state,
            ttsState = ttsState,
            paragraphs = paragraphs,
            listState = listState,
            nestedScrollConnection = nestedScrollConnection,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            bgColor = readerColors.backgroundColor,
            textColor = readerColors.textColor,
            accentColor = readerColors.accentColor,
            highlightColor = readerColors.highlightBackground,
            errorColor = readerColors.errorColor,
            prevSwipeCount = prevSwipeCount,
            nextSwipeCount = nextSwipeCount,
            copyMode = state.copyMode,
            onBack = onBack,
            onRetry = { viewModel.onIntent(ReaderIntent.RetryLoad) },
            onToggleBars = {
                if (!state.showChapterList) {
                    if (state.autoScrollEnabled) {
                        viewModel.onIntent(ReaderIntent.ToggleAutoScroll)
                    }
                    viewModel.onIntent(ReaderIntent.ToggleBars)
                }
            },
            onSeekAndPlay = { viewModel.onIntent(ReaderIntent.TtsSeekAndPlay(it)) },
            onPokemonClick = { match -> viewModel.onIntent(ReaderIntent.SelectPokemon(match)) },
            onPrevChapter = {
                hapticTop.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.onIntent(ReaderIntent.PrevChapter)
            },
            onNextChapter = {
                hapticTop.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.onIntent(ReaderIntent.NextChapter)
            },
        )

        ReaderTopBar(
            visible = state.areBarsVisible,
            chapterTitle = state.chapterTitle,
            topBarColor = readerColors.panelBackground,
            topBarContentColor = readerColors.panelContentColor,
            onBack = onBack,
            onToggleSettings = { viewModel.onIntent(ReaderIntent.ToggleSettings) },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        ReaderStatusPills(
            autoScrollEnabled = state.autoScrollEnabled,
            autoScrollSpeed = state.autoScrollSpeed,
            copyMode = state.copyMode,
            areBarsVisible = state.areBarsVisible,
            onToggleAutoScroll = { viewModel.onIntent(ReaderIntent.ToggleAutoScroll) },
            onToggleCopyMode = { viewModel.onIntent(ReaderIntent.ToggleCopyMode) },
        )

        AnimatedVisibility(
            visible = state.areBarsVisible,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            TtsControlBar(
                ttsState = ttsState,
                readerTheme = state.readerTheme,
                hasPrevChapter = state.hasPrevChapter,
                hasNextChapter = state.hasNextChapter,
                onPlay = { viewModel.onIntent(ReaderIntent.TtsPlay) },
                onPause = { viewModel.onIntent(ReaderIntent.TtsPause) },
                onStop = { viewModel.onIntent(ReaderIntent.TtsStop) },
                onNext = { viewModel.onIntent(ReaderIntent.NextChapter) },
                onPrev = { viewModel.onIntent(ReaderIntent.PrevChapter) },
                onCycleSpeed = { viewModel.onIntent(ReaderIntent.TtsCycleSpeed) },
                onSpeedChange = { viewModel.onIntent(ReaderIntent.TtsSetSpeed(it)) },
                onPitchChange = { viewModel.onIntent(ReaderIntent.TtsSetPitch(it)) },
                onShowChapterList = { viewModel.onIntent(ReaderIntent.ToggleChapterList) },
            )
        }

        AnimatedVisibility(
            visible = state.showSettings,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val effectiveEngineMode =
                if (ttsState.isInitialized) ttsState.activeEngineMode else state.ttsEngineMode
            ReaderSettingsPanel(
                fontSize = state.fontSize,
                theme = state.readerTheme,
                copyMode = state.copyMode,
                textReplacementEnabled = state.textReplacementEnabled,
                autoFormatEnabled = state.autoFormatEnabled,
                lineSpacing = state.lineSpacing,
                brightness = if (brightness < 0f) 0.5f else brightness,
                isSystemBrightness = brightness < 0f,
                fontFamily = state.fontFamily,
                storyReplacementsEnabled = state.storyReplacementsEnabled,
                storyReplacements = state.storyReplacements,
                autoScrollEnabled = state.autoScrollEnabled,
                autoScrollSpeed = state.autoScrollSpeed,
                pokemonLookupEnabled = state.pokemonLookupEnabled,
                ttsSkipAuthorNoteEnabled = state.ttsSkipAuthorNoteEnabled,
                storyTtsEndSkipConfig = state.storyTtsEndSkipConfig,
                ttsSkippedParagraphCount = state.ttsSkippedParagraphCount,
                availableVoices = ttsState.availableVoices,
                availableVoiceOptions =
                    if (ttsState.availableVoiceOptions.isNotEmpty()) {
                        ttsState.availableVoiceOptions
                    } else {
                        state.catalogVoiceOptions
                    },
                effectiveTtsEngineMode = effectiveEngineMode,
                selectedVoiceName =
                    if (effectiveEngineMode == TtsEngineMode.VIENEU_TURBO) {
                        state.selectedVieNeuVoiceId.ifBlank { ttsState.currentVoiceName }
                    } else {
                        state.selectedVoiceName.ifBlank { ttsState.currentVoiceName }
                    },
                onSelectTtsVoice = { viewModel.onIntent(ReaderIntent.SetTtsVoice(it)) },
                onBrightnessChange = { value -> brightness = value.coerceIn(0.01f, 1f) },
                onResetSystemBrightness = {
                    brightness = -1f
                    currentActivity?.window?.let { window ->
                        val lp = window.attributes
                        lp.screenBrightness = -1f
                        window.attributes = lp
                    }
                },
                onFontSizeChange = { viewModel.onIntent(ReaderIntent.SetFontSize(it)) },
                onThemeChange = { viewModel.onIntent(ReaderIntent.SetReaderTheme(it)) },
                onToggleCopyMode = { viewModel.onIntent(ReaderIntent.ToggleCopyMode) },
                onToggleTextReplacement = { viewModel.onIntent(ReaderIntent.ToggleTextReplacement) },
                onToggleAutoFormat = { viewModel.onIntent(ReaderIntent.ToggleAutoFormat) },
                onTogglePokemonLookup = { viewModel.onIntent(ReaderIntent.TogglePokemonLookup) },
                onToggleTtsSkipAuthorNote = { viewModel.onIntent(ReaderIntent.ToggleTtsSkipAuthorNote) },
                onToggleStoryTtsEndSkip = { viewModel.onIntent(ReaderIntent.ToggleStoryTtsEndSkip) },
                onSetStoryTtsSkipLastParagraphs = {
                    viewModel.onIntent(ReaderIntent.SetStoryTtsSkipLastParagraphs(it))
                },
                onAddStoryTtsCustomMarker = { viewModel.onIntent(ReaderIntent.AddStoryTtsCustomMarker(it)) },
                onRemoveStoryTtsCustomMarker = { viewModel.onIntent(ReaderIntent.RemoveStoryTtsCustomMarker(it)) },
                onLineSpacingChange = { viewModel.onIntent(ReaderIntent.SetLineSpacing(it)) },
                onFontFamilyChange = { viewModel.onIntent(ReaderIntent.SetFontFamily(it)) },
                onToggleStoryReplacements = { viewModel.onIntent(ReaderIntent.ToggleStoryReplacements) },
                onAddStoryReplacement = { from, to, caseSensitive ->
                    viewModel.onIntent(ReaderIntent.AddStoryReplacement(from, to, caseSensitive))
                },
                onUpdateStoryReplacement = { index, expected, from, to, caseSensitive ->
                    viewModel.onIntent(
                        ReaderIntent.UpdateStoryReplacement(index, from, to, caseSensitive, expected),
                    )
                },
                onRemoveStoryReplacement = { index, expected ->
                    viewModel.onIntent(ReaderIntent.RemoveStoryReplacement(index, expected))
                },
                onSendToGlobal = { from, to, caseSensitive ->
                    viewModel.onIntent(ReaderIntent.SendReplacementToGlobal(from, to, caseSensitive))
                },
                onToggleAutoScroll = { viewModel.onIntent(ReaderIntent.ToggleAutoScroll) },
                onSetAutoScrollSpeed = { viewModel.onIntent(ReaderIntent.SetAutoScrollSpeed(it)) },
                onDismiss = { viewModel.onIntent(ReaderIntent.ToggleSettings) },
            )
        }

        ReaderFeedbackSnackbars(
            ttsErrorMessage = ttsState.errorMessage,
            snackbarMessage = state.snackbarMessage,
            onClearSnackbar = { viewModel.onIntent(ReaderIntent.ClearSnackbar) },
        )

        ReaderDialogsHost(
            state = state,
            onChapterClick = { chapter -> viewModel.onIntent(ReaderIntent.NavigateToChapter(chapter)) },
            onDismissChapterList = { viewModel.onIntent(ReaderIntent.ToggleChapterList) },
            onDismissPokemonDialog = { viewModel.onIntent(ReaderIntent.DismissPokemonDialog) },
            onOpenTtsSettings = {
                openSystemTtsSettings(currentActivity)
                viewModel.onIntent(ReaderIntent.DismissOfflineVoiceDialog)
            },
            onSwitchToVieNeu = { viewModel.onIntent(ReaderIntent.SwitchToVieNeuFromDialog) },
            onDismissOfflineVoiceDialog = { viewModel.onIntent(ReaderIntent.DismissOfflineVoiceDialog) },
        )
    }
}
