package com.sonosticker

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast

class PackActivity : Activity() {
    private var packId = ""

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

    private fun render() {
        val pack = Store.get(packId)
        if (pack == null) {
            finish()
            return
        }
        scaffold {
            backRow("Packs") { finish() }
            largeTitle(pack.name)
            val n = pack.stickers.size
            val sub = "$n de ${Store.MAX_STICKERS} stickers" + (if (n < 3) " · necesitas 3 para WhatsApp" else "")
            addView(label(sub, 14f, Pal.muted), lp(MATCH, WRAP, bottom = dp(14), left = dp(4)))

            val size = tileSize(3)
            val tiles = ArrayList<View>()
            for (s in pack.stickers) {
                tiles.add(stickerTile(pack, s, size) { stickerSheet(pack, s) { render() } })
            }
            if (n < Store.MAX_STICKERS) tiles.add(addTile(size))
            addView(gridOf(tiles, 3, size))

            addView(pill("Añadir a WhatsApp", 0) { addToWhatsApp(pack) })
            addView(spacer(18))
            group {
                row("Renombrar pack", titleColor = Pal.accent) {
                    inputSheet("Renombrar pack", "Nombre del pack", pack.name, "Guardar") { name ->
                        Store.rename(pack.id, name)
                        render()
                    }
                }
                row("Eliminar pack", titleColor = Pal.danger) {
                    confirmSheet("¿Eliminar «${pack.name}»?", "Se borrarán todos sus stickers de esta app.", "Eliminar", true) {
                        Store.deletePack(pack.id)
                        finish()
                    }
                }
            }
        }
    }

    private fun addTile(size: Int): View {
        val box = FrameLayout(this)
        box.background = rounded(Pal.tint, 16)
        box.addView(IconView(this, 2, Pal.accent), FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        box.pressable(0.95f) { pickVideo() }
        return box
    }

    private fun pickVideo() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.type = "video/*"
        i.addCategory(Intent.CATEGORY_OPENABLE)
        @Suppress("DEPRECATION")
        startActivityForResult(i, 1)
    }

    private fun addToWhatsApp(pack: Pack) {
        if (pack.stickers.size < 3) {
            infoSheet("Faltan stickers", "WhatsApp necesita al menos 3 stickers en el pack. Ahora tiene ${pack.stickers.size}.")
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
            infoSheet("No se pudo abrir WhatsApp", "Comprueba que WhatsApp esté instalado y actualizado.")
        }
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
        if (requestCode == 200) {
            if (resultCode == RESULT_OK) {
                Toast.makeText(this, "Pack añadido a WhatsApp", Toast.LENGTH_SHORT).show()
            } else {
                val why = data?.getStringExtra("validation_error")
                if (!why.isNullOrBlank()) infoSheet("WhatsApp rechazó el pack", why)
            }
        }
    }
}
