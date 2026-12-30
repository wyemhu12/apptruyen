package com.personal.apptruyen.ui.reader

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personal.apptruyen.data.model.Chapter
import kotlinx.coroutines.delay
import timber.log.Timber

@Composable
internal fun BoxScope.ReaderStatusPills(
    autoScrollEnabled: Boolean,
    autoScrollSpeed: Int,
    copyMode: Boolean,
    areBarsVisible: Boolean,
    onToggleAutoScroll: () -> Unit,
    onToggleCopyMode: () -> Unit,
) {
    // Auto-scroll indicator (tap to pause)
    AnimatedVisibility(
        visible = autoScrollEnabled,
        enter = fadeIn() + slideInVertically(),
        exit = fadeOut() + slideOutVertically(),
        modifier =
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = if (areBarsVisible) 72.dp else 8.dp, end = 8.dp),
    ) {
        Surface(
            onClick = onToggleAutoScroll,
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    Icons.Default.Speed,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    "Tự cuộn ×$autoScrollSpeed",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }

    // Copy mode pill indicator (tap to exit Copy mode quickly)
    AnimatedVisibility(
        visible = copyMode,
        enter = fadeIn() + slideInVertically(),
        exit = fadeOut() + slideOutVertically(),
        modifier =
            Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = if (areBarsVisible) 72.dp else 8.dp, start = 8.dp),
    ) {
        Surface(
            onClick = onToggleCopyMode,
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    "Chế độ Copy • Tắt",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.ReaderFeedbackSnackbars(
    ttsErrorMessage: String?,
    snackbarMessage: String?,
    onClearSnackbar: () -> Unit,
) {
    // TTS error snackbar — auto-dismiss after 5s
    var showTtsError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(ttsErrorMessage) {
        if (ttsErrorMessage != null) {
            showTtsError = ttsErrorMessage
            delay(5000)
            showTtsError = null
        } else {
            showTtsError = null
        }
    }
    AnimatedVisibility(
        visible = showTtsError != null,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
    ) {
        Snackbar(
            modifier = Modifier.padding(16.dp),
            shape = RoundedCornerShape(12.dp),
            action = {
                TextButton(onClick = { showTtsError = null }) {
                    Text("Đóng", color = MaterialTheme.colorScheme.inversePrimary)
                }
            },
        ) {
            Text(showTtsError ?: "")
        }
    }

    // Global feedback snackbar (sendToGlobal, etc.) — auto-dismiss after 3s
    LaunchedEffect(snackbarMessage) {
        if (snackbarMessage != null) {
            delay(3000)
            onClearSnackbar()
        }
    }
    AnimatedVisibility(
        visible = snackbarMessage != null,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
    ) {
        Snackbar(
            modifier = Modifier.padding(16.dp),
            shape = RoundedCornerShape(12.dp),
            action = {
                TextButton(onClick = onClearSnackbar) {
                    Text("Đóng", color = MaterialTheme.colorScheme.inversePrimary)
                }
            },
        ) {
            Text(snackbarMessage ?: "")
        }
    }
}

@Composable
internal fun ReaderDialogsHost(
    state: ReaderViewModel.ReaderState,
    onChapterClick: (Chapter) -> Unit,
    onDismissChapterList: () -> Unit,
    onDismissPokemonDialog: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onSwitchToVieNeu: () -> Unit,
    onDismissOfflineVoiceDialog: () -> Unit,
) {
    ChapterListPanel(
        visible = state.showChapterList,
        chapters = state.chapterList,
        currentChapterNumber = state.currentChapterNumber,
        readerTheme = state.readerTheme,
        onChapterClick = onChapterClick,
        onDismiss = onDismissChapterList,
    )

    state.selectedPokemon?.let { selection ->
        PokemonLookupDialog(
            selection = selection,
            onDismiss = onDismissPokemonDialog,
        )
    }

    if (state.isOfflineVoiceDialogVisible) {
        OfflineTtsVoiceDialog(
            canSwitchToVieNeu = state.canSwitchToVieNeu,
            onOpenTtsSettings = onOpenTtsSettings,
            onSwitchToVieNeu = onSwitchToVieNeu,
            onDismiss = onDismissOfflineVoiceDialog,
        )
    }
}

internal fun openSystemTtsSettings(activity: Activity?) {
    activity ?: return
    val intent = Intent("com.android.settings.TTS_SETTINGS")
    try {
        activity.startActivity(intent)
    } catch (e: Exception) {
        Timber.tag("ReaderScreen").w(e, "Failed to open TTS settings, falling back to accessibility")
        try {
            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (fallbackError: Exception) {
            Timber.tag("ReaderScreen").w(fallbackError, "Failed to open accessibility settings")
        }
    }
}
