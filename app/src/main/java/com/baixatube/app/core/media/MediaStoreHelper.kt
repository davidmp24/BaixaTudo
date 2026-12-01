package com.baixatube.app.core.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun sanitizeFileName(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .take(90)
            .ifEmpty { "baixatube_${System.currentTimeMillis()}" }
    }

    fun getWorkingDir(): File {
        return File(context.cacheDir, "work").apply { mkdirs() }
    }

    fun cleanupStaleWorkFiles(maxAgeMs: Long = 24 * 60 * 60 * 1000L) {
        val workDir = File(context.cacheDir, "work")
        if (!workDir.exists() || !workDir.isDirectory) return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        workDir.listFiles()?.forEach { child ->
            if (child.lastModified() < cutoff) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    suspend fun saveVideoToPublic(sourceFile: File, displayName: String): String = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(displayName) + ".mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/BaixaTube")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return@withContext resolveRealPath(uri) ?: uri.toString()
            }
        }
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            "BaixaTube"
        ).apply { mkdirs() }
        val dest = uniqueFile(dir, safeName)
        sourceFile.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
        dest.absolutePath
    }

    suspend fun saveAudioToPublic(
        sourceFile: File,
        displayName: String,
        subFolder: String = "BaixaTube"
    ): String = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(displayName) + ".mp3"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$subFolder")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return@withContext resolveRealPath(uri) ?: uri.toString()
            }
        }
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            subFolder
        ).apply { mkdirs() }
        val dest = uniqueFile(dir, safeName)
        sourceFile.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("audio/mpeg"), null)
        dest.absolutePath
    }

    suspend fun copyUriToCache(uri: Uri, prefix: String = "input"): File = withContext(Dispatchers.IO) {
        val outFile = File(getWorkingDir(), "${prefix}_${System.currentTimeMillis()}.audio")
        context.contentResolver.openInputStream(uri)?.use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Não foi possível abrir o arquivo selecionado.")
        outFile
    }

    suspend fun deleteMediaFile(pathOrUri: String?, isVideo: Boolean) = withContext(Dispatchers.IO) {
        if (pathOrUri.isNullOrBlank()) return@withContext
        val resolver = context.contentResolver
        if (pathOrUri.startsWith("content://")) {
            runCatching { resolver.delete(Uri.parse(pathOrUri), null, null) }
            return@withContext
        }
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        runCatching {
            resolver.delete(
                collection,
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(pathOrUri)
            )
        }
        runCatching {
            val file = File(pathOrUri)
            if (file.exists()) file.delete()
        }
    }

    private fun resolveRealPath(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun uniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast(".")
        val ext = fileName.substringAfterLast(".", "")
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$idx.$ext")
            idx++
        }
        return candidate
    }
}
