package com.baixatube.app.feature.extractor

import android.content.Context
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class MediaMetadata(
    val url: String,
    val title: String,
    val author: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val availableQualities: List<Int>
)

data class InstagramEmbedMedia(
    val videoUrl: String,
    val thumbnailUrl: String,
    val title: String,
    val author: String
)

@Singleton
class ExtractorRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val browserCookieManager: BrowserCookieManager
) {
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private var initialized = false
    private var autoUpdatedThisSession = false

    private val mobileUserAgent: String
        get() = browserCookieManager.mobileUserAgent

    private val desktopUserAgent: String
        get() = browserCookieManager.desktopUserAgent

    fun syncBrowserCookies(): Set<String> = browserCookieManager.syncAllFromWebView()

    fun getConnectedNetworks(): Set<String> = browserCookieManager.getConnectedNetworks()

    fun clearBrowserSessions() = browserCookieManager.clearAllSessions()

    fun getCookieHeaderForUrl(url: String): String? = browserCookieManager.getCookieHeaderForUrl(url)

    fun getBrowserUserAgent(): String = browserCookieManager.mobileUserAgent

    suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (!initialized) {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                Aria2c.getInstance().init(context)
                initialized = true
            }
        }
    }

    fun isYoutubeUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("youtube.com") || lower.contains("youtu.be")
    }

    fun isInstagramUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("instagram.com") || lower.contains("instagr.am")
    }

    fun isXUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("x.com/") ||
            lower.contains("twitter.com/") ||
            lower.contains("mobile.twitter.com/") ||
            lower.contains("t.co/")
    }

    suspend fun normalizeAndResolveUrl(rawUrl: String): String = withContext(Dispatchers.IO) {
        var cleaned = rawUrl.trim()
        if (isInstagramUrl(cleaned)) {
            if (cleaned.contains("/share/")) {
                cleaned = resolveRedirectUrl(cleaned) ?: cleaned
            }
            // Remove parâmetros de rastreamento (?igsh=..., ?utm_source=..., etc.)
            cleaned = cleaned.substringBefore("?")
            if (!cleaned.endsWith("/")) cleaned = "$cleaned/"
        } else if (isXUrl(cleaned)) {
            if (cleaned.lowercase().contains("t.co/")) {
                cleaned = resolveRedirectUrl(cleaned) ?: cleaned
            }
            cleaned = cleaned.substringBefore("?")
        } else if (cleaned.contains("tiktok.com") || cleaned.contains("facebook.com")) {
            cleaned = cleaned.substringBefore("?igsh=").substringBefore("&fbclid=").substringBefore("?fbclid=")
        }
        cleaned
    }

    private fun resolveRedirectUrl(url: String): String? {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", mobileUserAgent)
            }
            conn.connect()
            val finalUrl = conn.url?.toString()
            conn.disconnect()
            finalUrl
        }.getOrNull()
    }

    fun applyExtractorOptions(request: YoutubeDLRequest, url: String) {
        request.addOption("--no-update")
        request.addOption("--force-ipv4")
        request.addOption("--no-playlist")
        request.addOption("--retries", "5")
        request.addOption("--fragment-retries", "5")
        if (isYoutubeUrl(url)) {
            // Contorna bloqueio SABR/403 do cliente web padrão do YouTube
            request.addOption("--extractor-args", "youtube:player_client=android,ios,tv,web")
        }
        if (isInstagramUrl(url)) {
            request.addOption("--user-agent", desktopUserAgent)
            request.addOption("--add-header", "Accept-Language:pt-BR,pt;q=0.9,en-US;q=0.8")
        }
        // Injeta cookies unificados do Navegador Interno (Instagram, Facebook, TikTok, X, YouTube)
        browserCookieManager.getCookiesFile()?.let { cookieFile ->
            request.addOption("--cookies", cookieFile.absolutePath)
        }
    }

    private fun extractInstagramShortcode(url: String): String? {
        val patterns = listOf(
            Regex("instagram\\.com/(?:[^/?#]+/)?(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)"),
            Regex("instagr\\.am/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)")
        )
        return patterns.firstNotNullOfOrNull { it.find(url)?.groupValues?.get(1) }
    }

    suspend fun fetchInstagramEmbedFallback(url: String): InstagramEmbedMedia? = withContext(Dispatchers.IO) {
        val shortcode = extractInstagramShortcode(url) ?: return@withContext null

        // Camada 1: Instagram GraphQL API (suporta Reels e Posts públicos/autenticados)
        fetchInstagramViaGraphQL(shortcode)?.let { return@withContext it }

        // Camada 2: HTML Embed (/p/ e /reel/) com suporte a JSON normal e escapado
        fetchInstagramViaEmbedHtml(shortcode)?.let { return@withContext it }

        null
    }

    private fun fetchInstagramViaGraphQL(shortcode: String): InstagramEmbedMedia? {
        val docIds = listOf("10015901848480474", "8845758582119845")
        val cookieHeader = browserCookieManager.getCookieHeaderForUrl("https://www.instagram.com")
        val csrfToken = browserCookieManager.getCsrfTokenForInstagram()

        for (docId in docIds) {
            val result = runCatching {
                val variablesJson = "{\"shortcode\":\"$shortcode\"}"
                val lsdToken = "AVqbxe3J_YA"
                val formBody = buildString {
                    append("av=0")
                    append("&lsd=").append(URLEncoder.encode(lsdToken, "UTF-8"))
                    append("&fb_api_caller_class=RelayModern")
                    append("&fb_api_req_friendly_name=PolarisPostActionLoadPostQueryQuery")
                    append("&variables=").append(URLEncoder.encode(variablesJson, "UTF-8"))
                    append("&server_timestamps=true")
                    append("&doc_id=").append(docId)
                }

                val conn = (URL("https://www.instagram.com/api/graphql").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 12000
                    setRequestProperty("User-Agent", desktopUserAgent)
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en-US;q=0.8")
                    setRequestProperty("X-IG-App-ID", "936619743392459")
                    setRequestProperty("X-FB-LSD", lsdToken)
                    setRequestProperty("X-ASBD-ID", "129477")
                    setRequestProperty("Sec-Fetch-Site", "same-origin")
                    setRequestProperty("Origin", "https://www.instagram.com")
                    setRequestProperty("Referer", "https://www.instagram.com/p/$shortcode/")
                    if (!csrfToken.isNullOrBlank()) {
                        setRequestProperty("X-CSRFToken", csrfToken)
                    }
                    if (!cookieHeader.isNullOrBlank()) {
                        setRequestProperty("Cookie", cookieHeader)
                    }
                }

                conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val body = if (code in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    conn.disconnect()
                    return@runCatching null
                }
                conn.disconnect()

                val root = JSONObject(body)
                val data = root.optJSONObject("data") ?: return@runCatching null
                val media = data.optJSONObject("xdt_shortcode_media")
                    ?: data.optJSONObject("shortcode_media")
                    ?: return@runCatching null

                var videoUrl = media.optString("video_url", "").takeIf { it.startsWith("http") }
                if (videoUrl == null) {
                    val versions = media.optJSONArray("video_versions")
                    if (versions != null && versions.length() > 0) {
                        videoUrl = versions.optJSONObject(0)?.optString("url", "")
                            ?.takeIf { it.startsWith("http") }
                    }
                }
                if (videoUrl == null) {
                    val edges = media.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
                    if (edges != null) {
                        for (i in 0 until edges.length()) {
                            val node = edges.optJSONObject(i)?.optJSONObject("node")
                            val candidate = node?.optString("video_url", "")
                            if (!candidate.isNullOrBlank() && candidate.startsWith("http")) {
                                videoUrl = candidate
                                break
                            }
                        }
                    }
                }
                if (videoUrl == null) return@runCatching null

                val thumbUrl = media.optString("display_url", "")
                    .ifBlank { media.optString("thumbnail_src", "") }
                val author = media.optJSONObject("owner")?.optString("username", "")
                    ?.ifBlank { "Instagram" } ?: "Instagram"
                val caption = media.optJSONObject("edge_media_to_caption")
                    ?.optJSONArray("edges")
                    ?.optJSONObject(0)
                    ?.optJSONObject("node")
                    ?.optString("text", "")
                    ?.lineSequence()
                    ?.firstOrNull()
                    ?.trim()
                    ?.take(70)
                    ?.ifBlank { null }

                InstagramEmbedMedia(
                    videoUrl = videoUrl,
                    thumbnailUrl = thumbUrl,
                    title = caption ?: "Instagram ($shortcode)",
                    author = author
                )
            }.getOrNull()

            if (result != null) return result
        }
        return null
    }

    private fun fetchInstagramViaEmbedHtml(shortcode: String): InstagramEmbedMedia? {
        val embedUrls = listOf(
            "https://www.instagram.com/p/$shortcode/embed/captioned/",
            "https://www.instagram.com/reel/$shortcode/embed/"
        )
        val cookieHeader = browserCookieManager.getCookieHeaderForUrl("https://www.instagram.com")

        for (embedUrl in embedUrls) {
            val result = runCatching {
                val conn = (URL(embedUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("User-Agent", mobileUserAgent)
                    setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en-US;q=0.8")
                    if (!cookieHeader.isNullOrBlank()) {
                        setRequestProperty("Cookie", cookieHeader)
                    }
                }
                val html = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val videoRaw = Regex("""\\?"video_url\\?"\s*:\s*\\?"([^"\\]+(?:\\.[^"\\]*)*)\\?"""").find(html)?.groupValues?.get(1)
                    ?: Regex("""\\?"contentUrl\\?"\s*:\s*\\?"([^"\\]+(?:\\.[^"\\]*)*)\\?"""").find(html)?.groupValues?.get(1)
                    ?: Regex("""<video[^>]+src="([^"]+)"""").find(html)?.groupValues?.get(1)
                    ?: return@runCatching null

                val videoUrl = unescapeJsonUrl(videoRaw)
                if (!videoUrl.startsWith("http")) return@runCatching null

                val thumbRaw = Regex("""\\?"display_url\\?"\s*:\s*\\?"([^"\\]+(?:\\.[^"\\]*)*)\\?"""").find(html)?.groupValues?.get(1)
                    ?: Regex("""\\?"thumbnail_src\\?"\s*:\s*\\?"([^"\\]+(?:\\.[^"\\]*)*)\\?"""").find(html)?.groupValues?.get(1)
                    ?: Regex("""<img[^>]+class="EmbeddedMediaImage"[^>]+src="([^"]+)"""").find(html)?.groupValues?.get(1)
                    ?: ""

                val authorRaw = Regex("""\\?"username\\?"\s*:\s*\\?"([^"\\]+)\\?"""").find(html)?.groupValues?.get(1)
                    ?: "Instagram"

                InstagramEmbedMedia(
                    videoUrl = videoUrl,
                    thumbnailUrl = if (thumbRaw.isNotBlank()) unescapeJsonUrl(thumbRaw) else "",
                    title = "Instagram ($shortcode)",
                    author = authorRaw
                )
            }.getOrNull()

            if (result != null) return result
        }
        return null
    }

    private fun unescapeJsonUrl(raw: String): String {
        return raw
            .replace("\\\\/", "/")
            .replace("\\/", "/")
            .replace("\\\\u0026", "&")
            .replace("\\u0026", "&")
            .replace("&amp;", "&")
            .replace("\\\"", "\"")
    }

    private fun extractXTweetId(url: String): String? {
        return Regex("(?:x\\.com|twitter\\.com)/(?:[^/?#]+/)?status(?:es)?/(\\d+)", RegexOption.IGNORE_CASE)
            .find(url)
            ?.groupValues
            ?.get(1)
    }

    /**
     * Extrai vídeo público do X.com / Twitter SEM necessidade de login ou cookies,
     * usando 3 APIs públicas em cascata: FxTwitter -> VxTwitter -> Twitter Syndication.
     */
    suspend fun fetchXFallback(url: String): InstagramEmbedMedia? = withContext(Dispatchers.IO) {
        val tweetId = extractXTweetId(url) ?: return@withContext null

        // Camada 1: FxTwitter public API (retorna MP4 direto de video.twimg.com)
        fetchXViaFxTwitter(tweetId)?.let { return@withContext it }

        // Camada 2: VxTwitter public API
        fetchXViaVxTwitter(tweetId)?.let { return@withContext it }

        // Camada 3: Twitter Syndication API oficial (usada em embeds públicos)
        fetchXViaSyndication(tweetId)?.let { return@withContext it }

        null
    }

    private fun fetchXViaFxTwitter(tweetId: String): InstagramEmbedMedia? {
        return runCatching {
            val conn = (URL("https://api.fxtwitter.com/status/$tweetId").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10000
                readTimeout = 12000
                setRequestProperty("User-Agent", "BaixaTube/1.0")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@runCatching null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val root = JSONObject(body)
            val tweet = root.optJSONObject("tweet") ?: return@runCatching null
            val media = tweet.optJSONObject("media") ?: return@runCatching null
            val videos = media.optJSONArray("videos") ?: return@runCatching null
            if (videos.length() == 0) return@runCatching null

            val firstVideo = videos.optJSONObject(0) ?: return@runCatching null
            val videoUrl = firstVideo.optString("url", "").takeIf { it.startsWith("http") }
                ?: return@runCatching null
            val thumbUrl = firstVideo.optString("thumbnail_url", "")
            val author = tweet.optJSONObject("author")?.optString("screen_name", "")
                ?.ifBlank { "X" } ?: "X"
            val text = tweet.optString("text", "")
                .lineSequence()
                .firstOrNull()
                ?.trim()
                ?.take(70)
                ?.ifBlank { null }

            InstagramEmbedMedia(
                videoUrl = videoUrl,
                thumbnailUrl = thumbUrl,
                title = text ?: "Vídeo X ($tweetId)",
                author = "@$author"
            )
        }.getOrNull()
    }

    private fun fetchXViaVxTwitter(tweetId: String): InstagramEmbedMedia? {
        return runCatching {
            val conn = (URL("https://api.vxtwitter.com/Twitter/status/$tweetId").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10000
                readTimeout = 12000
                setRequestProperty("User-Agent", "BaixaTube/1.0")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@runCatching null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val root = JSONObject(body)
            val mediaArr = root.optJSONArray("media_extended") ?: return@runCatching null
            var videoUrl: String? = null
            var thumbUrl = ""
            for (i in 0 until mediaArr.length()) {
                val item = mediaArr.optJSONObject(i) ?: continue
                val type = item.optString("type", "")
                if (type == "video" || type == "gif") {
                    val candidate = item.optString("url", "")
                    if (candidate.startsWith("http")) {
                        videoUrl = candidate
                        thumbUrl = item.optString("thumbnail_url", "")
                        break
                    }
                }
            }
            if (videoUrl == null) return@runCatching null

            val author = root.optString("user_screen_name", "").ifBlank { "X" }
            val text = root.optString("text", "")
                .lineSequence()
                .firstOrNull()
                ?.trim()
                ?.take(70)
                ?.ifBlank { null }

            InstagramEmbedMedia(
                videoUrl = videoUrl,
                thumbnailUrl = thumbUrl,
                title = text ?: "Vídeo X ($tweetId)",
                author = "@$author"
            )
        }.getOrNull()
    }

    private fun fetchXViaSyndication(tweetId: String): InstagramEmbedMedia? {
        return runCatching {
            val endpoint = "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&lang=pt&token=a"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10000
                readTimeout = 12000
                setRequestProperty("User-Agent", desktopUserAgent)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@runCatching null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val root = JSONObject(body)
            val videoObj = root.optJSONObject("video") ?: return@runCatching null
            val variants = videoObj.optJSONArray("variants") ?: return@runCatching null
            var bestMp4Url: String? = null
            for (i in 0 until variants.length()) {
                val v = variants.optJSONObject(i) ?: continue
                val type = v.optString("type", "")
                val src = v.optString("src", "")
                if (type.contains("mp4", ignoreCase = true) && src.startsWith("http")) {
                    bestMp4Url = src
                }
            }
            if (bestMp4Url == null) return@runCatching null

            val thumbUrl = videoObj.optString("poster", "")
            val author = root.optJSONObject("user")?.optString("screen_name", "")
                ?.ifBlank { "X" } ?: "X"
            val text = root.optString("text", "")
                .lineSequence()
                .firstOrNull()
                ?.trim()
                ?.take(70)
                ?.ifBlank { null }

            InstagramEmbedMedia(
                videoUrl = bestMp4Url,
                thumbnailUrl = thumbUrl,
                title = text ?: "Vídeo X ($tweetId)",
                author = "@$author"
            )
        }.getOrNull()
    }

    suspend fun tryAutoUpdateOnce(): Boolean = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            if (autoUpdatedThisSession) return@withContext false
            autoUpdatedThisSession = true
            runCatching {
                ensureInitialized()
                YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
            }.isSuccess
        }
    }

    suspend fun fetchMediaInfo(url: String): Result<MediaMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val cleanUrl = normalizeAndResolveUrl(url)
            try {
                val info = try {
                    val req = YoutubeDLRequest(cleanUrl).also { applyExtractorOptions(it, cleanUrl) }
                    YoutubeDL.getInstance().getInfo(req)
                } catch (firstErr: Exception) {
                    if (tryAutoUpdateOnce()) {
                        val retryReq = YoutubeDLRequest(cleanUrl).also { applyExtractorOptions(it, cleanUrl) }
                        YoutubeDL.getInstance().getInfo(retryReq)
                    } else {
                        throw firstErr
                    }
                }

                val heights = info.formats
                    ?.mapNotNull { it.height }
                    ?.filter { it in listOf(360, 480, 720, 1080, 1440, 2160) }
                    ?.distinct()
                    ?.sortedDescending()
                    ?.ifEmpty { listOf(1080, 720, 480, 360) }
                    ?: listOf(1080, 720, 480, 360)

                MediaMetadata(
                    url = cleanUrl,
                    title = info.title ?: "Mídia BaixaTube",
                    author = info.uploader ?: "Desconhecido",
                    thumbnailUrl = info.thumbnail ?: "",
                    durationSeconds = info.duration.toLong().coerceAtLeast(0L),
                    availableQualities = heights
                )
            } catch (ytErr: Exception) {
                if (isXUrl(cleanUrl)) {
                    val xFallback = fetchXFallback(cleanUrl)
                    if (xFallback != null) {
                        return@runCatching MediaMetadata(
                            url = cleanUrl,
                            title = xFallback.title,
                            author = xFallback.author,
                            thumbnailUrl = xFallback.thumbnailUrl,
                            durationSeconds = 0L,
                            availableQualities = listOf(1080, 720)
                        )
                    }
                }
                if (isInstagramUrl(cleanUrl)) {
                    val fallback = fetchInstagramEmbedFallback(cleanUrl)
                    if (fallback != null) {
                        return@runCatching MediaMetadata(
                            url = cleanUrl,
                            title = fallback.title,
                            author = fallback.author,
                            thumbnailUrl = fallback.thumbnailUrl,
                            durationSeconds = 0L,
                            availableQualities = listOf(1080, 720)
                        )
                    }
                    val rawMsg = ytErr.message.orEmpty()
                    val isAuthRequired = rawMsg.contains("empty media response", ignoreCase = true) ||
                        rawMsg.contains("cookies", ignoreCase = true) ||
                        rawMsg.contains("login", ignoreCase = true) ||
                        rawMsg.contains("rate-limit", ignoreCase = true)
                    if (isAuthRequired) {
                        val hint = "O Instagram bloqueou o acesso direto para este vídeo. Toque em \"Abrir no Navegador\" para fazer login ou capturar o vídeo diretamente."
                        throw IllegalStateException(hint, ytErr)
                    }
                }
                throw ytErr
            }
        }
    }

    suspend fun updateExtractor(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "Motor yt-dlp atualizado com sucesso!"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Motor yt-dlp já está na versão mais recente."
                else -> "Verificação concluída."
            }
        }
    }
}
