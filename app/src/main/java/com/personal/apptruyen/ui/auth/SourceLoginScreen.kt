package com.personal.apptruyen.ui.auth

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.apptruyen.data.remote.WebViewContentLoader
import timber.log.Timber

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceLoginScreen(
    viewModel: SourceLoginViewModel,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val webViewBundle = rememberSaveable { Bundle() }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var webLoadProgress by remember { mutableIntStateOf(0) }
    var webErrorMessage by remember { mutableStateOf<String?>(null) }
    var showLogoutConfirmDialog by remember { mutableStateOf(false) }
    val isLoadingState by rememberUpdatedState(uiState.isLoading)

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        uiState.config?.sourceName?.let { "Đăng nhập $it" } ?: "Đăng nhập nguồn truyện",
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                        )
                    }
                },
                actions = {
                    if (uiState.config != null) {
                        IconButton(
                            onClick = {
                                webErrorMessage = null
                                webViewRef?.reload()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Làm mới",
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.onShowPasteDialog() },
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = "Dán Cookie PC",
                        )
                    }
                    if (uiState.isLoggedIn) {
                        IconButton(
                            onClick = { showLogoutConfirmDialog = true },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Đăng xuất",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            if (uiState.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (webLoadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { webLoadProgress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            uiState.config?.loginInstructions?.let { instructions ->
                if (instructions.isNotBlank()) {
                    Card(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = instructions,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            val config = uiState.config
            if (config != null) {
                Box(modifier = Modifier.weight(1f)) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewRef = this
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.userAgentString =
                                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

                                webChromeClient =
                                    object : WebChromeClient() {
                                        override fun onProgressChanged(
                                            view: WebView?,
                                            newProgress: Int,
                                        ) {
                                            webLoadProgress = newProgress
                                        }
                                    }

                                webViewClient =
                                    object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): Boolean {
                                            val uri = request?.url ?: return false
                                            val scheme = uri.scheme?.lowercase() ?: ""
                                            if (scheme != "http" && scheme != "https") return true
                                            val allowed = WebViewContentLoader.isAllowedDomain(uri.host, config.allowlistHosts)
                                            return if (allowed) {
                                                false
                                            } else {
                                                try {
                                                    val intent = Intent(Intent.ACTION_VIEW, uri)
                                                    ctx.startActivity(intent)
                                                } catch (e: Exception) {
                                                    Timber.w(e, "Failed to open external login URL")
                                                }
                                                true
                                            }
                                        }

                                        override fun doUpdateVisitedHistory(
                                            view: WebView?,
                                            url: String?,
                                            isReload: Boolean,
                                        ) {
                                            super.doUpdateVisitedHistory(view, url, isReload)
                                            canGoBack = view?.canGoBack() == true
                                        }

                                        override fun onPageFinished(
                                            view: WebView?,
                                            url: String?,
                                        ) {
                                            super.onPageFinished(view, url)
                                            canGoBack = view?.canGoBack() == true
                                            if (url != null &&
                                                url.startsWith(config.successRedirectPrefix) &&
                                                !url.startsWith(config.loginUrl) &&
                                                !isLoadingState
                                            ) {
                                                viewModel.onLoginDetected()
                                            }
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?,
                                        ) {
                                            super.onReceivedError(view, request, error)
                                            if (request?.isForMainFrame == true) {
                                                webErrorMessage =
                                                    "Không thể tải trang đăng nhập. Vui lòng kiểm tra kết nối mạng hoặc thử dán Cookie."
                                            }
                                        }
                                    }

                                if (!webViewBundle.isEmpty) {
                                    restoreState(webViewBundle)
                                } else {
                                    loadUrl(config.loginUrl, config.customHeaders)
                                }
                            }
                        },
                        onRelease = { webView ->
                            webView.saveState(webViewBundle)
                            webView.stopLoading()
                            webView.destroy()
                            if (webViewRef === webView) {
                                webViewRef = null
                            }
                        },
                    )

                    val currentError = webErrorMessage
                    if (currentError != null) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = currentError,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = { viewModel.onShowPasteDialog() }) {
                                        Text("Dán Cookie")
                                    }
                                    Button(
                                        onClick = {
                                            webErrorMessage = null
                                            webViewRef?.reload()
                                        },
                                    ) {
                                        Text("Thử lại")
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Không tìm thấy cấu hình đăng nhập cho nguồn này.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onNavigateBack) {
                        Text("Quay lại")
                    }
                }
            }
        }

        if (showLogoutConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showLogoutConfirmDialog = false },
                title = {
                    Text("Đăng xuất khỏi ${uiState.config?.sourceName ?: "nguồn truyện"}?")
                },
                text = {
                    Text("Phiên đăng nhập đã lưu trên máy sẽ bị xóa. Bạn có muốn tiếp tục?")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLogoutConfirmDialog = false
                            viewModel.logout()
                        },
                    ) {
                        Text("Đăng xuất", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutConfirmDialog = false }) {
                        Text("Hủy")
                    }
                },
            )
        }

        if (uiState.showPasteDialog && uiState.config != null) {
            PasteCookieDialog(
                sourceName = uiState.config?.sourceName.orEmpty(),
                cookieName = uiState.config?.sessionCookieName.orEmpty(),
                isVerifying = uiState.isVerifyingPaste,
                errorMessage = uiState.pasteErrorMessage,
                onDismiss = { viewModel.onDismissPasteDialog() },
                onConfirm = { cookie -> viewModel.onPasteCookie(cookie) },
            )
        }
    }
}
