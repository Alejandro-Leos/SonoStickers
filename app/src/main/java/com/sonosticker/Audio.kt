package com.sonosticker

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/** Extrae el audio de un tramo del video y lo guarda como Opus (Ogg) o AAC (M4A). */
object Audio {
    private const val RATE = 48000

    fun encode(ctx: Context, uri: Uri, startUs: Long, endUs: Long, out: File, ext: String) {
        val pcm = decode(ctx, uri, startUs, endUs)
        if (ext == "m4a") writeAac(pcm, out) else writeOpus(pcm, out)
    }

    // ---------- 1. Decodificar el audio del video a PCM mono 48 kHz ----------
    private fun decode(ctx: Context, uri: Uri, startUs: Long, endUs: Long): ShortArray {
        val ex = MediaExtractor()
        var dec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var idx = -1
            for (i in 0 until ex.trackCount) {
                val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (m.startsWith("audio/")) { idx = i; break }
            }
            if (idx < 0) throw IllegalStateException("Este video no tiene audio.")
            ex.selectTrack(idx)
            val fmt = ex.getTrackFormat(idx)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val d = MediaCodec.createDecoderByType(mime)
            dec = d
            d.configure(fmt, null, null, 0)
            d.start()

            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val raw = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var firstPts = -1L
            val deadline = System.nanoTime() + 60_000_000_000L

            while (!outDone) {
                if (System.nanoTime() > deadline) throw IllegalStateException("Se agotó el tiempo de lectura del audio.")
                if (!inDone) {
                    val i = d.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = d.getInputBuffer(i)!!
                        val n = ex.readSampleData(b, 0)
                        val t = ex.sampleTime
                        if (n < 0 || t > endUs) {
                            d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            d.queueInputBuffer(i, 0, n, t, 0)
                            ex.advance()
                        }
                    }
                }
                val o = d.dequeueOutputBuffer(info, 10000)
                if (o >= 0) {
                    if (info.size > 0) {
                        val ob = d.getOutputBuffer(o)!!
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        if (firstPts < 0) firstPts = info.presentationTimeUs
                        val arr = ByteArray(info.size)
                        ob.get(arr)
                        raw.write(arr)
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    d.releaseOutputBuffer(o, false)
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = d.outputFormat
                    rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }

            val bytes = raw.toByteArray()
            val shorts = ShortArray(bytes.size / 2)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

            val frames = shorts.size / ch
            val offset = (((startUs - firstPts).coerceAtLeast(0L)) * rate / 1_000_000L).toInt()
            val want = ((endUs - startUs) * rate / 1_000_000L).toInt()
            val n = min(want, (frames - offset).coerceAtLeast(0))
            if (n <= 0) throw IllegalStateException("No se pudo extraer el audio de ese tramo.")

            val mono = FloatArray(n) { i ->
                var s = 0f
                for (c in 0 until ch) s += shorts[(offset + i) * ch + c]
                s / ch
            }
            val outN = (n.toLong() * RATE / rate).toInt()
            return ShortArray(outN) { i ->
                val pos = i.toDouble() * rate / RATE
                val i0 = pos.toInt()
                val fr = (pos - i0).toFloat()
                val a = mono[min(i0, n - 1)]
                val b = mono[min(i0 + 1, n - 1)]
                (a + (b - a) * fr).toInt().coerceIn(-32768, 32767).toShort()
            }
        } finally {
            try { dec?.stop() } catch (e: Exception) {}
            try { dec?.release() } catch (e: Exception) {}
            ex.release()
        }
    }

    // ---------- 2a. Opus: paquetes crudos del codificador + Ogg escrito a mano ----------
    private fun writeOpus(pcm: ShortArray, out: File) {
        val enc = try {
            MediaCodec.createEncoderByType("audio/opus")
        } catch (e: Exception) {
            throw IllegalStateException("Este teléfono no tiene codificador Opus.")
        }
        val packets = ArrayList<ByteArray>()
        var preSkip = 312
        try {
            val ef = MediaFormat.createAudioFormat("audio/opus", RATE, 1)
            ef.setInteger(MediaFormat.KEY_BIT_RATE, 32000)
            enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var sentEos = false
            var done = false
            val deadline = System.nanoTime() + 60_000_000_000L
            while (!done) {
                if (System.nanoTime() > deadline) throw IllegalStateException("Tiempo de conversión excedido.")
                if (!sentEos) {
                    val i = enc.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = enc.getInputBuffer(i)!!
                        b.clear()
                        val sb = b.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val n = minOf(960, sb.remaining(), pcm.size - pos)
                        val ts = pos * 1_000_000L / RATE
                        if (n <= 0) {
                            enc.queueInputBuffer(i, 0, 0, ts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEos = true
                        } else {
                            sb.put(pcm, pos, n)
                            enc.queueInputBuffer(i, 0, n * 2, ts, 0)
                            pos += n
                        }
                    }
                }
                val o = enc.dequeueOutputBuffer(info, 10000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val csd = enc.outputFormat.getByteBuffer("csd-0")
                    if (csd != null && csd.remaining() >= 19 && csd.get(csd.position()).toInt() == 'O'.code) {
                        preSkip = csd.duplicate().order(ByteOrder.LITTLE_ENDIAN).getShort(csd.position() + 10).toInt() and 0xFFFF
                    }
                } else if (o >= 0) {
                    val ob = enc.getOutputBuffer(o)!!
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val arr = ByteArray(info.size)
                        ob.get(arr)
                        packets.add(arr)
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true
                    enc.releaseOutputBuffer(o, false)
                }
            }
        } finally {
            try { enc.stop() } catch (e: Exception) {}
            try { enc.release() } catch (e: Exception) {}
        }
        if (packets.isEmpty()) throw IllegalStateException("Audio Opus incompleto.")
        val bytes = Ogg.build(packets, preSkip)
        if (bytes.size > 256000) throw IllegalStateException("Audio demasiado largo.")
        out.writeBytes(bytes)
    }

    // ---------- 2b. AAC en M4A, sin lista de edición ----------
    private fun writeAac(pcm: ShortArray, out: File) {
        val enc = MediaCodec.createEncoderByType("audio/mp4a-latm")
        var mm: MediaMuxer? = null
        var started = false
        try {
            val f = MediaFormat.createAudioFormat("audio/mp4a-latm", RATE, 1)
            f.setInteger(MediaFormat.KEY_BIT_RATE, 64000)
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            if (out.exists()) out.delete()
            val m = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mm = m
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var sentEos = false
            var done = false
            var track = -1
            val deadline = System.nanoTime() + 60_000_000_000L
            while (!done) {
                if (System.nanoTime() > deadline) throw IllegalStateException("Tiempo de conversión excedido.")
                if (!sentEos) {
                    val i = enc.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = enc.getInputBuffer(i)!!
                        b.clear()
                        val sb = b.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val n = minOf(1024, sb.remaining(), pcm.size - pos)
                        val ts = pos * 1_000_000L / RATE
                        if (n <= 0) {
                            enc.queueInputBuffer(i, 0, 0, ts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEos = true
                        } else {
                            sb.put(pcm, pos, n)
                            enc.queueInputBuffer(i, 0, n * 2, ts, 0)
                            pos += n
                        }
                    }
                }
                val o = enc.dequeueOutputBuffer(info, 10000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = m.addTrack(enc.outputFormat)
                    m.start()
                    started = true
                } else if (o >= 0) {
                    val ob = enc.getOutputBuffer(o)!!
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && info.size > 0 && started) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        m.writeSampleData(track, ob, info)
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true
                    enc.releaseOutputBuffer(o, false)
                }
            }
        } finally {
            try { enc.stop() } catch (e: Exception) {}
            try { enc.release() } catch (e: Exception) {}
            try { if (started) mm?.stop() } catch (e: Exception) {}
            try { mm?.release() } catch (e: Exception) {}
        }
        if (out.length() > 255000) throw IllegalStateException("Audio demasiado largo.")
        removeEdits(out)
    }

    /** Renombra la caja 'edts' (lista de edición) a 'free' dentro de moov/trak. */
    private fun removeEdits(f: File) {
        RandomAccessFile(f, "rw").use { r ->
            fun boxes(start: Long, end: Long, visit: (String, Long, Long) -> Unit) {
                var p = start
                while (p + 8 <= end) {
                    r.seek(p)
                    val s32 = r.readInt().toLong() and 0xFFFFFFFFL
                    val t = ByteArray(4)
                    r.readFully(t)
                    var size = s32
                    val hdr = if (s32 == 1L) 16 else 8
                    if (s32 == 1L) size = r.readLong() else if (s32 == 0L) size = end - p
                    if (size < hdr) break
                    visit(String(t, Charsets.US_ASCII), p, size)
                    p += size
                }
            }
            val len = r.length()
            boxes(0, len) { t1, o1, s1 ->
                if (t1 == "moov") {
                    boxes(o1 + 8, o1 + s1) { t2, o2, s2 ->
                        if (t2 == "trak") {
                            boxes(o2 + 8, o2 + s2) { t3, o3, _ ->
                                if (t3 == "edts") {
                                    r.seek(o3 + 4)
                                    r.write("free".toByteArray(Charsets.US_ASCII))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Escritor de Ogg Opus: una página por paquete, como hace la app original. */
object Ogg {
    private val table = IntArray(256).also { t ->
        for (i in 0 until 256) {
            var r = i shl 24
            for (k in 0 until 8) {
                r = if ((r and Int.MIN_VALUE) != 0) (r shl 1) xor 0x04C11DB7 else (r shl 1)
            }
            t[i] = r
        }
    }

    private fun crc(a: ByteArray, init: Int): Int {
        var c = init
        for (b in a) c = (c shl 8) xor table[((c ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
        return c
    }

    /** Muestras (a 48 kHz) que contiene un paquete Opus, según su byte TOC. */
    fun samples(p: ByteArray): Int {
        if (p.isEmpty()) return 0
        val toc = p[0].toInt() and 0xFF
        val cfg = toc shr 3
        val one = when {
            cfg < 12 -> intArrayOf(480, 960, 1920, 2880)[cfg and 3]
            cfg < 16 -> if ((cfg and 1) == 0) 480 else 960
            else -> intArrayOf(120, 240, 480, 960)[cfg and 3]
        }
        val frames = when (toc and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (p.size > 1) (p[1].toInt() and 0x3F) else 0
        }
        return one * frames
    }

    fun build(packets: List<ByteArray>, preSkip: Int): ByteArray {
        val serial = java.util.Random().nextInt()
        val out = ByteArrayOutputStream()
        var seq = 0

        fun page(type: Int, granule: Long, data: ByteArray) {
            val segs = data.size / 255 + 1
            if (segs > 255) throw IllegalStateException("Paquete Opus demasiado largo.")
            val h = ByteBuffer.allocate(27 + segs).order(ByteOrder.LITTLE_ENDIAN)
            h.put("OggS".toByteArray(Charsets.US_ASCII))
            h.put(0.toByte())
            h.put(type.toByte())
            h.putLong(granule)
            h.putInt(serial)
            h.putInt(seq++)
            h.putInt(0)
            h.put(segs.toByte())
            var rem = data.size
            for (i in 0 until segs) {
                val v = min(255, rem)
                h.put(v.toByte())
                rem -= v
            }
            val head = h.array()
            val c = crc(data, crc(head, 0))
            ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).putInt(22, c)
            out.write(head)
            out.write(data)
        }

        val oh = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
        oh.put("OpusHead".toByteArray(Charsets.US_ASCII))
        oh.put(1.toByte())
        oh.put(1.toByte())
        oh.putShort(preSkip.toShort())
        oh.putInt(48000)
        oh.putShort(0.toShort())
        oh.put(0.toByte())
        page(2, 0L, oh.array())

        val vendor = "SonoSticker".toByteArray(Charsets.US_ASCII)
        val ot = ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN)
        ot.put("OpusTags".toByteArray(Charsets.US_ASCII))
        ot.putInt(vendor.size)
        ot.put(vendor)
        ot.putInt(0)
        page(0, 0L, ot.array())

        var granule = 0L
        for ((i, p) in packets.withIndex()) {
            granule += samples(p)
            page(if (i == packets.size - 1) 4 else 0, granule, p)
        }
        return out.toByteArray()
    }
}
