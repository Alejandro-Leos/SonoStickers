package com.sonosticker

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/** Proveedor de contenido que WhatsApp lee para importar los packs. */
class StickerProvider : ContentProvider() {
    companion object {
        const val AUTH = "com.sonosticker.stickers"
        private const val M_ALL = 1
        private const val M_ONE = 2
        private const val M_STICKERS = 3
        private const val M_ASSET = 4
    }

    private val matcher = UriMatcher(UriMatcher.NO_MATCH)

    override fun onCreate(): Boolean {
        Store.init(context!!)
        matcher.addURI(AUTH, "metadata", M_ALL)
        matcher.addURI(AUTH, "metadata/*", M_ONE)
        matcher.addURI(AUTH, "stickers/*", M_STICKERS)
        matcher.addURI(AUTH, "stickers_asset/*/*", M_ASSET)
        return true
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? {
        return when (matcher.match(uri)) {
            M_ALL -> metadata(Store.all().filter { it.stickers.size >= 3 })
            M_ONE -> {
                val p = Store.get(uri.lastPathSegment ?: "")
                metadata(if (p == null) emptyList() else listOf(p))
            }
            M_STICKERS -> stickers(uri.lastPathSegment ?: "")
            else -> throw IllegalArgumentException("URI desconocida: $uri")
        }
    }

    private fun metadata(list: List<Pack>): Cursor {
        val c = MatrixCursor(arrayOf(
            "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon",
            "android_play_store_link", "ios_app_download_link", "sticker_pack_publisher_email",
            "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website",
            "sticker_pack_license_agreement_website", "image_data_version",
            "whatsapp_will_not_cache_stickers", "animated_sticker_pack"
        ))
        for (p in list) {
            c.addRow(arrayOf<Any>(p.id, p.name, "SonoSticker", "tray.png", "", "", "", "", "", "", p.version.toString(), 0, 1))
        }
        return c
    }

    private fun stickers(packId: String): Cursor {
        val c = MatrixCursor(arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text", "sticker_sound_file_name"))
        val p = Store.get(packId)
        if (p != null) {
            for (s in p.stickers) {
                c.addRow(arrayOf<Any?>("${s.id}.webp", s.emoji, "Sticker", if (s.hasAudio) "${s.id}.${s.ext}" else null))
            }
        }
        return c
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (matcher.match(uri) != M_ASSET) throw IllegalArgumentException("URI desconocida: $uri")
        val segs = uri.pathSegments
        val dir = Store.packDir(segs[segs.size - 2])
        val f = File(dir, segs[segs.size - 1])
        if (!f.canonicalPath.startsWith(dir.canonicalPath + File.separator) || !f.exists()) return null
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, f.length())
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        M_ALL -> "vnd.android.cursor.dir/vnd.$AUTH.metadata"
        M_ONE -> "vnd.android.cursor.item/vnd.$AUTH.metadata"
        M_STICKERS -> "vnd.android.cursor.dir/vnd.$AUTH.stickers"
        M_ASSET -> {
            val n = uri.lastPathSegment ?: ""
            when {
                n.endsWith(".png") -> "image/png"
                n.endsWith(".webp") -> "image/webp"
                n.endsWith(".opus") -> "audio/ogg"
                n.endsWith(".m4a") -> "audio/mp4"
                else -> null
            }
        }
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Solo lectura")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = throw UnsupportedOperationException("Solo lectura")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = throw UnsupportedOperationException("Solo lectura")
}
