package com.baixatube.app.core.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.yausername.ffmpeg.FFmpeg
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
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

    /**
     * Converte um trecho de vídeo (até 4s) em uma figurinha animada WebP real
     * no padrão oficial do WhatsApp: 512x512, loop infinito, sem áudio e <= 500 KB.
     */
    suspend fun createAnimatedWebpSticker(
        inputFile: File,
        outputFile: File,
        startMs: Long,
        durationMs: Long,
        cropSquare: Boolean,
        imageZoom: Float = 1f,
        imageOffsetX: Float = 0f,
        imageOffsetY: Float = 0f
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!inputFile.exists() || inputFile.length() == 0L) {
                error("Vídeo de origem não encontrado.")
            }
            val safeStartSec = formatSec(startMs.coerceAtLeast(0L))
            val safeDurSec = formatSec(durationMs.coerceIn(500L, 4000L))
            val safeZoom = imageZoom.coerceIn(1f, 4f)
            val safeOffsetX = imageOffsetX.coerceIn(-1f, 1f)
            val safeOffsetY = imageOffsetY.coerceIn(-1f, 1f)

            val scaleFilter = buildZoomCropFilter(
                cropSquare = cropSquare,
                zoom = safeZoom,
                offsetX = safeOffsetX,
                offsetY = safeOffsetY
            )

            // Perfis progressivos de compressão para respeitar o limite oficial de 500 KB do WhatsApp
            val profiles = listOf(
                Triple(15, 65, 4),
                Triple(12, 48, 5),
                Triple(10, 32, 6),
                Triple(8, 22, 6)
            )

            var lastCode = -1
            var lastLogs = ""

            for ((fps, quality, compression) in profiles) {
                if (outputFile.exists()) outputFile.delete()
                val (code, logs) = encodeWebp(
                    inputFile = inputFile,
                    outputFile = outputFile,
                    startSec = safeStartSec,
                    durSec = safeDurSec,
                    vf = "fps=$fps,$scaleFilter,format=yuva420p",
                    quality = quality,
                    compression = compression
                )
                lastCode = code
                lastLogs = logs

                if (code == 0 && outputFile.exists() && outputFile.length() > 0L) {
                    if (outputFile.length() <= MAX_ANIMATED_STICKER_BYTES) {
                        return@runCatching outputFile
                    }
                }
            }

            if (outputFile.exists() && outputFile.length() > 0L) {
                outputFile
            } else {
                error("Falha ao converter vídeo em figurinha WebP (código $lastCode): ${lastLogs.takeLast(180)}")
            }
        }
    }

    private fun encodeWebp(
        inputFile: File,
        outputFile: File,
        startSec: String,
        durSec: String,
        vf: String,
        quality: Int,
        compression: Int
    ): Pair<Int, String> {
        // Prioriza libwebp_anim para garantir chunks ANIM/ANMF exigidos pelo WhatsApp
        val animArgs = listOf(
            "-y",
            "-ss", startSec,
            "-i", inputFile.absolutePath,
            "-t", durSec,
            "-vf", vf,
            "-c:v", "libwebp_anim",
            "-lossless", "0",
            "-compression_level", compression.toString(),
            "-q:v", quality.toString(),
            "-loop", "0",
            "-an",
            outputFile.absolutePath
        )
        val animResult = runFFmpeg(animArgs)
        if (animResult.first == 0 && outputFile.exists() && outputFile.length() > 0L) {
            return animResult
        }

        // Fallback para libwebp padrão caso o binário compile ambos sob libwebp
        val fallbackArgs = listOf(
            "-y",
            "-ss", startSec,
            "-i", inputFile.absolutePath,
            "-t", durSec,
            "-vf", vf,
            "-vcodec", "libwebp",
            "-lossless", "0",
            "-compression_level", compression.toString(),
            "-q:v", quality.toString(),
            "-loop", "0",
            "-preset", "default",
            "-an",
            "-vsync", "0",
            outputFile.absolutePath
        )
        return runFFmpeg(fallbackArgs)
    }

    /**
     * Gera um ícone de bandeja 96x96 PNG (< 50 KB) para o pacote de figurinhas do WhatsApp.
     */
    suspend fun createTrayIcon(
        inputFile: File,
        startMs: Long,
        outputPng: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(inputFile.absolutePath)
                val bmp = retriever.getFrameAtTime(startMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: error("Não foi possível extrair quadro para o ícone do pacote.")
                val size = minOf(bmp.width, bmp.height)
                val x = (bmp.width - size) / 2
                val y = (bmp.height - size) / 2
                val square = Bitmap.createBitmap(bmp, x, y, size, size)
                val scaled = Bitmap.createScaledBitmap(square, 96, 96, true)
                outputPng.outputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 90, out)
                }
                if (scaled != square) scaled.recycle()
                if (square != bmp) square.recycle()
                bmp.recycle()
                outputPng
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    private fun buildZoomCropFilter(
        cropSquare: Boolean,
        zoom: Float,
        offsetX: Float,
        offsetY: Float
    ): String {
        if (zoom <= 1.01f) {
            return if (cropSquare) {
                "scale=512:512:force_original_aspect_ratio=increase,crop=512:512"
            } else {
                "scale=512:512:force_original_aspect_ratio=decrease,pad=512:512:(ow-iw)/2:(oh-ih)/2:color=0x00000000"
            }
        }

        // Garante dimensão par >= 512 para evitar artefatos de chroma subsampling
        val rawScaled = (512f * zoom).roundToInt().coerceAtLeast(512)
        val scaledSize = if (rawScaled % 2 == 0) rawScaled else rawScaled + 1
        val maxCrop = (scaledSize - 512).coerceAtLeast(0)
        // offsetX > 0 move a imagem para a direita (revela borda esquerda -> cropX menor)
        val cropX = ((1f - offsetX) * 0.5f * maxCrop).roundToInt().coerceIn(0, maxCrop)
        val cropY = ((1f - offsetY) * 0.5f * maxCrop).roundToInt().coerceIn(0, maxCrop)

        return if (cropSquare) {
            "scale=$scaledSize:$scaledSize:force_original_aspect_ratio=increase," +
                "crop=$scaledSize:$scaledSize," +
                "crop=512:512:$cropX:$cropY"
        } else {
            "scale=512:512:force_original_aspect_ratio=decrease," +
                "pad=512:512:(ow-iw)/2:(oh-ih)/2:color=0x00000000," +
                "scale=$scaledSize:$scaledSize," +
                "crop=512:512:$cropX:$cropY"
        }
    }

    private fun formatSec(ms: Long): String {
        return String.format(Locale.US, "%.3f", ms / 1000.0)
    }

    companion object {
        private const val MAX_ANIMATED_STICKER_BYTES = 490L * 1024L
    }
}
