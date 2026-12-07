package com.baixatube.app.core.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor

class WhatsAppStickerContentProvider : ContentProvider() {

    private lateinit var uriMatcher: UriMatcher
    private lateinit var packManager: WhatsAppStickerPackManager

    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        packManager = WhatsAppStickerPackManager(ctx.applicationContext)
        val authority = packManager.authority
        uriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, METADATA, CODE_METADATA)
            addURI(authority, "$METADATA/*", CODE_METADATA_FOR_PACK)
            addURI(authority, "$STICKERS/*", CODE_STICKERS_FOR_PACK)
            addURI(authority, "$STICKERS_ASSET/*/*", CODE_STICKER_ASSET)
        }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val pack = packManager.getPackInfo()
        return when (uriMatcher.match(uri)) {
            CODE_METADATA -> buildPackMetadataCursor(pack)
            CODE_METADATA_FOR_PACK -> {
                val id = uri.lastPathSegment
                if (id == pack.identifier) buildPackMetadataCursor(pack) else MatrixCursor(METADATA_COLUMNS)
            }
            CODE_STICKERS_FOR_PACK -> {
                val id = uri.lastPathSegment
                val cursor = MatrixCursor(STICKER_COLUMNS)
                if (id == pack.identifier) {
                    pack.stickerFiles.forEach { fileName ->
                        cursor.addRow(arrayOf(fileName, "\uD83D\uDE00"))
                    }
                }
                cursor
            }
            else -> null
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (uriMatcher.match(uri) != CODE_STICKER_ASSET) return null
        val segments = uri.pathSegments
        if (segments.size < 3) return null
        val packId = segments[1]
        val fileName = segments[2]
        val file = packManager.resolveAssetFile(packId, fileName) ?: return null
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String? {
        val authority = packManager.authority
        return when (uriMatcher.match(uri)) {
            CODE_METADATA -> "vnd.android.cursor.dir/vnd.$authority.$METADATA"
            CODE_METADATA_FOR_PACK -> "vnd.android.cursor.item/vnd.$authority.$METADATA"
            CODE_STICKERS_FOR_PACK -> "vnd.android.cursor.dir/vnd.$authority.$STICKERS"
            CODE_STICKER_ASSET -> {
                val name = uri.lastPathSegment.orEmpty()
                if (name.endsWith(".png", ignoreCase = true)) "image/png" else "image/webp"
            }
            else -> null
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private fun buildPackMetadataCursor(pack: StickerPackInfo): MatrixCursor {
        val cursor = MatrixCursor(METADATA_COLUMNS)
        if (pack.stickerFiles.size >= 3) {
            cursor.addRow(
                arrayOf(
                    pack.identifier,
                    pack.name,
                    pack.publisher,
                    pack.trayImageFile,
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    pack.imageDataVersion,
                    1, // whatsapp_will_not_cache_stickers = true
                    1  // animated_sticker_pack = true
                )
            )
        }
        return cursor
    }

    companion object {
        private const val METADATA = "metadata"
        private const val STICKERS = "stickers"
        private const val STICKERS_ASSET = "stickers_asset"

        private const val CODE_METADATA = 1
        private const val CODE_METADATA_FOR_PACK = 2
        private const val CODE_STICKERS_FOR_PACK = 3
        private const val CODE_STICKER_ASSET = 4

        private val METADATA_COLUMNS = arrayOf(
            "sticker_pack_identifier",
            "sticker_pack_name",
            "sticker_pack_publisher",
            "sticker_pack_icon",
            "android_play_store_link",
            "ios_app_download_link",
            "sticker_pack_publisher_email",
            "sticker_pack_publisher_website",
            "privacy_policy_website",
            "license_agreement_website",
            "image_data_version",
            "whatsapp_will_not_cache_stickers",
            "animated_sticker_pack"
        )

        private val STICKER_COLUMNS = arrayOf(
            "sticker_file_name",
            "sticker_emoji"
        )
    }
}
