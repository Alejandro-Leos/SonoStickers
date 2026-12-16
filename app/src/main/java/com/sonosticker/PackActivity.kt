package com.sonosticker

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File

class PackActivity : Activity() {
    private var packId = ""
    private var player: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val id = intent.getStringExtra("pack")
        if (id == null) {
            finish()
            return
        }
        packId = id
    }

    override fun onResume() {
        super.onResume()
        if (packId.isNotEmpty()) render()
    }

    override fun onDestroy() {
        player?.release()
        super.onDestroy()
    }

    private fun render() {
        val pack = Store.get(packId)
        if (pack == null) {
            finish()
            return
        }
        page {
            addView(label(pack.name, 26f, bold = true))
            addView(label("${pack.stickers.size}/30 stickers · WhatsApp pide 3 como mínimo", 13f, Pal.muted))
            addView(spacer(16))

            val cell = (resources.displayMetrics.widthPixels - dp(40) - dp(16)) / 3
            for (rowItems in pack.stickers.chunked(3)) {
                val row = LinearLayout(this@PackActivity)
                row.orientation = LinearLayout.HORIZONTAL
                val rlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                rlp.bottomMargin = dp(8)
                row.layoutParams = rlp
                for ((i, s) in rowItems.withIndex()) {
                    val v = stickerCell(pack, s, cell)
                    val lp = LinearLayout.LayoutParams(cell, cell)
                    if (i > 0) lp.leftMargin = dp(8)
                    v.layoutParams = lp
                    row.addView(v)
                }
                addView(row)
            }

            addView(spacer(8))
            addView(button("Añadir a WhatsApp") { addToWhatsApp(pack) })
            addView(button("Nuevo sticker aquí", false) { pickVideo() })
            addView(button("Eliminar pack", false) { confirmDeletePack(pack) })
        }
    }

    private fun stickerCell(pack: Pack, s: Sticker, size: Int): View {
        val box = FrameLayout(this)
        box.background = flat(Pal.soft, 12)
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        try {
            val src = ImageDecoder.createSource(File(Store.packDir(pack.id), "${s.id}.webp"))
            val d = ImageDecoder.decodeDrawable(src) { dec, _, _ -> dec.setTargetSize(size, size) }
            iv.setImageDrawable(d)
            if (d is AnimatedImageDrawable) {
                d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                d.start()
            }
        } catch (e: Exception) {
            iv.setImageDrawable(null)
            val why = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(90)
            val tv = label(why, 10f, Pal.ink)
            tv.setPadding(dp(6), dp(20), dp(6), 0)
            box.addView(tv, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        box.addView(iv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (s.hasAudio) {
            val note = label("♪", 14f, Pal.ink, true)
            val nlp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.TOP)
            nlp.setMargins(0, dp(4), dp(8), 0)
            box.addView(note, nlp)
        }
        box.setOnClickListener { if (s.hasAudio) play(File(Store.packDir(pack.id), "${s.id}.${s.ext}")) }
        box.setOnLongClickListener {
            AlertDialog.Builder(this)
                .setTitle("¿Eliminar este sticker?")
                .setPositiveButton("Eliminar") { _, _ ->
                    Store.removeSticker(pack.id, s.id)
                    render()
                }
                .setNegativeButton("Cancelar", null)
                .show()
            true
        }
        return box
    }

    private fun play(f: File) {
        try {
            player?.release()
            val mp = MediaPlayer()
            mp.setDataSource(f.path)
            mp.prepare()
            mp.start()
            player = mp
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo reproducir el audio", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickVideo() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.type = "video/*"
        i.addCategory(Intent.CATEGORY_OPENABLE)
        @Suppress("DEPRECATION")
        startActivityForResult(i, 1)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK && data?.data != null) {
            val i = Intent(this, EditorActivity::class.java)
            i.data = data.data
            i.putExtra("pack", packId)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        }
        if (requestCode == 200 && resultCode != RESULT_OK) {
            val why = data?.getStringExtra("validation_error")
            AlertDialog.Builder(this)
                .setTitle("WhatsApp rechazó el pack")
                .setMessage(if (why.isNullOrBlank()) "WhatsApp no dio un motivo." else why)
                .setPositiveButton("Entendido", null)
                .show()
        }
    }

    private fun addToWhatsApp(pack: Pack) {
        if (pack.stickers.size < 3) {
            Toast.makeText(this, "Necesitas al menos 3 stickers en el pack", Toast.LENGTH_LONG).show()
            return
        }
        val i = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
        i.putExtra("sticker_pack_id", pack.id)
        i.putExtra("sticker_pack_authority", StickerProvider.AUTH)
        i.putExtra("sticker_pack_name", pack.name)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, 200)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No se pudo abrir WhatsApp. Actualízalo e inténtalo otra vez.", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDeletePack(pack: Pack) {
        AlertDialog.Builder(this)
            .setTitle("¿Eliminar \"${pack.name}\"?")
            .setMessage("Se borrarán sus stickers de esta app.")
            .setPositiveButton("Eliminar") { _, _ ->
                Store.deletePack(pack.id)
                finish()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
