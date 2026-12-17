package com.sonosticker

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

class MainActivity : Activity() {
    companion object {
        var tab = 0
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Store.ensureDefault()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val root = scaffold(bottomPad = 130) {
            if (tab == 0) packsTab() else createdTab()
        }
        val bar = tabBar(tab) {
            tab = it
            render()
        }
        val p = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        p.bottomMargin = dp(18)
        root.addView(bar, p)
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
                    render()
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
            tiles.add(stickerTile(p, s, size) { stickerSheet(p, s) { render() } })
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
