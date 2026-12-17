package com.sonosticker

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.util.concurrent.CancellationException
import kotlin.math.roundToInt

class EditorActivity : Activity() {
    private val MIN = 500L
    private val MAX = 9800L

    private var uri: Uri? = null
    private var targetPack: String? = null
    private var durMs = 0L
    private var startMs = 0L
    private var endMs = 0L
    private var cover = true
    private var fps = 15
    private var fpsOptions: List<Int> = listOf(15)
    private var fpsHint: TextView? = null
    private var soundOn = true
    private var soundFmt = 0 // 0 = Opus, 1 = M4A
    private var emoji = "😊"
    private var made: Made? = null
    private var busy = false

    @Volatile
    private var cancel = false

    private var vv: VideoView? = null
    private var timeLabel: TextView? = null
    private var emojiEt: EditText? = null
    private var progressDlg: Dialog? = null
    private var progressTv: TextView? = null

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
            val cap = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
            val count = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toFloatOrNull()
            val src = cap ?: (if (count != null && durMs > 0L) count * 1000f / durMs else 30f)
            val o = ArrayList<Int>()
            o.add(15)
            if (src >= 16f && src < 28.5f) o.add(src.roundToInt())
            if (src >= 28.5f) o.add(30)
            if (src >= 58.5f) o.add(60)
            fpsOptions = o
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
        Player.stop()
        super.onDestroy()
    }

    private fun fmt(ms: Long) = String.format("%.1f s", ms / 1000.0)

    private fun hintFor(f: Int): String = when {
        f <= 15 -> "Equilibrio entre fluidez y peso. Es lo más rápido de crear."
        f < 28 -> "Velocidad original del video."
        f < 59 -> "Más fluido. Tarda más en crearse y pesa más; si pasa de 500 KB, la app baja los fotogramas sola."
        else -> "Muy fluido, pero 500 KB solo alcanzan para tramos muy cortos (1 o 2 s). Si pasa del límite, la app baja los fotogramas sola."
    }

    private fun updateTime() {
        timeLabel?.text = fmt(startMs) + "  →  " + fmt(endMs) + "   ·   " + fmt(endMs - startMs)
    }

    // ---------------- Pantalla 1: edición ----------------
    private fun showEdit() {
        handler.removeCallbacks(loop)
        val u = uri ?: return
        scaffold {
            backRow("Cancelar") { finish() }
            largeTitle("Nuevo sticker")

            val card = FrameLayout(this@EditorActivity)
            card.background = rounded(Pal.fill, 20)
            val v = VideoView(this@EditorActivity)
            card.addView(v, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
            v.setVideoURI(u)
            v.setOnPreparedListener { mp ->
                mp.isLooping = false
                v.seekTo(startMs.toInt())
                v.start()
            }
            v.setOnClickListener { if (v.isPlaying) v.pause() else v.start() }
            vv = v
            addView(card, lp(MATCH, dp(340), bottom = dp(16)))

            sectionLabel("Recorte")
            group {
                val box = LinearLayout(context)
                box.orientation = LinearLayout.VERTICAL
                box.setPadding(dp(16), dp(14), dp(16), dp(10))
                val tl = label("", 15f, Pal.ink, 1)
                timeLabel = tl
                box.addView(tl)
                val bar = RangeBar(context)
                bar.max = durMs
                bar.start = startMs
                bar.end = endMs
                bar.minSpan = MIN
                bar.maxSpan = MAX
                bar.onChange = { s, e, fromStart ->
                    startMs = s
                    endMs = e
                    updateTime()
                    vv?.seekTo((if (fromStart) s else maxOf(s, e - 1200L)).toInt())
                }
                box.addView(bar, lp(MATCH, dp(44), top = dp(6)))
                addView(box)
                updateTime()
            }

            sectionLabel("Formato")
            group {
                val box = LinearLayout(context)
                box.setPadding(dp(12), dp(12), dp(12), dp(12))
                box.addView(
                    segmented(listOf("Recortado 1:1", "Completo 9:16"), if (cover) 0 else 1) { cover = (it == 0) },
                    LinearLayout.LayoutParams(MATCH, WRAP)
                )
                addView(box)
            }
            val fhint = label("Recortado llena todo el sticker. Completo conserva la imagen entera con bordes transparentes.", 12f, Pal.muted)
            fhint.setPadding(dp(16), 0, dp(16), dp(16))
            addView(fhint, lp(MATCH, WRAP, top = dp(-8)))

            if (fpsOptions.size > 1) {
                sectionLabel("Fluidez")
                group {
                    val box = LinearLayout(context)
                    box.setPadding(dp(12), dp(12), dp(12), dp(12))
                    val names = ArrayList<String>()
                    for (o in fpsOptions) names.add("$o fps")
                    val cur = fpsOptions.indexOf(fps).coerceAtLeast(0)
                    box.addView(
                        segmented(names, cur) {
                            fps = fpsOptions[it]
                            fpsHint?.text = hintFor(fps)
                        },
                        LinearLayout.LayoutParams(MATCH, WRAP)
                    )
                    addView(box)
                }
                val fh = label(hintFor(fps), 12f, Pal.muted)
                fh.setPadding(dp(16), 0, dp(16), dp(16))
                fpsHint = fh
                addView(fh, lp(MATCH, WRAP, top = dp(-8)))
            }

            sectionLabel("Sonido")
            group {
                val fmtBox = LinearLayout(context)
                fmtBox.setPadding(dp(12), dp(4), dp(12), dp(12))
                fmtBox.visibility = if (soundOn) View.VISIBLE else View.GONE
                fmtBox.addView(
                    segmented(listOf("Opus", "M4A"), soundFmt) { soundFmt = it },
                    LinearLayout.LayoutParams(MATCH, WRAP)
                )
                row("Con sonido", "Usa el audio del mismo tramo", trailing = iosSwitch(soundOn) {
                    soundOn = it
                    fmtBox.visibility = if (it) View.VISIBLE else View.GONE
                })
                addView(fmtBox)
            }

            sectionLabel("Emoji")
            group {
                val et = EditText(this@EditorActivity)
                et.setText(emoji)
                et.setSingleLine()
                et.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(8))
                et.background = null
                et.textSize = 24f
                et.gravity = Gravity.END
                et.setTextColor(Pal.ink)
                et.minWidth = dp(90)
                emojiEt = et
                row("Emoji del sticker", trailing = et)
            }

            addView(pill("Crear sticker", 0) {
                val t = emojiEt?.text?.toString()?.trim() ?: ""
                emoji = if (t.isEmpty()) "😊" else t
                create()
            })
        }
        handler.post(loop)
    }

    // ---------------- Creación ----------------
    private fun create() {
        if (busy) return
        val u = uri ?: return
        busy = true
        cancel = false
        vv?.pause()
        val s = startMs
        val e = endMs
        val cv = cover
        val fp = fps
        val ext: String? = if (soundOn) (if (soundFmt == 0) "opus" else "m4a") else null
        val pr = progressSheet("Creando sticker") {
            cancel = true
            progressTv?.text = "Cancelando…"
        }
        progressDlg = pr.first
        progressTv = pr.second
        Thread {
            try {
                val r = Maker.make(this, u, s, e, ext, cv, fp, { cancel }) { msg ->
                    runOnUiThread { progressTv?.text = msg }
                }
                runOnUiThread {
                    busy = false
                    progressDlg?.dismiss()
                    made = r
                    showResult()
                }
            } catch (ex: CancellationException) {
                runOnUiThread {
                    busy = false
                    progressDlg?.dismiss()
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    busy = false
                    progressDlg?.dismiss()
                    infoSheet("No se pudo crear el sticker", ex.message ?: "Error desconocido")
                }
            }
        }.start()
    }

    // ---------------- Pantalla 2: resultado ----------------
    private fun showResult() {
        handler.removeCallbacks(loop)
        val m = made ?: return
        scaffold {
            backRow("Editar") { showEdit() }
            largeTitle("Tu sticker")

            val card = FrameLayout(this@EditorActivity)
            card.background = rounded(Pal.fill, 24)
            val iv = ImageView(this@EditorActivity)
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            var anim: AnimatedImageDrawable? = null
            var problem: String? = null
            try {
                val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(m.webp))
                iv.setImageDrawable(d)
                if (d is AnimatedImageDrawable) {
                    d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    d.start()
                    anim = d
                }
            } catch (ex: Exception) {
                problem = ex.javaClass.simpleName + ": " + (ex.message ?: "")
            }
            card.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(card, lp(MATCH, dp(320), bottom = dp(12)))

            val info = label("${m.kb} KB · " + (if (m.sound != null) "con sonido (${m.soundExt})" else "sin sonido"), 14f, Pal.muted)
            info.gravity = Gravity.CENTER
            addView(info, lp(MATCH, WRAP, bottom = dp(8)))
            if (problem != null) {
                val pt = label(problem, 12f, Pal.danger)
                pt.gravity = Gravity.CENTER
                addView(pt, lp(MATCH, WRAP, bottom = dp(8)))
            }

            val snd = m.sound
            if (snd != null) {
                addView(pill("Reproducir sonido", 1) {
                    Player.play(snd)
                    anim?.stop()
                    anim?.start()
                })
            }
            addView(pill("Guardar en un pack", 0) { choosePack() })
            addView(pill("Descartar", 3) { finish() })
        }
    }

    private fun choosePack() {
        val direct = targetPack
        if (direct != null) {
            val p = Store.get(direct)
            if (p != null) {
                saveTo(p)
                return
            }
        }
        val packs = Store.all()
        val names = ArrayList<String>()
        for (p in packs) names.add(p.name + (if (p.stickers.size >= Store.MAX_STICKERS) " (lleno)" else ""))
        names.add("Nuevo pack…")
        listSheet("Guardar en", names) { i ->
            if (i < packs.size) {
                saveTo(packs[i])
            } else {
                inputSheet("Nuevo pack", "Nombre del pack", "", "Crear") { n -> saveTo(Store.createPack(n)) }
            }
        }
    }

    private fun saveTo(p: Pack) {
        val m = made ?: return
        if (p.stickers.size >= Store.MAX_STICKERS) {
            infoSheet("Pack lleno", "«${p.name}» ya tiene ${Store.MAX_STICKERS} stickers. Elige otro pack.")
            return
        }
        try {
            Store.addSticker(p.id, emoji, m)
        } catch (ex: Exception) {
            infoSheet("No se pudo guardar", ex.message ?: "Error desconocido")
            return
        }
        if (targetPack == null) {
            startActivity(Intent(this, PackActivity::class.java).putExtra("pack", p.id))
        }
        finish()
    }
}
