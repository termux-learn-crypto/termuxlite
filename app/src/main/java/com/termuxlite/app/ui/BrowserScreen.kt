package com.termuxlite.app.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DesktopMac
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termuxlite.app.viewmodel.AppDestination
import com.termuxlite.app.viewmodel.TerminalViewModel

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(viewModel: TerminalViewModel) {
    val theme by viewModel.theme.collectAsState()
    val initialUrl by viewModel.browserUrl.collectAsState()
    var urlText by remember(initialUrl) { mutableStateOf(initialUrl) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var desktopMode by remember { mutableStateOf(false) }
    val context = LocalContext.current

    fun isAllowedBrowserUrl(uri: android.net.Uri?): Boolean {
        val scheme = (uri?.scheme ?: "").lowercase()
        return scheme == "http" || scheme == "https"
    }

    fun normalizeBrowserUrl(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val candidate = when {
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            "://" in trimmed -> trimmed // keep explicit scheme so it can be rejected safely
            else -> "http://$trimmed"
        }
        val uri = runCatching { android.net.Uri.parse(candidate) }.getOrNull() ?: return null
        return if (isAllowedBrowserUrl(uri)) uri.toString() else null
    }

    fun load(url: String) {
        val normalized = normalizeBrowserUrl(url) ?: return
        urlText = normalized
        viewModel.setBrowserUrl(normalized)
        webView?.loadUrl(normalized)
    }

    BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            viewModel.navigate(AppDestination.TERMINAL)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                destroy()
            }
            webView = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().background(theme.surface).padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.navigate(AppDestination.TERMINAL) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = theme.foreground)
            }
            IconButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Web back", tint = theme.foreground)
            }
            IconButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Web forward", tint = theme.foreground)
            }
            IconButton(onClick = { webView?.reload() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Reload", tint = theme.foreground)
            }
            BasicTextField(
                value = urlText,
                onValueChange = { urlText = it },
                singleLine = true,
                textStyle = TextStyle(color = theme.foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                cursorBrush = SolidColor(theme.accent),
                modifier = Modifier.weight(1f).background(theme.background, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
            )
            TextButton(onClick = { load(urlText) }) { Text("Go", color = theme.accent) }
            IconButton(onClick = {
                webView?.let { wv ->
                    desktopMode = !desktopMode
                    wv.settings.useWideViewPort = desktopMode
                    wv.settings.loadWithOverviewMode = desktopMode
                    if (desktopMode) {
                        wv.settings.userAgentString = wv.settings.userAgentString.replace("Mobile", "").replace("Android", "X11; Linux x86_64")
                    }
                    wv.reload()
                }
            }) {
                Icon(Icons.Default.DesktopMac, contentDescription = "Desktop mode", tint = if (desktopMode) theme.accent else theme.foreground)
            }
            IconButton(onClick = {
                runCatching {
                    val safe = normalizeBrowserUrl(urlText) ?: return@runCatching
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(safe)))
                }
            }) {
                Icon(Icons.Default.OpenInBrowser, contentDescription = "External browser", tint = theme.foreground)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(theme.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("3000", "5173", "8000", "8080").forEach { port ->
                Surface(color = theme.background, shape = RoundedCornerShape(14.dp)) {
                    TextButton(onClick = { load("http://127.0.0.1:$port") }) {
                        Text(":$port", color = theme.accent, fontSize = 11.sp)
                    }
                }
            }
        }

        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    // Harden WebView: no local file/content access, no JS interfaces.
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    @Suppress("DEPRECATION")
                    settings.allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    settings.allowUniversalAccessFromFileURLs = false
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    webViewClient = object : WebViewClient() {
                        private fun isAllowedScheme(url: android.net.Uri?): Boolean {
                            val scheme = (url?.scheme ?: "").lowercase()
                            return scheme == "http" || scheme == "https"
                        }

                        private fun isBlockedBridgeUrl(url: android.net.Uri?): Boolean {
                            if (url == null) return false
                            val scheme = (url.scheme ?: "").lowercase()
                            if (scheme != "http" && scheme != "https") return false
                            val host = (url.host ?: "").lowercase().trimEnd('.')
                            val port = if (url.port != -1) url.port else if (scheme == "https") 443 else 80
                            val local = host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
                            return local && port == 8765
                        }

                        private fun shouldBlockNavigation(url: android.net.Uri?): Boolean {
                            if (url == null) return true
                            if (!isAllowedScheme(url)) return true // reject javascript:, file:, content:, data:, intent:, etc.
                            if (isBlockedBridgeUrl(url)) return true
                            return false
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                            return shouldBlockNavigation(request?.url)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                            return shouldBlockNavigation(url?.let { android.net.Uri.parse(it) })
                        }

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?
                        ): android.webkit.WebResourceResponse? {
                            val url = request?.url
                            if (isBlockedBridgeUrl(url)) {
                                val body = "Forbidden".toByteArray(Charsets.UTF_8)
                                return android.webkit.WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    403,
                                    "Forbidden",
                                    mapOf("Cache-Control" to "no-store"),
                                    java.io.ByteArrayInputStream(body)
                                )
                            }
                            // Block unsafe-scheme subresource requests (e.g. file/content/javascript/data).
                            if (url != null && !isAllowedScheme(url)) {
                                val body = ByteArray(0)
                                return android.webkit.WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    403,
                                    "Forbidden",
                                    mapOf("Cache-Control" to "no-store"),
                                    java.io.ByteArrayInputStream(body)
                                )
                            }
                            return super.shouldInterceptRequest(view, request)
                        }
                    }
                    webChromeClient = WebChromeClient()
                    loadUrl(initialUrl)
                    webView = this
                }
            },
            update = { webView = it },
            onRelease = { wv ->
                wv.stopLoading()
                wv.destroy()
                if (webView === wv) webView = null
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
