package com.baixatube.app.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class StickerPackInfo(
    val authority: String,
    val identifier: String,
    val name: String,
    val publisher: String,
    val imageDataVersion: String,
    val trayImageFile: String,
    val stickerFiles: List<String>,
    val userStickerCount: Int
)

@Singleton
class WhatsAppStickerPackManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val packDir: File
        get() = File(context.filesDir, "whatsapp_stickers/$PACK_IDENTIFIER").apply { mkdirs() }

    private val metaFile: File
        get() = File(packDir, "pack_meta.json")

    private val trayFile: File
        get() = File(packDir, TRAY_IMAGE_FILE)

    val authority: String
        get() = "${context.packageName}.stickercontentprovider"

    @Synchronized
    fun addStickerToPack(webpFile: File, traySourcePng: File? = null): StickerPackInfo {
        require(webpFile.exists() && webpFile.length() > 0L) {
            "Arquivo de figurinha WebP inválido."
        }

        val currentMeta = readMetaJson()
        val version = currentMeta.optInt("version", 0) + 1
        val existingList = mutableListOf<String>()
        val arr = currentMeta.optJSONArray("stickers") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val name = arr.optString(i)
            if (name.isNotBlank() && File(packDir, name).exists()) {
                existingList.add(name)
            }
        }

        val fileName = "st_${System.currentTimeMillis()}.webp"
        val destFile = File(packDir, fileName)
        webpFile.copyTo(destFile, overwrite = true)
        existingList.add(0, fileName)

        // Mantém no máximo 30 figurinhas (limite oficial do WhatsApp por pacote)
        while (existingList.size > MAX_STICKERS_PER_PACK) {
            val removed = existingList.removeAt(existingList.lastIndex)
            runCatching { File(packDir, removed).delete() }
        }

        // Atualiza ícone de bandeja 96x96 PNG
        if (traySourcePng != null && traySourcePng.exists() && traySourcePng.length() > 0L) {
            traySourcePng.copyTo(trayFile, overwrite = true)
        } else if (!trayFile.exists()) {
            generateDefaultTrayIcon(trayFile)
        }

        // Garante cópias de preenchimento caso haja menos de 3 figurinhas (mínimo exigido pelo WhatsApp)
        syncPaddingStickers(existingList)

        val newJson = JSONObject().apply {
            put("version", version)
            put("stickers", JSONArray(existingList))
        }
        metaFile.writeText(newJson.toString())

        return getPackInfo()
    }

    @Synchronized
    fun getPackInfo(): StickerPackInfo {
        if (!trayFile.exists()) {
            generateDefaultTrayIcon(trayFile)
        }
        val meta = readMetaJson()
        val version = meta.optInt("version", 1).coerceAtLeast(1)
        val userStickers = mutableListOf<String>()
        val arr = meta.optJSONArray("stickers") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val name = arr.optString(i)
            if (name.isNotBlank() && File(packDir, name).exists()) {
                userStickers.add(name)
            }
        }

        val effectiveStickers = mutableListOf<String>()
        effectiveStickers.addAll(userStickers)

        if (effectiveStickers.isNotEmpty() && effectiveStickers.size < MIN_STICKERS_PER_PACK) {
            syncPaddingStickers(userStickers)
            var padIdx = 1
            while (effectiveStickers.size < MIN_STICKERS_PER_PACK) {
                val padName = "pad_$padIdx.webp"
                if (File(packDir, padName).exists()) {
                    effectiveStickers.add(padName)
                } else {
                    break
                }
                padIdx++
            }
        }

        return StickerPackInfo(
            authority = authority,
            identifier = PACK_IDENTIFIER,
            name = PACK_NAME,
            publisher = PACK_PUBLISHER,
            imageDataVersion = version.toString(),
            trayImageFile = TRAY_IMAGE_FILE,
            stickerFiles = effectiveStickers,
            userStickerCount = userStickers.size
        )
    }

    fun resolveAssetFile(packIdentifier: String, fileName: String): File? {
        if (packIdentifier != PACK_IDENTIFIER) return null
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) return null
        val target = File(packDir, fileName)
        return target.takeIf { it.exists() && it.isFile }
    }

    private fun syncPaddingStickers(userStickers: List<String>) {
        if (userStickers.isEmpty()) return
        val firstFile = File(packDir, userStickers.first())
        if (!firstFile.exists()) return
        for (idx in 1..2) {
            val padFile = File(packDir, "pad_$idx.webp")
            if (userStickers.size < MIN_STICKERS_PER_PACK) {
                firstFile.copyTo(padFile, overwrite = true)
            } else if (padFile.exists()) {
                runCatching { padFile.delete() }
            }
        }
    }

    private fun readMetaJson(): JSONObject {
        if (!metaFile.exists()) return JSONObject()
        return runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject())
    }

    private fun generateDefaultTrayIcon(dest: File) {
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#171923")
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00D4AA")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF2E54")
        }
        canvas.drawRoundRect(RectF(6f, 6f, 90f, 90f), 20f, 20f, bgPaint)
        canvas.drawRoundRect(RectF(8f, 8f, 88f, 88f), 18f, 18f, accentPaint)
        canvas.drawCircle(48f, 48f, 18f, playPaint)
        dest.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        bmp.recycle()
    }

    companion object {
        const val PACK_IDENTIFIER = "baixatube_anim"
        const val PACK_NAME = "Figurinhas BaixaTube"
        const val PACK_PUBLISHER = "BaixaTube"
        const val TRAY_IMAGE_FILE = "tray.png"
        private const val MIN_STICKERS_PER_PACK = 3
        private const val MAX_STICKERS_PER_PACK = 30
    }
}
