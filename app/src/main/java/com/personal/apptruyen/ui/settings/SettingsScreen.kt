package com.personal.apptruyen.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateToStats: () -> Unit = {},
    onNavigateToSourceLogin: (String) -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val backupState by viewModel.backupState.collectAsStateWithLifecycle()
    val backupProgressText by viewModel.backupProgressText.collectAsStateWithLifecycle()
    val crashLogs by viewModel.crashLogs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var showImportConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var pendingImportUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val exportLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/zip"),
        ) { uri ->
            uri?.let { viewModel.exportBackup(it, context) }
        }

    val importLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            uri?.let {
                pendingImportUriString = it.toString()
                showImportConfirmDialog = true
            }
        }

    LaunchedEffect(backupState) {
        when (val s = backupState) {
            is BackupState.Success -> {
                snackbarHostState.showSnackbar(s.message)
                viewModel.resetBackupState()
            }
            is BackupState.Error -> {
                snackbarHostState.showSnackbar(s.message)
                viewModel.resetBackupState()
            }
            else -> {}
        }
    }

    if (showImportConfirmDialog) {
        BackupImportConfirmDialog(
            onConfirm = {
                showImportConfirmDialog = false
                pendingImportUriString?.toUri()?.let { viewModel.importBackup(it, context) }
                pendingImportUriString = null
            },
            onDismiss = {
                showImportConfirmDialog = false
                pendingImportUriString = null
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Cài Đặt",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            "Tùy chỉnh trải nghiệm đọc ⚙️",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AppearanceSettingsSection(
                    appThemeMode = state.appThemeMode,
                    dynamicColor = state.dynamicColor,
                    onModeChange = viewModel::setAppThemeMode,
                    onDynamicColorChange = viewModel::setDynamicColor,
                )
            }

            item {
                ReadingDefaultsSettingsSection(
                    state = state,
                    onFontFamilyChange = viewModel::setFontFamily,
                    onFontSizeChange = viewModel::setFontSize,
                    onLineSpacingChange = viewModel::setLineSpacing,
                    onAutoFormatChange = viewModel::setAutoFormat,
                    onAutoScrollSpeedChange = viewModel::setAutoScrollSpeed,
                    onThemeChange = viewModel::setTheme,
                    onPokemonLookupChange = viewModel::setPokemonLookupEnabled,
                )
            }

            item {
                TextReplacementSettingsSection(
                    state = state,
                    onToggleEnabled = viewModel::setTextReplacement,
                    onAdd = { from, to, caseSensitive ->
                        viewModel.addCustomReplacement(from, to, caseSensitive)
                    },
                    onUpdate = { index, expected, from, to, caseSensitive ->
                        viewModel.updateCustomReplacement(
                            index = index,
                            from = from,
                            to = to,
                            caseSensitive = caseSensitive,
                            expected = expected,
                        )
                    },
                    onRemove = { index, expected ->
                        viewModel.removeCustomReplacement(index, expected)
                    },
                )
            }

            item {
                SourceManagementSettingsSection(
                    enabledSources = state.enabledSources,
                    onSelectSource = viewModel::selectSource,
                )
            }

            item {
                SourceAccountSettingsSection(
                    isWikidichLoggedIn = state.isWikidichLoggedIn,
                    onNavigateToSourceLogin = onNavigateToSourceLogin,
                )
            }

            item {
                PrefetchSettingsSection(
                    prefetchChapters = state.prefetchChapters,
                    onSelectPrefetch = viewModel::setPrefetchChapters,
                )
            }

            item {
                ReadingStatsEntryCard(onClick = onNavigateToStats)
            }

            item {
                TtsSettingsSection(
                    state = state,
                    ttsState = ttsState,
                    onSelectEngineMode = viewModel::setTtsEngineMode,
                    onSelectSystemEngine = viewModel::setSystemTtsEngine,
                    onRefreshSystemEngines = viewModel::refreshSystemTtsCatalog,
                    onSelectSystemVoice = viewModel::setTtsVoice,
                    onSelectVieNeuVoice = viewModel::setVieNeuVoice,
                    onSelectCpuThreads = viewModel::setTtsCpuThreads,
                    onStartVieNeuDownload = viewModel::startVieNeuModelDownload,
                    onCancelVieNeuDownload = viewModel::cancelVieNeuModelDownload,
                    onDeleteVieNeuModels = viewModel::deleteVieNeuModels,
                    onSpeedChange = viewModel::setTtsSpeed,
                    onPitchChange = viewModel::setTtsPitch,
                    onToggleSkipAuthorNote = viewModel::setTtsSkipAuthorNoteEnabled,
                    onToggleVolumeDoublePress = viewModel::setTtsVolumeDoublePressEnabled,
                )
            }

            item {
                BackupRestoreSettingsSection(
                    backupState = backupState,
                    backupProgressText = backupProgressText,
                    onExportClick = {
                        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                        val date = dateFormat.format(Date())
                        exportLauncher.launch("apptruyen_backup_$date.zip")
                    },
                    onImportClick = {
                        importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                )
            }

            item {
                CrashLogsSettingsSection(
                    crashLogs = crashLogs,
                    onLoadCrashLogs = { viewModel.loadCrashLogs(context) },
                    onClearCrashLogs = { viewModel.clearCrashLogs(context) },
                    onCopiedToClipboard = {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Đã sao chép nhật ký lỗi")
                        }
                    },
                )
            }

            item {
                SettingsAboutCard()
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
