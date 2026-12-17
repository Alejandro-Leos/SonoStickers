package com.sonosticker

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

class MainActivity : Activity() {
    companion object {
        var tab = 0
    }

    private var holder: FrameLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Store.ensureDefault()
        prepareWindow()

        val root = FrameLayout(this)
        root.setBackgroundColor(Pal.bg)
        val h = FrameLayout(this)
        holder = h
        root.addView(h, FrameLayout.LayoutParams(MATCH, MATCH))

        val tb = TabBar(this, listOf("Packs", "Creados"), tab) { i -> switchTo(i) }
        val p = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        p.bottomMargin = dp(18)
        root.addView(tb.view, p)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        show(tab, 0, false)
    }

    private fun switchTo(i: Int) {
        val dir = if (i > tab) 1 else -1
        tab = i
        show(i, dir, true)
    }

    private fun refresh() = show(tab, 0, false)

    /** Muestra el contenido de una pestaña; con animación hace un fundido con desplazamiento suave. */
    private fun show(i: Int, dir: Int, animate: Boolean) {
        val h = holder ?: return
        while (h.childCount > 1) h.removeViewAt(0)
        val old: View? = if (h.childCount > 0) h.getChildAt(h.childCount - 1) else null
        val keepY = if (!animate && old is ScrollView) old.scrollY else 0
        val fresh = scrollContent(bottomPad = 130) {
            if (i == 0) packsTab() else createdTab()
        }
        h.addView(fresh, FrameLayout.LayoutParams(MATCH, MATCH))
        if (!animate || old == null) {
            if (old != null) h.removeView(old)
            if (keepY > 0) fresh.post { fresh.scrollTo(0, keepY) }
            return
        }
        val dist = dp(32).toFloat() * dir
        fresh.alpha = 0f
        fresh.translationX = dist
        fresh.animate().alpha(1f).translationX(0f).setDuration(340)
            .setInterpolator(DecelerateInterpolator(1.6f)).start()
        old.animate().alpha(0f).translationX(-dist * 0.6f).setDuration(220)
            .withEndAction { h.removeView(old) }.start()
    }

    private fun LinearLayout.packsTab() {
        largeTitle("Packs", circleButton(2) { pick() })
        group {
            for (p in Store.all()) {
                val last = p.stickers.lastOrNull()
                val th = thumb(if (last != null) Store.image(p, last) else null, 52, 12)
                val withSound = p.stickers.count { it.hasAudio }
                val sub = if (p.stickers.isEmpty()) "Vacío"
                else "${p.stickers.size} stickers" + (if (withSound > 0) " · $withSound con sonido" else "")
                val chev = IconView(context, 4, Pal.muted)
                chev.layoutParams = LinearLayout.LayoutParams(dp(10), dp(16))
                row(p.name, sub, leading = th, trailing = chev) { openPack(p) }
            }
        }
        group {
            row("Nuevo pack", titleColor = Pal.accent) {
                inputSheet("Nuevo pack", "Nombre del pack", "", "Crear") { name ->
                    Store.createPack(name)
                    refresh()
                }
            }
        }
        val hint = label("Toca un pack para ver sus stickers y añadirlo a WhatsApp.", 13f, Pal.muted)
        hint.setPadding(dp(16), 0, dp(16), 0)
        addView(hint, lp(MATCH, WRAP))
    }

    private fun LinearLayout.createdTab() {
        largeTitle("Creados", circleButton(2) { pick() })
        val all = Store.allStickers()
        if (all.isEmpty()) {
            group {
                val box = LinearLayout(context)
                box.orientation = LinearLayout.VERTICAL
                box.gravity = Gravity.CENTER_HORIZONTAL
                box.setPadding(dp(24), dp(30), dp(24), dp(20))
                val t = label("Aún no hay stickers", 20f, Pal.ink, 2)
                t.gravity = Gravity.CENTER
                box.addView(t)
                val m = label("Crea uno a partir de un video y aparecerá aquí.", 15f, Pal.muted)
                m.gravity = Gravity.CENTER
                box.addView(m, lp(MATCH, WRAP, top = dp(6)))
                box.addView(pill("Crear mi primer sticker", 0) { pick() })
                addView(box)
            }
            return
        }
        addView(label("${all.size} stickers creados", 13f, Pal.muted), lp(MATCH, WRAP, bottom = dp(12), left = dp(4)))
        val size = tileSize(3)
        val tiles = ArrayList<View>()
        for (pair in all) {
            val p = pair.first
            val s = pair.second
            tiles.add(stickerTile(p, s, size) { stickerSheet(p, s) { refresh() } })
        }
        addView(gridOf(tiles, 3, size))
    }

    private fun openPack(p: Pack) {
        startActivity(Intent(this, PackActivity::class.java).putExtra("pack", p.id))
    }

    private fun pick() {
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
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        }
    }
}
