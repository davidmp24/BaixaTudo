package com.baixatube.app.core.media

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max

enum class AudioCutMode {
    KEEP_SELECTION,
    REMOVE_SELECTION
}

@Singleton
class FFmpegAudioEditor @Inject constructor(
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
        val code = process.waitFor()
        return code to tailLines.joinToString(" | ")
    }

    suspend fun extractMp3FromVideo(
        videoFile: File,
        outputMp3: File,
        title: String,
        artist: String,
        bitrateKbps: Int = 192
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val args = mutableListOf(
                "-y",
                "-i", videoFile.absolutePath,
                "-vn",
                "-acodec", "libmp3lame",
                "-b:a", "${bitrateKbps}k",
                "-ar", "44100",
                "-id3v2_version", "3"
            )
            if (title.isNotBlank()) {
                args += listOf("-metadata", "title=$title")
            }
            if (artist.isNotBlank()) {
                args += listOf("-metadata", "artist=$artist")
            }
            args += outputMp3.absolutePath

            val (exitCode, logs) = runFFmpeg(args)
            if (exitCode != 0 || !outputMp3.exists() || outputMp3.length() == 0L) {
                error("FFmpeg falhou ao converter vídeo para MP3 (código $exitCode): $logs")
            }
            outputMp3
        }
    }

    suspend fun cutAudio(
        inputFile: File,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        totalDurationMs: Long,
        mode: AudioCutMode,
        bitrateKbps: Int = 192,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!inputFile.exists() || inputFile.length() == 0L) {
                error("Arquivo de áudio de origem não encontrado ou vazio.")
            }

            val safeStart = startMs.coerceAtLeast(0L)
            val safeEnd = endMs.coerceAtLeast(safeStart + 200L)
            val durationClipMs = (safeEnd - safeStart).coerceAtLeast(200L)
            val startSec = formatSec(safeStart)
            val endSec = formatSec(safeEnd)
            val clipDurSec = formatSec(durationClipMs)

            val args = when (mode) {
                AudioCutMode.KEEP_SELECTION -> {
                    val clipSecDouble = durationClipMs / 1000.0
                    val filters = mutableListOf<String>()
                    if (fadeInMs > 0 && clipSecDouble > fadeInMs / 1000.0) {
                        filters += "afade=t=in:st=0:d=${formatSec(fadeInMs)}"
                    }
                    if (fadeOutMs > 0 && clipSecDouble > fadeOutMs / 1000.0) {
                        val fadeStart = (clipSecDouble - fadeOutMs / 1000.0).coerceAtLeast(0.0)
                        filters += "afade=t=out:st=${String.format(Locale.US, "%.3f", fadeStart)}:d=${formatSec(fadeOutMs)}"
                    }
                    mutableListOf(
                        "-y",
                        "-i", inputFile.absolutePath,
                        "-ss", startSec,
                        "-t", clipDurSec,
                        "-vn",
                        "-map", "0:a:0"
                    ).apply {
                        if (filters.isNotEmpty()) {
                            add("-af")
                            add(filters.joinToString(","))
                        }
                        addAll(
                            listOf(
                                "-acodec", "libmp3lame",
                                "-b:a", "${bitrateKbps}k",
                                "-ar", "44100",
                                outputFile.absolutePath
                            )
                        )
                    }
                }

                AudioCutMode.REMOVE_SELECTION -> {
                    if (safeStart <= 100L && safeEnd >= totalDurationMs - 100L) {
                        error("Selecione um trecho menor que a faixa inteira para remover o meio.")
                    }
                    val totalSec = formatSec(totalDurationMs.coerceAtLeast(safeEnd + 200L))
                    val filterComplex = if (safeStart <= 100L) {
                        "[0:a:0]atrim=start=$endSec:end=$totalSec,asetpts=PTS-STARTPTS[outa]"
                    } else if (safeEnd >= totalDurationMs - 100L) {
                        "[0:a:0]atrim=start=0:end=$startSec,asetpts=PTS-STARTPTS[outa]"
                    } else {
                        "[0:a:0]atrim=start=0:end=$startSec,asetpts=PTS-STARTPTS[a1];" +
                            "[0:a:0]atrim=start=$endSec:end=$totalSec,asetpts=PTS-STARTPTS[a2];" +
                            "[a1][a2]concat=n=2:v=0:a=1[outa]"
                    }
                    listOf(
                        "-y",
                        "-i", inputFile.absolutePath,
                        "-vn",
                        "-filter_complex", filterComplex,
                        "-map", "[outa]",
                        "-acodec", "libmp3lame",
                        "-b:a", "${bitrateKbps}k",
                        "-ar", "44100",
                        outputFile.absolutePath
                    )
                }
            }

            val (exitCode, logs) = runFFmpeg(args)
            if (exitCode != 0 || !outputFile.exists() || outputFile.length() == 0L) {
                val hint = logs.takeLast(180).ifBlank { "sem detalhes do FFmpeg" }
                error("Falha ao cortar áudio no FFmpeg (código $exitCode): $hint")
            }
            outputFile
        }
    }

    suspend fun extractWaveform(inputFile: File, sampleBars: Int = 240): List<Float> = withContext(Dispatchers.IO) {
        runCatching {
            val ffmpeg = ensureFFmpegBinary()
            val command = listOf(
                ffmpeg.absolutePath,
                "-v", "quiet",
                "-i", inputFile.absolutePath,
                "-ac", "1",
                "-ar", "4000",
                "-f", "s16le",
                "pipe:1"
            )
            val pb = ProcessBuilder(command).apply {
                environment()["LD_LIBRARY_PATH"] = buildLdLibraryPath()
            }
            val process = pb.start()
            val pcmBytes = process.inputStream.readBytes()
            process.waitFor()

            if (pcmBytes.size < 4) return@runCatching List(sampleBars) { 0.25f }

            val totalSamples = pcmBytes.size / 2
            val step = max(1, totalSamples / sampleBars)
            val buffer = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
            val bars = ArrayList<Float>(sampleBars)

            var maxPeak = 1f
            val rawPeaks = FloatArray(sampleBars)
            for (i in 0 until sampleBars) {
                val startSample = i * step
                val endSample = ((i + 1) * step).coerceAtMost(totalSamples)
                var peak = 0f
                val stride = max(1, (endSample - startSample) / 32)
                var s = startSample
                while (s < endSample) {
                    val byteIdx = s * 2
                    if (byteIdx + 1 < pcmBytes.size) {
                        val amp = abs(buffer.getShort(byteIdx).toInt()).toFloat()
                        if (amp > peak) peak = amp
                    }
                    s += stride
                }
                rawPeaks[i] = peak
                if (peak > maxPeak) maxPeak = peak
            }

            for (p in rawPeaks) {
                bars.add((p / maxPeak).coerceIn(0.08f, 1f))
            }
            bars
        }.getOrElse {
            List(sampleBars) { idx ->
                val wave = kotlin.math.sin(idx * 0.45).toFloat() * 0.35f + 0.55f
                wave.coerceIn(0.15f, 1f)
            }
        }
    }

    private fun formatSec(ms: Long): String {
        return String.format(Locale.US, "%.3f", ms / 1000.0)
    }
}
