package com.sonosticker

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/** Une fotogramas WebP sueltos en un único WebP animado (contenedor RIFF: VP8X + ANIM + ANMF). */
object Webp {
    /** Cuántas variantes de empaquetado puede probar la app hasta que Android acepte el archivo. */
    const val VARIANTS = 5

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

    private fun fourcc(f: ByteArray, p: Int) = String(f, p, 4, Charsets.US_ASCII)

    private fun chunkLen(f: ByteArray, p: Int) =
        (f[p + 4].toInt() and 255) or ((f[p + 5].toInt() and 255) shl 8) or
            ((f[p + 6].toInt() and 255) shl 16) or ((f[p + 7].toInt() and 255) shl 24)

    /** Resumen de los chunks de un WebP, para diagnóstico. */
    fun describe(f: ByteArray): String {
        if (f.size < 20) return "archivo de ${f.size} bytes"
        val sb = StringBuilder()
        sb.append(fourcc(f, 0)).append("/").append(fourcc(f, 8)).append(": ")
        var p = 12
        while (p + 8 <= f.size) {
            val len = chunkLen(f, p)
            sb.append(fourcc(f, p)).append("(").append(len).append(") ")
            p += 8 + len + (len and 1)
        }
        return sb.toString().trim()
    }

    /**
     * Devuelve los chunks de imagen de un WebP estático.
     * modo 0: solo ALPH, VP8 y VP8L (lo que admite un fotograma animado)
     * modo 1: todo menos VP8X
     * modo 2: solo VP8 y VP8L (sin transparencia)
     */
    private fun imageChunks(f: ByteArray, mode: Int): ByteArray {
        if (f.size < 20 || fourcc(f, 0) != "RIFF" || fourcc(f, 8) != "WEBP") {
            throw IllegalStateException("Fotograma WebP inválido")
        }
        val o = ByteArrayOutputStream()
        var p = 12
        while (p + 8 <= f.size) {
            val id = fourcc(f, p)
            val len = chunkLen(f, p)
            val total = 8 + len + (len and 1)
            val end = minOf(p + total, f.size)
            val keep = when (mode) {
                0 -> id == "ALPH" || id == "VP8 " || id == "VP8L"
                1 -> id != "VP8X"
                else -> id == "VP8 " || id == "VP8L"
            }
            if (keep) {
                o.write(f, p, end - p)
                if (((end - p) and 1) == 1) o.write(0)
            }
            p += total
        }
        return o.toByteArray()
    }

    fun mux(frames: List<ByteArray>, w: Int, h: Int, durations: IntArray, alpha: Boolean, variant: Int, out: File) {
        val chunkMode = when (variant) { 3 -> 1; 4 -> 2; else -> 0 }
        val anmfFlags = when (variant) { 0, 3 -> 1; 1, 4 -> 0; else -> 2 }
        val bg = if (variant == 2) -1 else 0
        val useAlpha = alpha && variant != 4

        val body = ByteArrayOutputStream()
        tag(body, "WEBP")
        tag(body, "VP8X"); le(body, 10, 4)
        body.write(if (useAlpha) 0x12 else 0x02) // animación (+ alfa si hay)
        le(body, 0, 3); le(body, w - 1, 3); le(body, h - 1, 3)
        tag(body, "ANIM"); le(body, 6, 4)
        le(body, bg, 4)  // color de fondo
        le(body, 0, 2)   // repeticiones: 0 = infinito
        for ((fi, f) in frames.withIndex()) {
            val c = imageChunks(f, chunkMode)
            tag(body, "ANMF"); le(body, 16 + c.size, 4)
            le(body, 0, 3); le(body, 0, 3)
            le(body, w - 1, 3); le(body, h - 1, 3)
            le(body, durations[fi], 3)
            body.write(anmfFlags)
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
