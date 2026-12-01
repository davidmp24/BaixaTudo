package com.baixatube.app.core.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.yausername.ffmpeg.FFmpeg
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FFmpegVideoStickerEditor @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private fun ensureFFmpegBinary(): File {
        runCatching { FFmpeg.getInstance().init(context) }
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val ffmpegFile = File(nativeDir, "libffmpeg.so")
        if (!ffmpegFile.exists()) {
            error("Binário nativo libffmpeg.so não encontrado em $nativeDir")
        }
        return ffmpegFile
    }

    private fun buildLdLibraryPath(): String {
        val paths = linkedSetOf(context.applicationInfo.nativeLibraryDir)
        listOf(context.noBackupFilesDir, context.filesDir).forEach { root ->
            val ytDir = File(root, "youtubedl-android")
            if (ytDir.exists()) {
                ytDir.walkTopDown()
                    .filter { it.isDirectory && (it.name == "lib" || it.listFiles()?.any { f -> f.name.endsWith(".so") } == true) }
                    .forEach { paths.add(it.absolutePath) }
            }
        }
        return paths.joinToString(File.pathSeparator)
    }

    private fun runFFmpeg(args: List<String>): Pair<Int, String> {
        val ffmpeg = ensureFFmpegBinary()
        val command = listOf(ffmpeg.absolutePath) + args
        val pb = ProcessBuilder(command).apply {
            redirectErrorStream(true)
            environment()["LD_LIBRARY_PATH"] = buildLdLibraryPath()
        }
        val process = pb.start()
        val tailLines = ArrayDeque<String>(12)
        process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (line.isNotBlank()) {
                    if (tailLines.size >= 12) tailLines.removeFirst()
                    tailLines.addLast(line)
                }
            }
        }
        return process.waitFor() to tailLines.joinToString(" | ")
    }

    suspend fun extractTimelineFrames(
        videoFile: File,
        frameCount: Int = 16
    ): Pair<Long, List<Bitmap>> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durationMs = durStr?.toLongOrNull()?.coerceAtLeast(1000L) ?: 4000L
            val frames = ArrayList<Bitmap>(frameCount)
            for (i in 0 until frameCount) {
                val timeUs = ((durationMs * i) / frameCount.coerceAtLeast(1)) * 1000L
                val bmp = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val scaled = Bitmap.createScaledBitmap(bmp, 96, 96, true)
                    if (scaled != bmp) bmp.recycle()
                    frames.add(scaled)
                }
            }
            durationMs to frames
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun createSticker(
        inputFile: File,
        outputFile: File,
        startMs: Long,
        durationMs: Long,
        withAudio: Boolean,
        cropSquare: Boolean
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!inputFile.exists() || inputFile.length() == 0L) {
                error("Vídeo de origem não encontrado.")
            }
            val safeStartSec = formatSec(startMs.coerceAtLeast(0L))
            val safeDurSec = formatSec(durationMs.coerceIn(500L, 4000L))

            val scaleFilter = if (cropSquare) {
                "scale=512:512:force_original_aspect_ratio=increase,crop=512:512"
            } else {
                "scale=512:512:force_original_aspect_ratio=decrease,pad=512:512:(ow-iw)/2:(oh-ih)/2:color=black@0"
            }

            if (withAudio) {
                // Figurinha com áudio (MP4 512x512 até 4s com áudio AAC)
                val h264Args = listOf(
                    "-y",
                    "-ss", safeStartSec,
                    "-i", inputFile.absolutePath,
                    "-t", safeDurSec,
                    "-vf", "fps=24,$scaleFilter,format=yuv420p",
                    "-c:v", "libx264",
                    "-preset", "ultrafast",
                    "-crf", "24",
                    "-c:a", "aac",
                    "-b:a", "128k",
                    "-ar", "44100",
                    "-movflags", "+faststart",
                    outputFile.absolutePath
                )
                var (code, logs) = runFFmpeg(h264Args)
                if (code != 0 || !outputFile.exists() || outputFile.length() == 0L) {
                    // Fallback para mpeg4 caso libx264 não esteja disponível no binário
                    val mpeg4Args = listOf(
                        "-y",
                        "-ss", safeStartSec,
                        "-i", inputFile.absolutePath,
                        "-t", safeDurSec,
                        "-vf", "fps=24,$scaleFilter,format=yuv420p",
                        "-c:v", "mpeg4",
                        "-q:v", "5",
                        "-c:a", "aac",
                        "-b:a", "128k",
                        "-ar", "44100",
                        "-movflags", "+faststart",
                        outputFile.absolutePath
                    )
                    val retry = runFFmpeg(mpeg4Args)
                    code = retry.first
                    logs = retry.second
                }
                if (code != 0 || !outputFile.exists() || outputFile.length() == 0L) {
                    error("Falha ao criar figurinha com áudio (código $code): ${logs.takeLast(180)}")
                }
            } else {
                // Figurinha animada clássica (WebP 512x512 sem áudio)
                val webpArgs = listOf(
                    "-y",
                    "-ss", safeStartSec,
                    "-i", inputFile.absolutePath,
                    "-t", safeDurSec,
                    "-vf", "fps=15,$scaleFilter",
                    "-vcodec", "libwebp",
                    "-lossless", "0",
                    "-compression_level", "3",
                    "-q:v", "65",
                    "-loop", "0",
                    "-an",
                    outputFile.absolutePath
                )
                val (code, logs) = runFFmpeg(webpArgs)
                if (code != 0 || !outputFile.exists() || outputFile.length() == 0L) {
                    error("Falha ao criar figurinha WebP (código $code): ${logs.takeLast(180)}")
                }
            }
            outputFile
        }
    }

    private fun formatSec(ms: Long): String {
        return String.format(Locale.US, "%.3f", ms / 1000.0)
    }
}
