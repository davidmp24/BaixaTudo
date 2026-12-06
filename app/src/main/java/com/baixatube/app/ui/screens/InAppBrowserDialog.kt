package com.baixatube.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
    QuickNetworkLink("X", "https://x.com/")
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
    var currentUrl by remember { mutableStateOf(initialUrl.ifBlank { "https://www.instagram.com/" }) }
    var pageTitle by remember { mutableStateOf("Navegador BaixaTube") }
    var pageThumb by remember { mutableStateOf("") }
    var loadProgress by remember { mutableIntStateOf(0) }
    var sniffedMediaUrl by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val startUrl = remember(initialUrl) {
        initialUrl.trim().ifBlank { "https://www.instagram.com/" }
    }

    Dialog(
        onDismissRequest = {
            onSyncCookies()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.97f)
                .fillMaxHeight(0.92f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Barra superior de navegação
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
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
                            style = MaterialTheme.typography.titleSmall,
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

                // Atalhos rápidos para login/navegação nas redes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QUICK_NETWORKS.forEach { net ->
                        AssistChip(
                            onClick = {
                                sniffedMediaUrl = null
                                currentUrl = net.url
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

                // WebView real com CookieManager persistente + Sniffer de Mídia
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.userAgentString = userAgent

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
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (isSniffableNetworkVideoUrl(reqUrl)) {
                                        view?.post {
                                            // Prefere MP4 completo sobre M3U8 quando já encontrado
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

                // Barra inferior de ações (Sniffer + Extração via página autenticada)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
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
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentTeal,
                                contentColor = Color.Black
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Vídeo detectado • Baixar Agora",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        Text(
                            text = "Faça login na rede social ou dê play no vídeo para capturar automaticamente.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            onSyncCookies()
                            webViewRef?.evaluateJavascript(DOM_SNIFFER_JS, null)
                            onExtractCurrentPage(currentUrl)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Extrair link desta página (com cookies)")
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

    // Ignora assets estáticos comuns e trackers
    if (lower.endsWith(".js") || lower.endsWith(".css") || lower.endsWith(".png") ||
        lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") ||
        lower.endsWith(".svg") || lower.endsWith(".woff2") || lower.contains("doubleclick") ||
        lower.contains("googlesyndication")
    ) {
        return false
    }

    // Ignora segmentos DASH/range parciais do Instagram/Facebook que quebram download único
    if (lower.contains("bytestart=") || lower.contains("byteend=") || lower.contains("init.mp4")) {
        return false
    }

    // Não intercepta googlevideo DASH separado do YouTube (yt-dlp + cookies é melhor para YouTube)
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
