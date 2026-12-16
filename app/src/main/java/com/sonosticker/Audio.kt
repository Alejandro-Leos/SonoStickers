package com.sonosticker

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/** Extrae el audio de un tramo del video y lo guarda como Opus dentro de un contenedor Ogg. */
object Audio {
    private const val RATE = 48000

    fun encode(ctx: Context, uri: Uri, startUs: Long, endUs: Long, out: File) {
        val pcm = decode(ctx, uri, startUs, endUs)
        writeOpus(pcm, out)
    }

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

            while (!outDone) {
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

    private fun writeOpus(pcm: ShortArray, out: File) {
        val bytes = ByteArray(pcm.size * 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm)

        val enc = try {
            MediaCodec.createEncoderByType("audio/opus")
        } catch (e: Exception) {
            throw IllegalStateException("Este teléfono no tiene codificador Opus.")
        }
        var mux: MediaMuxer? = null
        var muxStarted = false
        try {
            val ef = MediaFormat.createAudioFormat("audio/opus", RATE, 1)
            ef.setInteger(MediaFormat.KEY_BIT_RATE, 32000)
            enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            if (out.exists()) out.delete()
            val mm = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
            mux = mm

            fun pts(pos: Int): Long = pos / 2L * 1_000_000L / RATE
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var sentEos = false
            var done = false
            var track = -1

            while (!done) {
                if (!sentEos) {
                    val i = enc.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = enc.getInputBuffer(i)!!
                        b.clear()
                        val n = min(b.remaining(), bytes.size - pos) and 1.inv()
                        if (n <= 0) {
                            enc.queueInputBuffer(i, 0, 0, pts(pos), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEos = true
                        } else {
                            b.put(bytes, pos, n)
                            enc.queueInputBuffer(i, 0, n, pts(pos), 0)
                            pos += n
                        }
                    }
                }
                val o = enc.dequeueOutputBuffer(info, 10000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mm.addTrack(enc.outputFormat)
                    mm.start()
                    muxStarted = true
                } else if (o >= 0) {
                    val ob = enc.getOutputBuffer(o)!!
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && info.size > 0 && muxStarted) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        mm.writeSampleData(track, ob, info)
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true
                    enc.releaseOutputBuffer(o, false)
                }
            }
        } finally {
            try { enc.stop() } catch (e: Exception) {}
            try { enc.release() } catch (e: Exception) {}
            try { if (muxStarted) mux?.stop() } catch (e: Exception) {}
            try { mux?.release() } catch (e: Exception) {}
        }
    }
}
