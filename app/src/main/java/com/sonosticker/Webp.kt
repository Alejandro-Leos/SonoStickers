package com.sonosticker

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/** Une fotogramas WebP sueltos en un único WebP animado (contenedor RIFF: VP8X + ANIM + ANMF). */
object Webp {
    fun encodeFrame(b: Bitmap, quality: Int): ByteArray {
        val o = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, o)
        return o.toByteArray()
    }

    private fun le(o: ByteArrayOutputStream, v: Int, n: Int) {
        for (i in 0 until n) o.write((v shr (8 * i)) and 0xFF)
    }

    private fun tag(o: ByteArrayOutputStream, s: String) {
        o.write(s.toByteArray(Charsets.US_ASCII))
    }

    /** Devuelve los chunks de imagen (ALPH, VP8...) de un WebP estático, sin la cabecera VP8X. */
    private fun imageChunks(f: ByteArray): ByteArray {
        if (f.size < 20 || String(f, 0, 4, Charsets.US_ASCII) != "RIFF" || String(f, 8, 4, Charsets.US_ASCII) != "WEBP") {
            throw IllegalStateException("Fotograma WebP inválido")
        }
        val o = ByteArrayOutputStream()
        var p = 12
        while (p + 8 <= f.size) {
            val id = String(f, p, 4, Charsets.US_ASCII)
            val len = (f[p + 4].toInt() and 255) or ((f[p + 5].toInt() and 255) shl 8) or
                ((f[p + 6].toInt() and 255) shl 16) or ((f[p + 7].toInt() and 255) shl 24)
            val total = 8 + len + (len and 1)
            val end = minOf(p + total, f.size)
            if (id != "VP8X") {
                o.write(f, p, end - p)
                if (((end - p) and 1) == 1) o.write(0)
            }
            p += total
        }
        return o.toByteArray()
    }

    fun mux(frames: List<ByteArray>, w: Int, h: Int, frameMs: Int, alpha: Boolean, out: File) {
        val body = ByteArrayOutputStream()
        tag(body, "WEBP")
        tag(body, "VP8X"); le(body, 10, 4)
        body.write(if (alpha) 0x12 else 0x02) // animación (+ alfa si hay)
        le(body, 0, 3); le(body, w - 1, 3); le(body, h - 1, 3)
        tag(body, "ANIM"); le(body, 6, 4)
        le(body, 0, 4) // color de fondo
        le(body, 0, 2) // repeticiones: 0 = infinito
        for (f in frames) {
            val c = imageChunks(f)
            tag(body, "ANMF"); le(body, 16 + c.size, 4)
            le(body, 0, 3); le(body, 0, 3)
            le(body, w - 1, 3); le(body, h - 1, 3)
            le(body, frameMs, 3)
            body.write(1) // liberar al fondo, mezcla alfa
            body.write(c)
            if ((c.size and 1) == 1) body.write(0)
        }
        FileOutputStream(out).use { fos ->
            val head = ByteArrayOutputStream()
            tag(head, "RIFF"); le(head, body.size(), 4)
            fos.write(head.toByteArray())
            fos.write(body.toByteArray())
        }
    }
}
