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
import java.net.HttpURLConnection
import java.net.URL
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
    @ApplicationContext private val context: Context
) {
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private var initialized = false
    private var autoUpdatedThisSession = false

    private val mobileUserAgent =
        "Mozilla/5.0 (Linux; Android 14; Redmi Note 13 Pro) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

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

    suspend fun normalizeAndResolveUrl(rawUrl: String): String = withContext(Dispatchers.IO) {
        var cleaned = rawUrl.trim()
        if (isInstagramUrl(cleaned)) {
            if (cleaned.contains("/share/")) {
                cleaned = resolveRedirectUrl(cleaned) ?: cleaned
            }
            // Remove parâmetros de rastreamento (?igsh=..., ?utm_source=..., etc.)
            cleaned = cleaned.substringBefore("?")
            if (!cleaned.endsWith("/")) cleaned = "$cleaned/"
        } else if (cleaned.contains("tiktok.com") || cleaned.contains("facebook.com") || cleaned.contains("x.com")) {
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
            request.addOption("--user-agent", mobileUserAgent)
            request.addOption("--add-header", "Accept-Language:pt-BR,pt;q=0.9,en-US;q=0.8")
        }
    }

    suspend fun fetchInstagramEmbedFallback(url: String): InstagramEmbedMedia? = withContext(Dispatchers.IO) {
        runCatching {
            val shortcodeMatch = Regex("instagram\\.com/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)").find(url)
                ?: return@runCatching null
            val shortcode = shortcodeMatch.groupValues[1]
            val embedUrl = "https://www.instagram.com/p/$shortcode/embed/captioned/"

            val conn = (URL(embedUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", mobileUserAgent)
                setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en-US;q=0.8")
            }
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val videoRaw = Regex("\"video_url\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: Regex("<video[^>]+src=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: return@runCatching null

            val videoUrl = unescapeJsonUrl(videoRaw)
            if (!videoUrl.startsWith("http")) return@runCatching null

            val thumbRaw = Regex("\"display_url\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: Regex("\"thumbnail_src\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: Regex("<img[^>]+class=\"EmbeddedMediaImage\"[^>]+src=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: ""

            val authorRaw = Regex("\"username\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: "Instagram"

            InstagramEmbedMedia(
                videoUrl = videoUrl,
                thumbnailUrl = if (thumbRaw.isNotBlank()) unescapeJsonUrl(thumbRaw) else "",
                title = "Instagram ($shortcode)",
                author = authorRaw
            )
        }.getOrNull()
    }

    private fun unescapeJsonUrl(raw: String): String {
        return raw
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("&amp;", "&")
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
