package com.sonosticker

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout

class MainActivity : Activity() {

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
        page {
            addView(label("SonoSticker", 28f, bold = true))
            addView(label("Stickers con sonido, solo para ti.", 14f, Pal.muted))
            addView(spacer(16))
            addView(button("Nuevo sticker") { pick() })
            addView(spacer(24))
            addView(label("Mis packs", 13f, Pal.muted, true))
            for (p in Store.all()) addView(packRow(p))
            addView(button("Nuevo pack", false) { askName() })
        }
    }

    private fun packRow(p: Pack): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.VERTICAL
        row.background = flat(Pal.soft)
        row.setPadding(dp(16), dp(14), dp(16), dp(14))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(10)
        row.layoutParams = lp
        row.addView(label(p.name, 16f, bold = true))
        row.addView(label("${p.stickers.size} stickers", 13f, Pal.muted))
        row.setOnClickListener {
            startActivity(Intent(this, PackActivity::class.java).putExtra("pack", p.id))
        }
        return row
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.type = "video/*"
        i.addCategory(Intent.CATEGORY_OPENABLE)
        @Suppress("DEPRECATION")
        startActivityForResult(i, 1)
    }

    private fun askName() {
        val et = EditText(this)
        et.hint = "Nombre del pack"
        et.setSingleLine()
        et.setPadding(dp(20), dp(16), dp(20), dp(16))
        AlertDialog.Builder(this)
            .setTitle("Nuevo pack")
            .setView(et)
            .setPositiveButton("Crear") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) {
                    Store.createPack(n)
                    render()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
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
