package com.sonosticker

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView

class EditorActivity : Activity() {
    private val MIN = 500L
    private val MAX = 9800L

    private var uri: Uri? = null
    private var targetPack: String? = null
    private var durMs = 0L
    private var startMs = 0L
    private var endMs = 0L
    private var cover = true
    private var soundMode = 0 // 0 = Opus, 1 = M4A, 2 = sin audio
    private var busy = false
    private var made: Made? = null
    private var emoji = "😊"

    private var vv: VideoView? = null
    private var status: TextView? = null
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val loop = object : Runnable {
        override fun run() {
            val v = vv
            if (v != null && v.isPlaying && v.currentPosition >= endMs) v.seekTo(startMs.toInt())
            handler.postDelayed(this, 60)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        targetPack = intent.getStringExtra("pack")
        uri = intent.data ?: intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val u = uri
        if (u == null) {
            Toast.makeText(this, "No llegó ningún video.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        try {
            val r = MediaMetadataRetriever()
            r.setDataSource(this, u)
            durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
            r.release()
        } catch (e: Exception) {
            durMs = 0L
        }
        if (durMs < MIN) {
            Toast.makeText(this, "No pude leer ese video o es demasiado corto.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        startMs = 0L
        endMs = minOf(durMs, 6000L)
        showEdit()
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        player?.release()
        super.onDestroy()
    }

    private fun fmt(ms: Long) = String.format("%.1f s", ms / 1000.0)

    private fun showEdit() {
        handler.removeCallbacks(loop)
        val u = uri ?: return
        page {
            addView(label("Nuevo sticker", 24f, bold = true))

            val v = VideoView(this@EditorActivity)
            val box = FrameLayout(this@EditorActivity)
            box.background = flat(Pal.soft)
            val vlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(300))
            vlp.topMargin = dp(14)
            box.layoutParams = vlp
            box.addView(v, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
            v.setVideoURI(u)
            v.setOnPreparedListener { mp ->
                mp.isLooping = false
                v.seekTo(startMs.toInt())
                v.start()
            }
            vv = v
            addView(box)

            val info = label("", 13f, Pal.muted)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(12)
            info.layoutParams = lp
            addView(info)

            val sbStart = SeekBar(this@EditorActivity)
            val sbEnd = SeekBar(this@EditorActivity)
            sbStart.max = (durMs / 100).toInt()
            sbEnd.max = (durMs / 100).toInt()

            fun paint() {
                sbStart.progress = (startMs / 100).toInt()
                sbEnd.progress = (endMs / 100).toInt()
                info.text = "Inicio ${fmt(startMs)}  ·  Fin ${fmt(endMs)}  ·  Dura ${fmt(endMs - startMs)}"
            }

            fun changed(fromStart: Boolean, p: Int) {
                var s = startMs
                var e = endMs
                if (fromStart) {
                    s = p * 100L
                    if (e - s > MAX) e = s + MAX
                    if (e - s < MIN) e = minOf(durMs, s + MIN)
                    if (e - s < MIN) s = e - MIN
                } else {
                    e = p * 100L
                    if (e - s > MAX) s = e - MAX
                    if (e - s < MIN) s = maxOf(0L, e - MIN)
                    if (e - s < MIN) e = s + MIN
                }
                startMs = maxOf(0L, s)
                endMs = minOf(durMs, e)
                paint()
                vv?.seekTo(startMs.toInt())
            }

            fun listener(fromStart: Boolean) = object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, user: Boolean) {
                    if (user) changed(fromStart, p)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            }
            sbStart.setOnSeekBarChangeListener(listener(true))
            sbEnd.setOnSeekBarChangeListener(listener(false))
            addView(sbStart)
            addView(sbEnd)
            paint()

            addView(label("Formato", 13f, Pal.muted, true))
            addView(segmented(listOf("1:1 recortado", "9:16 completo"), if (cover) 0 else 1) { cover = (it == 0) })
            addView(spacer(8))
            addView(label("Sonido", 13f, Pal.muted, true))
            addView(segmented(listOf("Opus", "M4A", "Sin audio"), soundMode) { soundMode = it })
            addView(spacer(8))
            addView(label("Emoji", 13f, Pal.muted, true))
            val et = EditText(this@EditorActivity)
            et.setText(emoji)
            et.setSingleLine()
            et.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(8))
            et.background = flat(Pal.soft, 12)
            et.setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(et)

            val st = label("", 13f, Pal.muted)
            val slp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            slp.topMargin = dp(12)
            st.layoutParams = slp
            status = st
            addView(button("Crear sticker") {
                emoji = et.text.toString().ifBlank { "😊" }
                create()
            })
            addView(st)
        }
        handler.post(loop)
    }

    private fun create() {
        if (busy) return
        val u = uri ?: return
        busy = true
        vv?.pause()
        status?.text = "Procesando…"
        val s = startMs
        val e = endMs
        val soundExt: String? = when (soundMode) { 0 -> "opus"; 1 -> "m4a"; else -> null }
        val cv = cover
        Thread {
            try {
                val r = Maker.make(this, u, s, e, soundExt, cv) { msg -> runOnUiThread { status?.text = msg } }
                runOnUiThread {
                    busy = false
                    made = r
                    showResult()
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    busy = false
                    status?.text = ex.message ?: "No se pudo crear el sticker."
                }
            }
        }.start()
    }

    private fun showResult() {
        handler.removeCallbacks(loop)
        val m = made ?: return
        page {
            addView(label("Tu sticker", 24f, bold = true))
            val iv = ImageView(this@EditorActivity)
            iv.background = flat(Pal.soft)
            val ilp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(300))
            ilp.topMargin = dp(14)
            iv.layoutParams = ilp
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            var anim: AnimatedImageDrawable? = null
            try {
                val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(m.webp))
                iv.setImageDrawable(d)
                if (d is AnimatedImageDrawable) {
                    d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    d.start()
                    anim = d
                }
            } catch (ex: Exception) {
                val msg = "No se puede mostrar el sticker: ${ex.javaClass.simpleName}: ${ex.message}"
                Toast.makeText(this@EditorActivity, msg, Toast.LENGTH_LONG).show()
                addView(label(msg, 12f, Pal.ink))
            }
            addView(iv)
            addView(label("${m.kb} KB · ${if (m.sound != null) "con sonido (${m.soundExt})" else "sin sonido"}", 13f, Pal.muted))

            val a = anim
            val snd = m.sound
            if (snd != null) {
                addView(button("Escuchar", false) {
                    try {
                        player?.release()
                        val mp = MediaPlayer()
                        mp.setDataSource(snd.path)
                        mp.prepare()
                        a?.stop()
                        a?.start()
                        mp.start()
                        player = mp
                    } catch (ex: Exception) {
                        Toast.makeText(this@EditorActivity, "No se pudo reproducir el audio", Toast.LENGTH_SHORT).show()
                    }
                })
            }
            addView(button("Guardar en un pack") { choosePack() })
            addView(button("Volver a editar", false) { showEdit() })
        }
    }

    private fun choosePack() {
        val direct = targetPack
        if (direct != null && Store.get(direct) != null) {
            saveTo(direct)
            return
        }
        val packs = Store.all()
        val names = packs.map { it.name } + "＋ Nuevo pack"
        AlertDialog.Builder(this)
            .setTitle("¿En qué pack?")
            .setItems(names.toTypedArray()) { _, i ->
                if (i < packs.size) saveTo(packs[i].id) else askNewPack()
            }
            .show()
    }

    private fun askNewPack() {
        val et = EditText(this)
        et.hint = "Nombre del pack"
        et.setSingleLine()
        et.setPadding(dp(20), dp(16), dp(20), dp(16))
        AlertDialog.Builder(this)
            .setTitle("Nuevo pack")
            .setView(et)
            .setPositiveButton("Crear") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) saveTo(Store.createPack(n).id)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun saveTo(packId: String) {
        val m = made ?: return
        try {
            Store.addSticker(packId, emoji, m)
            startActivity(Intent(this, PackActivity::class.java).putExtra("pack", packId))
            finish()
        } catch (ex: Exception) {
            Toast.makeText(this, ex.message ?: "No se pudo guardar", Toast.LENGTH_LONG).show()
        }
    }
}
