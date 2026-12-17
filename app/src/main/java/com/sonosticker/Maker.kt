package com.sonosticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Convierte un tramo de video en sticker WebP animado (512x512, <= 500 KB) y, si se pide, su audio Opus. */
object Maker {
    const val S = 512
    private const val BASE_FPS = 15
    private const val FRAME_BYTES = S * S * 4
    // (cada cuántos fotogramas se toma uno, calidad). Si pesa de más, baja FPS y calidad.
    private val attempts = listOf(1 to 70, 1 to 50, 1 to 35, 2 to 45, 2 to 30, 2 to 20, 3 to 30)

    fun make(
        ctx: Context, uri: Uri, startMs: Long, endMs: Long,
        soundExt: String?, cover: Boolean, cancelled: () -> Boolean, say: (String) -> Unit
    ): Made {
        val out = File(ctx.cacheDir, "made")
        out.deleteRecursively()
        out.mkdirs()
        val raw = File(out, "frames.raw")
        say("Leyendo video…")
        val extracted = extractFrames(ctx, uri, startMs, endMs, cover, raw, cancelled, say)
        val count = extracted.first
        val tray = extracted.second
        try {
            val webp = File(out, "sticker.webp")
            val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
            // Recortado: imagen opaca (solo VP8, como la app original). Completo: con transparencia.
            bmp.setHasAlpha(!cover)
            val buf = ByteArray(FRAME_BYTES)
            val px = IntArray(S * S)
            var done = false
            var variant = 0
            for ((i, a) in attempts.withIndex()) {
                if (cancelled()) throw java.util.concurrent.CancellationException("Cancelado")
                val step = a.first
                val q = a.second
                say("Comprimiendo (${i + 1}/${attempts.size})…")
                val frames = ArrayList<ByteArray>()
                RandomAccessFile(raw, "r").use { f ->
                    var n = 0
                    while (n < count) {
                        f.seek(n.toLong() * FRAME_BYTES)
                        f.readFully(buf)
                        ByteBuffer.wrap(buf).asIntBuffer().get(px)
                        bmp.setPixels(px, 0, S, 0, 0, S, S)
                        frames.add(Webp.encodeFrame(bmp, q))
                        n += step
                    }
                }
                val ms = 1000 * step / BASE_FPS
                Webp.mux(frames, S, S, ms, !cover, variant, webp)
                // Se comprueba con el decodificador del propio teléfono; si no lo acepta, se prueban otras variantes.
                var err = decodeError(webp)
                var v = variant + 1
                while (err != null && v < Webp.VARIANTS) {
                    Webp.mux(frames, S, S, ms, !cover, v, webp)
                    err = decodeError(webp)
                    if (err == null) variant = v
                    v++
                }
                if (err != null) {
                    throw IllegalStateException("Android no puede leer el WebP creado ($err). Fotograma: ${Webp.describe(frames[0])}")
                }
                if (webp.length() <= 500 * 1024) { done = true; break }
            }
            if (!done) throw IllegalStateException("Supera 500 KB. Elige un tramo más corto.")

            var sound: File? = null
            if (soundExt != null) {
                say("Procesando audio…")
                sound = File(out, "sound.$soundExt")
                Audio.encode(ctx, uri, startMs * 1000, endMs * 1000, sound, soundExt)
            }
            return Made(webp, sound, soundExt ?: "", tray, ((webp.length() + 1023) / 1024).toInt())
        } finally {
            raw.delete()
        }
    }

    private fun decodeError(f: File): String? {
        return try {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f))
            if (d is AnimatedImageDrawable) d.stop()
            null
        } catch (e: Exception) {
            e.javaClass.simpleName + ": " + (e.message ?: "")
        }
    }

    private fun extractFrames(
        ctx: Context, uri: Uri, startMs: Long, endMs: Long, cover: Boolean,
        raw: File, cancelled: () -> Boolean, say: (String) -> Unit
    ): Pair<Int, Bitmap> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt()
                ?: throw IllegalStateException("No pude leer el video.")
            val vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt()
                ?: throw IllegalStateException("No pude leer el video.")
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            val w = if (rot == 90 || rot == 270) vh else vw
            val h = if (rot == 90 || rot == 270) vw else vh
            val k = if (cover) S.toFloat() / minOf(w, h) else S.toFloat() / maxOf(w, h)
            val sw = maxOf(2, (w * k).roundToInt())
            val sh = maxOf(2, (h * k).roundToInt())
            val total = ((endMs - startMs) * BASE_FPS / 1000).toInt().coerceAtLeast(2)

            val canvasBmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
            val c = Canvas(canvasBmp)
            val px = IntArray(S * S)
            val bb = ByteBuffer.allocate(FRAME_BYTES)
            var tray: Bitmap? = null
            var good = 0

            FileOutputStream(raw).use { fos ->
                for (i in 0 until total) {
                    if (cancelled()) throw java.util.concurrent.CancellationException("Cancelado")
                    say("Extrayendo fotogramas ${i + 1}/$total…")
                    val tUs = startMs * 1000 + i * 1_000_000L / BASE_FPS
                    var fr: Bitmap? = try {
                        r.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST, sw, sh)
                    } catch (e: Exception) { null }
                    if (fr == null) {
                        val big = try { r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST) } catch (e: Exception) { null }
                        if (big != null) {
                            fr = Bitmap.createScaledBitmap(big, sw, sh, true)
                            if (fr !== big) big.recycle()
                        }
                    }
                    if (fr != null) {
                        good++
                        canvasBmp.eraseColor(Color.TRANSPARENT)
                        c.drawBitmap(fr, (S - fr.width) / 2f, (S - fr.height) / 2f, null)
                        fr.recycle()
                        canvasBmp.getPixels(px, 0, S, 0, 0, S, S)
                    } else if (good == 0) {
                        canvasBmp.eraseColor(Color.TRANSPARENT)
                        canvasBmp.getPixels(px, 0, S, 0, 0, S, S)
                    }
                    // si un fotograma falla, se repite el anterior (px conserva el último bueno)
                    bb.clear()
                    bb.asIntBuffer().put(px)
                    fos.write(bb.array())
                    if (tray == null && good > 0) tray = Bitmap.createScaledBitmap(canvasBmp, 96, 96, true)
                }
            }
            if (good == 0) throw IllegalStateException("No pude leer imagen de ese video. Prueba con otro video (MP4).")
            return Pair(total, tray!!)
        } finally {
            r.release()
        }
    }
}
