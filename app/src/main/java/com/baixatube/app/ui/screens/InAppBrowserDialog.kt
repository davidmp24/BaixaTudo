package com.baixatube.app.ui.screens

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.baixatube.app.ui.theme.AccentTeal
import com.baixatube.app.ui.theme.SecondaryAmber

data class SniffedMedia(
    val mediaUrl: String,
    val pageUrl: String,
    val title: String,
    val thumbnailUrl: String
)

private data class QuickNetworkLink(val label: String, val url: String)

private val QUICK_NETWORKS = listOf(
    QuickNetworkLink("Instagram", "https://www.instagram.com/"),
    QuickNetworkLink("TikTok", "https://www.tiktok.com/"),
    QuickNetworkLink("Facebook", "https://m.facebook.com/"),
    QuickNetworkLink("YouTube", "https://m.youtube.com/"),
    QuickNetworkLink("X", "https://x.com/i/flow/login")
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppBrowserDialog(
    initialUrl: String,
    userAgent: String,
    onSyncCookies: () -> Unit,
    onDownloadSniffedMedia: (SniffedMedia) -> Unit,
    onExtractCurrentPage: (pageUrl: String) -> Unit,
    onDismiss: () -> Unit
) {
    val startUrl = remember(initialUrl) {
        initialUrl.trim().ifBlank { "https://www.instagram.com/" }
    }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("Navegador BaixaTube") }
    var pageThumb by remember { mutableStateOf("") }
    var loadProgress by remember { mutableIntStateOf(0) }
    var sniffedMediaUrl by remember { mutableStateOf<String?>(null) }
    var showNetworkShortcuts by remember { mutableStateOf(initialUrl.isBlank()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            onSyncCookies()
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = {
            onSyncCookies()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Barra superior compacta para maximizar área útil do site e campos de login
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    val wv = webViewRef
                                    if (wv != null && wv.canGoBack()) {
                                        wv.goBack()
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Voltar",
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pageTitle.ifBlank { "Navegador BaixaTube" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = currentUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(
                                onClick = { showNetworkShortcuts = !showNetworkShortcuts },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Apps,
                                    contentDescription = "Atalhos de redes",
                                    tint = if (showNetworkShortcuts) AccentTeal else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            IconButton(
                                onClick = { webViewRef?.reload() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Recarregar",
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    onSyncCookies()
                                    onDismiss()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Fechar",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        if (showNetworkShortcuts) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                QUICK_NETWORKS.forEach { net ->
                                    AssistChip(
                                        onClick = {
                                            sniffedMediaUrl = null
                                            currentUrl = net.url
                                            showNetworkShortcuts = false
                                            webViewRef?.loadUrl(net.url)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        label = {
                                            Text(
                                                text = net.label,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = SecondaryAmber
                    )
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }

                // WebView responsivo em tela cheia com viewport real + Sniffer de Mídia
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isFocusable = true
                            isFocusableInTouchMode = true

                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                textZoom = 100
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                javaScriptCanOpenWindowsAutomatically = true
                                setSupportMultipleWindows(false)
                                mediaPlaybackRequiresUserGesture = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                userAgentString = userAgent
                            }

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onMediaFound(videoUrl: String?, thumbUrl: String?, title: String?) {
                                        post {
                                            if (!thumbUrl.isNullOrBlank() && thumbUrl.startsWith("http")) {
                                                pageThumb = thumbUrl
                                            }
                                            if (!title.isNullOrBlank()) {
                                                pageTitle = title.take(80)
                                            }
                                            if (!videoUrl.isNullOrBlank() && isPlayableMediaUrl(videoUrl)) {
                                                sniffedMediaUrl = videoUrl
                                            }
                                        }
                                    }
                                },
                                "BaixaTubeSniffer"
                            )

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) {
                                        pageTitle = title.take(80)
                                    }
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val target = request?.url?.toString().orEmpty()
                                    // Mantém HTTP/HTTPS dentro do WebView e bloqueia deep-links (intent://, twitter://, etc.)
                                    return !(target.startsWith("http://", ignoreCase = true) ||
                                        target.startsWith("https://", ignoreCase = true))
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (isSniffableNetworkVideoUrl(reqUrl)) {
                                        view?.post {
                                            val current = sniffedMediaUrl
                                            val isNewMp4 = reqUrl.contains(".mp4", ignoreCase = true)
                                            val isCurrentMp4 = current?.contains(".mp4", ignoreCase = true) == true
                                            if (current == null || (isNewMp4 && !isCurrentMp4)) {
                                                sniffedMediaUrl = reqUrl
                                            }
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                    }
                                    onSyncCookies()
                                    view?.evaluateJavascript(DOM_SNIFFER_JS, null)
                                }

                                override fun onLoadResource(view: WebView?, url: String?) {
                                    super.onLoadResource(view, url)
                                    if (!url.isNullOrBlank() && isSniffableNetworkVideoUrl(url)) {
                                        view?.post {
                                            val current = sniffedMediaUrl
                                            val isNewMp4 = url.contains(".mp4", ignoreCase = true)
                                            val isCurrentMp4 = current?.contains(".mp4", ignoreCase = true) == true
                                            if (current == null || (isNewMp4 && !isCurrentMp4)) {
                                                sniffedMediaUrl = url
                                            }
                                        }
                                    }
                                }
                            }

                            loadUrl(startUrl)
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

                // Barra inferior compacta para não espremer os campos de login quando o teclado abre
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val detected = sniffedMediaUrl
                        if (detected != null) {
                            Button(
                                onClick = {
                                    onSyncCookies()
                                    onDownloadSniffedMedia(
                                        SniffedMedia(
                                            mediaUrl = detected,
                                            pageUrl = currentUrl,
                                            title = pageTitle.ifBlank { "Vídeo do Navegador" },
                                            thumbnailUrl = pageThumb
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1.3f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentTeal,
                                    contentColor = Color.Black
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Baixar Vídeo",
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onSyncCookies()
                                webViewRef?.evaluateJavascript(DOM_SNIFFER_JS, null)
                                onExtractCurrentPage(currentUrl)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (detected != null) "Usar Link" else "Extrair esta página",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun isPlayableMediaUrl(url: String): Boolean {
    if (!url.startsWith("http", ignoreCase = true)) return false
    if (url.startsWith("blob:", ignoreCase = true)) return false
    return true
}

private fun isSniffableNetworkVideoUrl(url: String): Boolean {
    if (!url.startsWith("http", ignoreCase = true)) return false
    val lower = url.lowercase()

    if (lower.endsWith(".js") || lower.endsWith(".css") || lower.endsWith(".png") ||
        lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") ||
        lower.endsWith(".svg") || lower.endsWith(".woff2") || lower.contains("doubleclick") ||
        lower.contains("googlesyndication")
    ) {
        return false
    }

    if (lower.contains("bytestart=") || lower.contains("byteend=") || lower.contains("init.mp4")) {
        return false
    }

    if (lower.contains("googlevideo.com")) {
        return false
    }

    val isVideoExt = lower.contains(".mp4") || lower.contains(".m3u8")
    val isKnownVideoCdn = (lower.contains("cdninstagram.com") && lower.contains(".mp4")) ||
        (lower.contains("fbcdn.net") && lower.contains(".mp4")) ||
        (lower.contains("tiktokcdn") && (lower.contains("video") || lower.contains("mime_type=video"))) ||
        (lower.contains("video.twimg.com") && (lower.contains(".mp4") || lower.contains(".m3u8")))

    return isVideoExt || isKnownVideoCdn
}

private val DOM_SNIFFER_JS = """
    (function() {
        try {
            var thumb = '';
            var ogImg = document.querySelector('meta[property="og:image"]');
            if (ogImg && ogImg.content) thumb = ogImg.content;
            var title = document.title || '';
            var videoUrl = '';
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
                var src = videos[i].currentSrc || videos[i].src || '';
                if (src && src.indexOf('http') === 0 && src.indexOf('blob:') !== 0) {
                    videoUrl = src;
                    break;
                }
                var sources = videos[i].querySelectorAll('source');
                for (var j = 0; j < sources.length; j++) {
                    var s = sources[j].src || '';
                    if (s && s.indexOf('http') === 0 && s.indexOf('blob:') !== 0) {
                        videoUrl = s;
                        break;
                    }
                }
                if (videoUrl) break;
            }
            if (!videoUrl) {
                var ogVid = document.querySelector('meta[property="og:video"], meta[property="og:video:secure_url"]');
                if (ogVid && ogVid.content && ogVid.content.indexOf('http') === 0) {
                    videoUrl = ogVid.content;
                }
            }
            if (window.BaixaTubeSniffer) {
                window.BaixaTubeSniffer.onMediaFound(videoUrl, thumb, title);
            }
        } catch (e) {}
    })();
""".trimIndent()
