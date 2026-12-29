package com.baixatube.app.feature.downloader

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.baixatube.app.BaixaTubeApplication
import com.baixatube.app.core.database.DownloadDao
import com.baixatube.app.core.database.DownloadMode
import com.baixatube.app.core.database.DownloadStatus
import com.baixatube.app.core.media.FFmpegAudioEditor
import com.baixatube.app.core.media.MediaStoreHelper
import com.baixatube.app.feature.extractor.ExtractorRepository
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val downloadDao: DownloadDao,
    private val extractorRepository: ExtractorRepository,
    private val ffmpegAudioEditor: FFmpegAudioEditor,
    private val mediaStoreHelper: MediaStoreHelper
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        val url = inputData.getString(KEY_URL) ?: return@withContext Result.failure()
        val modeName = inputData.getString(KEY_MODE) ?: DownloadMode.SIMULTANEOUS.name
        val mode = DownloadMode.valueOf(modeName)
        val maxHeight = inputData.getInt(KEY_MAX_HEIGHT, 720)
        val mp3Bitrate = inputData.getInt(KEY_MP3_BITRATE, 192)
        val initialTitle = inputData.getString(KEY_TITLE) ?: "Baixando mídia..."
        val initialAuthor = inputData.getString(KEY_AUTHOR) ?: ""
        val initialThumb = inputData.getString(KEY_THUMB) ?: ""
        val initialDuration = inputData.getLong(KEY_DURATION, 0L)
        val directMediaUrl = inputData.getString(KEY_DIRECT_MEDIA_URL)?.takeIf { it.isNotBlank() }
        val refererUrl = inputData.getString(KEY_REFERER_URL)?.takeIf { it.isNotBlank() }

        if (taskId <= 0L) return@withContext Result.failure()

        val notifId = taskId.toInt() + 1000
        setForeground(createForegroundInfo(notifId, initialTitle, 0, "Extraindo metadados..."))

        val workDir = File(mediaStoreHelper.getWorkingDir(), "task_$taskId").apply { mkdirs() }
        val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        try {
            extractorRepository.ensureInitialized()
            downloadDao.updateProgress(taskId, DownloadStatus.EXTRACTING, 5)
            val cleanUrl = extractorRepository.normalizeAndResolveUrl(url)

            val metaResult = if (directMediaUrl == null && (initialTitle == "Baixando mídia..." || initialThumb.isBlank())) {
                extractorRepository.fetchMediaInfo(cleanUrl).getOrNull()
            } else null

            val title = metaResult?.title ?: initialTitle
            val author = metaResult?.author ?: initialAuthor
            val thumb = metaResult?.thumbnailUrl ?: initialThumb
            val duration = metaResult?.durationSeconds ?: initialDuration
            val safeName = mediaStoreHelper.sanitizeFileName(title)

            var savedVideoPath: String? = null
            var savedAudioPath: String? = null

            when (mode) {
                DownloadMode.MP3_ONLY -> {
                    downloadDao.updateProgress(taskId, DownloadStatus.CONVERTING_MP3, 15)
                    setForeground(createForegroundInfo(notifId, title, 15, "Baixando e convertendo MP3..."))

                    if (directMediaUrl != null) {
                        val tempMp4 = downloadSniffedMedia(
                            mediaUrl = directMediaUrl,
                            refererUrl = refererUrl ?: cleanUrl,
                            workDir = workDir,
                            safeName = safeName,
                            processId = "task_$taskId"
                        ) { pct ->
                            progressScope.launch {
                                downloadDao.updateProgress(taskId, DownloadStatus.CONVERTING_MP3, (15 + pct * 0.55f).toInt())
                            }
                        }
                        val tempMp3 = File(workDir, "$safeName.mp3")
                        ffmpegAudioEditor.extractMp3FromVideo(
                            videoFile = tempMp4,
                            outputMp3 = tempMp3,
                            title = title,
                            artist = author,
                            bitrateKbps = mp3Bitrate
                        ).getOrThrow()
                        savedAudioPath = mediaStoreHelper.saveAudioToPublic(tempMp3, safeName, "BaixaTube")
                    } else {
                        val outTemplate = File(workDir, "$safeName.%(ext)s").absolutePath
                        try {
                            executeWithAutoUpdateRetry(
                                requestBuilder = {
                                    YoutubeDLRequest(cleanUrl).apply {
                                        extractorRepository.applyExtractorOptions(this, cleanUrl)
                                        addOption("-f", "bestaudio/best")
                                        addOption("-x")
                                        addOption("--audio-format", "mp3")
                                        addOption("--audio-quality", bitrateToQualityArg(mp3Bitrate))
                                        addOption("--embed-thumbnail")
                                        addOption("--add-metadata")
                                        addOption("-o", outTemplate)
                                    }
                                },
                                processId = "task_$taskId"
                            ) { progress, _, _ ->
                                val p = progress.toInt().coerceIn(15, 95)
                                progressScope.launch {
                                    downloadDao.updateProgress(taskId, DownloadStatus.CONVERTING_MP3, p)
                                }
                            }

                            val mp3File = workDir.listFiles()?.firstOrNull { it.extension.equals("mp3", ignoreCase = true) }
                                ?: error("Arquivo MP3 não foi gerado após conversão.")
                            savedAudioPath = mediaStoreHelper.saveAudioToPublic(mp3File, safeName, "BaixaTube")
                        } catch (ytErr: Exception) {
                            if (isStopped) throw ytErr
                            val fallback = when {
                                extractorRepository.isXUrl(cleanUrl) -> extractorRepository.fetchXFallback(cleanUrl)
                                extractorRepository.isInstagramUrl(cleanUrl) -> extractorRepository.fetchInstagramEmbedFallback(cleanUrl)
                                else -> null
                            } ?: throw ytErr
                            val tempMp4 = File(workDir, "$safeName.mp4")
                            downloadDirectFile(fallback.videoUrl, tempMp4, refererUrl = cleanUrl) { pct ->
                                progressScope.launch {
                                    downloadDao.updateProgress(taskId, DownloadStatus.CONVERTING_MP3, (15 + pct * 0.55f).toInt())
                                }
                            }
                            val tempMp3 = File(workDir, "$safeName.mp3")
                            ffmpegAudioEditor.extractMp3FromVideo(
                                videoFile = tempMp4,
                                outputMp3 = tempMp3,
                                title = title,
                                artist = author.ifBlank { fallback.author },
                                bitrateKbps = mp3Bitrate
                            ).getOrThrow()
                            savedAudioPath = mediaStoreHelper.saveAudioToPublic(tempMp3, safeName, "BaixaTube")
                        }
                    }
                }

                DownloadMode.VIDEO_ONLY, DownloadMode.SIMULTANEOUS -> {
                    downloadDao.updateProgress(taskId, DownloadStatus.DOWNLOADING_VIDEO, 10)
                    setForeground(createForegroundInfo(notifId, title, 10, "Baixando vídeo (${maxHeight}p)..."))

                    val maxVideoProgress = if (mode == DownloadMode.SIMULTANEOUS) 75 else 95
                    val videoFile = if (directMediaUrl != null) {
                        downloadSniffedMedia(
                            mediaUrl = directMediaUrl,
                            refererUrl = refererUrl ?: cleanUrl,
                            workDir = workDir,
                            safeName = safeName,
                            processId = "task_$taskId"
                        ) { pct ->
                            val scaled = (10 + (pct / 100f) * (maxVideoProgress - 10)).toInt()
                            progressScope.launch {
                                downloadDao.updateProgress(taskId, DownloadStatus.DOWNLOADING_VIDEO, scaled)
                            }
                        }
                    } else {
                        val outTemplate = File(workDir, "$safeName.%(ext)s").absolutePath
                        val formatSelector = "bestvideo[height<=$maxHeight][ext=mp4]+bestaudio[ext=m4a]/" +
                            "bestvideo[height<=$maxHeight]+bestaudio/best[height<=$maxHeight]/best"

                        try {
                            executeWithAutoUpdateRetry(
                                requestBuilder = {
                                    YoutubeDLRequest(cleanUrl).apply {
                                        extractorRepository.applyExtractorOptions(this, cleanUrl)
                                        addOption("-f", formatSelector)
                                        addOption("--merge-output-format", "mp4")
                                        addOption("--concurrent-fragments", "4")
                                        addOption("-o", outTemplate)
                                    }
                                },
                                processId = "task_$taskId"
                            ) { progress, _, _ ->
                                val scaled = (10 + (progress.coerceIn(0f, 100f) / 100f) * (maxVideoProgress - 10)).toInt()
                                progressScope.launch {
                                    downloadDao.updateProgress(taskId, DownloadStatus.DOWNLOADING_VIDEO, scaled)
                                }
                            }

                            workDir.listFiles()?.firstOrNull {
                                it.extension.equals("mp4", ignoreCase = true) ||
                                    it.extension.equals("mkv", ignoreCase = true) ||
                                    it.extension.equals("webm", ignoreCase = true)
                            } ?: error("Arquivo de vídeo não encontrado após o download.")
                        } catch (ytErr: Exception) {
                            if (isStopped) throw ytErr
                            val fallback = when {
                                extractorRepository.isXUrl(cleanUrl) -> extractorRepository.fetchXFallback(cleanUrl)
                                extractorRepository.isInstagramUrl(cleanUrl) -> extractorRepository.fetchInstagramEmbedFallback(cleanUrl)
                                else -> null
                            } ?: throw ytErr
                            val tempMp4 = File(workDir, "$safeName.mp4")
                            downloadDirectFile(fallback.videoUrl, tempMp4, refererUrl = cleanUrl) { pct ->
                                val scaled = (10 + (pct / 100f) * (maxVideoProgress - 10)).toInt()
                                progressScope.launch {
                                    downloadDao.updateProgress(taskId, DownloadStatus.DOWNLOADING_VIDEO, scaled)
                                }
                            }
                            tempMp4
                        }
                    }

                    savedVideoPath = mediaStoreHelper.saveVideoToPublic(videoFile, safeName)

                    if (mode == DownloadMode.SIMULTANEOUS) {
                        downloadDao.updateProgress(taskId, DownloadStatus.CONVERTING_MP3, 82)
                        setForeground(createForegroundInfo(notifId, title, 82, "Convertendo MP3 simultaneamente..."))

                        val tempMp3 = File(workDir, "$safeName.mp3")
                        ffmpegAudioEditor.extractMp3FromVideo(
                            videoFile = videoFile,
                            outputMp3 = tempMp3,
                            title = title,
                            artist = author,
                            bitrateKbps = mp3Bitrate
                        ).getOrThrow()

                        savedAudioPath = mediaStoreHelper.saveAudioToPublic(tempMp3, safeName, "BaixaTube")
                    }
                }

                DownloadMode.AUDIO_CUT -> Unit
            }

            progressScope.cancel()
            downloadDao.markCompleted(
                id = taskId,
                videoPath = savedVideoPath,
                audioPath = savedAudioPath,
                title = title,
                author = author,
                thumb = thumb,
                duration = duration
            )
            Result.success()
        } catch (e: CancellationException) {
            runCatching { YoutubeDL.getInstance().destroyProcessById("task_$taskId") }
            withContext(NonCancellable) {
                downloadDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.CANCELLED,
                    progress = 0,
                    error = null
                )
            }
            throw e
        } catch (e: Exception) {
            if (isStopped) {
                runCatching { YoutubeDL.getInstance().destroyProcessById("task_$taskId") }
                withContext(NonCancellable) {
                    downloadDao.updateProgress(
                        id = taskId,
                        status = DownloadStatus.CANCELLED,
                        progress = 0,
                        error = null
                    )
                }
            } else {
                downloadDao.updateProgress(
                    id = taskId,
                    status = DownloadStatus.FAILED,
                    progress = 0,
                    error = e.message ?: "Erro desconhecido no download"
                )
            }
            Result.failure()
        } finally {
            progressScope.cancel()
            runCatching { workDir.deleteRecursively() }
        }
    }

    private suspend fun downloadSniffedMedia(
        mediaUrl: String,
        refererUrl: String,
        workDir: File,
        safeName: String,
        processId: String,
        onProgress: (Int) -> Unit
    ): File {
        val tempMp4 = File(workDir, "$safeName.mp4")
        if (mediaUrl.contains(".m3u8", ignoreCase = true)) {
            val outTemplate = File(workDir, "$safeName.%(ext)s").absolutePath
            val req = YoutubeDLRequest(mediaUrl).apply {
                extractorRepository.applyExtractorOptions(this, refererUrl)
                addOption("--user-agent", extractorRepository.getBrowserUserAgent())
                addOption("--add-header", "Referer:$refererUrl")
                addOption("--merge-output-format", "mp4")
                addOption("-o", outTemplate)
            }
            YoutubeDL.getInstance().execute(req, processId) { progress, _, _ ->
                onProgress(progress.toInt().coerceIn(0, 100))
            }
            return workDir.listFiles()?.firstOrNull {
                it.extension.equals("mp4", ignoreCase = true) ||
                    it.extension.equals("mkv", ignoreCase = true) ||
                    it.extension.equals("webm", ignoreCase = true)
            } ?: error("Falha ao montar vídeo HLS capturado.")
        } else {
            downloadDirectFile(mediaUrl, tempMp4, refererUrl = refererUrl, onProgress = onProgress)
            return tempMp4
        }
    }

    private fun downloadDirectFile(
        directUrl: String,
        destFile: File,
        refererUrl: String? = null,
        onProgress: (Int) -> Unit
    ) {
        val conn = (java.net.URL(directUrl).openConnection() as java.net.HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", extractorRepository.getBrowserUserAgent())
            if (!refererUrl.isNullOrBlank()) {
                setRequestProperty("Referer", refererUrl)
            }
            val cookie = extractorRepository.getCookieHeaderForUrl(directUrl)
                ?: refererUrl?.let { extractorRepository.getCookieHeaderForUrl(it) }
            if (!cookie.isNullOrBlank()) {
                setRequestProperty("Cookie", cookie)
            }
        }
        val totalBytes = conn.contentLengthLong
        var downloaded = 0L
        var lastPct = -1
        conn.inputStream.use { input ->
            destFile.outputStream().use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    if (isStopped) throw kotlinx.coroutines.CancellationException("Download cancelado")
                    val read = input.read(buf)
                    if (read == -1) break
                    output.write(buf, 0, read)
                    downloaded += read
                    if (totalBytes > 0) {
                        val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        if (pct != lastPct && pct % 5 == 0) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }
        conn.disconnect()
    }

    private suspend fun executeWithAutoUpdateRetry(
        requestBuilder: () -> YoutubeDLRequest,
        processId: String,
        onProgress: (Float, Long, String) -> Unit
    ) {
        try {
            YoutubeDL.getInstance().execute(requestBuilder(), processId, onProgress)
        } catch (firstErr: Exception) {
            if (isStopped) throw firstErr
            val msg = firstErr.message.orEmpty()
            val shouldRetry = (msg.contains("403") || msg.contains("SABR", ignoreCase = true) ||
                msg.contains("Sign in", ignoreCase = true) ||
                msg.contains("empty media response", ignoreCase = true)) && extractorRepository.tryAutoUpdateOnce()
            if (shouldRetry) {
                YoutubeDL.getInstance().execute(requestBuilder(), processId, onProgress)
            } else {
                throw firstErr
            }
        }
    }

    private fun bitrateToQualityArg(bitrate: Int): String = when {
        bitrate >= 320 -> "0"
        bitrate >= 192 -> "2"
        else -> "5"
    }

    private fun createForegroundInfo(
        notificationId: Int,
        title: String,
        progress: Int,
        statusText: String
    ): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(
            appContext,
            BaixaTubeApplication.DOWNLOAD_CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(statusText)
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .setSilent(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_URL = "url"
        const val KEY_MODE = "mode"
        const val KEY_MAX_HEIGHT = "max_height"
        const val KEY_MP3_BITRATE = "mp3_bitrate"
        const val KEY_TITLE = "title"
        const val KEY_AUTHOR = "author"
        const val KEY_THUMB = "thumb"
        const val KEY_DURATION = "duration"
        const val KEY_DIRECT_MEDIA_URL = "direct_media_url"
        const val KEY_REFERER_URL = "referer_url"
    }
}
