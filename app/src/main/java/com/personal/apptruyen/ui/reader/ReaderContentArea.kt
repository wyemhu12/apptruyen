package com.personal.apptruyen.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.apptruyen.data.model.PokemonMatchRange
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.ui.theme.BeVietnamPro
import com.personal.apptruyen.ui.theme.NotoSerif
import kotlinx.collections.immutable.persistentListOf

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReaderContentArea(
    state: ReaderViewModel.ReaderState,
    ttsState: TtsService.TtsState,
    paragraphs: List<String>,
    listState: LazyListState,
    nestedScrollConnection: NestedScrollConnection,
    topPadding: Dp,
    bottomPadding: Dp,
    bgColor: Color,
    textColor: Color,
    accentColor: Color,
    highlightColor: Color,
    errorColor: Color,
    prevSwipeCount: Int,
    nextSwipeCount: Int,
    copyMode: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleBars: () -> Unit,
    onSeekAndPlay: (Int) -> Unit,
    onPokemonClick: (PokemonMatchRange) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current

    when {
        state.isLoading -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(36.dp),
                        strokeWidth = 3.dp,
                        color = accentColor,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        "Đang tải nội dung...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor.copy(alpha = 0.7f),
                    )
                }
            }
        }
        state.error != null -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = state.error,
                        color = errorColor,
                        modifier = Modifier.padding(32.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = onBack,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, accentColor),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                        ) {
                            Text("Quay lại")
                        }
                        Button(
                            onClick = onRetry,
                            shape = RoundedCornerShape(12.dp),
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = accentColor,
                                    contentColor = bgColor,
                                ),
                        ) {
                            Text("Thử lại")
                        }
                    }
                }
            }
        }
        else -> {
            val resolvedFont =
                when (state.fontFamily) {
                    ReaderViewModel.ReaderFontFamily.NOTO_SERIF -> NotoSerif
                    ReaderViewModel.ReaderFontFamily.ROBOTO -> FontFamily.SansSerif
                    ReaderViewModel.ReaderFontFamily.BE_VIETNAM_PRO -> BeVietnamPro
                    ReaderViewModel.ReaderFontFamily.SYSTEM -> FontFamily.Default
                }
            val textStyle =
                TextStyle(
                    fontSize = state.fontSize.sp,
                    lineHeight = (state.fontSize * state.lineSpacing).sp,
                    color = textColor,
                    fontFamily = resolvedFont,
                    fontWeight = FontWeight.Medium,
                )

            val listContent: @Composable () -> Unit = {
                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .nestedScroll(nestedScrollConnection),
                    contentPadding =
                        PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = topPadding + 16.dp,
                            bottom = bottomPadding + 16.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item(key = "prev_chapter_section", contentType = "prev_section") {
                        PrevChapterSection(
                            hasPrevChapter = state.hasPrevChapter,
                            isLoadingPrevChapter = state.isLoadingPrevChapter,
                            readerTheme = state.readerTheme,
                            textColor = textColor,
                            swipeCount = prevSwipeCount,
                            onPrevChapter = onPrevChapter,
                        )
                    }

                    item(key = "chapter_title", contentType = "chapter_title") {
                        Text(
                            text = state.chapterTitle,
                            style =
                                MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = resolvedFont,
                                    fontWeight = FontWeight.Bold,
                                ),
                            color = textColor,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleBars() }
                                    .padding(bottom = 16.dp),
                        )
                    }

                    itemsIndexed(
                        items = paragraphs,
                        key = { index, _ -> "paragraph_$index" },
                        contentType = { _, _ -> "paragraph" },
                    ) { index, paragraph ->
                        val isActive =
                            index == ttsState.currentParagraph &&
                                (ttsState.isPlaying || ttsState.isPaused)

                        val paragraphBgColor by animateColorAsState(
                            targetValue = if (isActive) highlightColor else Color.Transparent,
                            animationSpec = tween(400),
                            label = "paragraphHighlight",
                        )

                        val baseModifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(paragraphBgColor)

                        if (copyMode) {
                            Text(
                                text = paragraph,
                                style = textStyle,
                                modifier =
                                    baseModifier
                                        .padding(vertical = 8.dp, horizontal = 6.dp),
                            )
                        } else {
                            val paragraphMatches =
                                if (state.pokemonLookupEnabled) {
                                    state.paragraphPokemonMatches[index] ?: persistentListOf()
                                } else {
                                    persistentListOf()
                                }
                            ReaderParagraphItem(
                                paragraph = paragraph,
                                matches = paragraphMatches,
                                textStyle = textStyle,
                                readerTheme = state.readerTheme,
                                modifier = baseModifier,
                                onToggleBars = onToggleBars,
                                onLongPressSeekAndPlay = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSeekAndPlay(index)
                                },
                                onPokemonClick = onPokemonClick,
                            )
                        }
                    }

                    item(key = "next_chapter_section") {
                        NextChapterSection(
                            hasNextChapter = state.hasNextChapter,
                            isLoadingNextChapter = state.isLoadingNextChapter,
                            readerTheme = state.readerTheme,
                            textColor = textColor,
                            swipeCount = nextSwipeCount,
                            onNextChapter = onNextChapter,
                        )
                    }
                }
            }

            if (copyMode) {
                SelectionContainer {
                    listContent()
                }
            } else {
                listContent()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderTopBar(
    visible: Boolean,
    chapterTitle: String,
    topBarColor: Color,
    topBarContentColor: Color,
    onBack: () -> Unit,
    onToggleSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { -it }),
        exit = slideOutVertically(targetOffsetY = { -it }),
        modifier = modifier,
    ) {
        TopAppBar(
            title = {
                Text(
                    text = chapterTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                }
            },
            actions = {
                IconButton(onClick = onToggleSettings) {
                    Icon(Icons.Default.Tune, contentDescription = "Cài đặt đọc")
                }
            },
            colors =
                TopAppBarDefaults.topAppBarColors(
                    containerColor = topBarColor,
                    titleContentColor = topBarContentColor,
                    navigationIconContentColor = topBarContentColor,
                    actionIconContentColor = topBarContentColor,
                ),
        )
    }
}
