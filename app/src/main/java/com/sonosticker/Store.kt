package com.sonosticker

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class Sticker(val id: String, val emoji: String, val ext: String, val time: Long) {
    val hasAudio: Boolean get() = ext.isNotEmpty()
}

class Pack(val id: String, var name: String, var version: Int = 1) {
    val stickers = mutableListOf<Sticker>()
}

class Made(val webp: File, val sound: File?, val soundExt: String, val tray: Bitmap, val kb: Int)

object Store {
    const val MAX_STICKERS = 30
    private var root: File? = null
    private val packs = mutableListOf<Pack>()

    @Synchronized
    fun init(c: Context) {
        if (root != null) return
        root = c.applicationContext.filesDir
        load()
    }

    private fun index() = File(root, "packs.json")
    fun packDir(id: String) = File(root, "packs/$id")
    fun newId(): String = UUID.randomUUID().toString().replace("-", "").substring(0, 10)

    fun image(p: Pack, s: Sticker) = File(packDir(p.id), "${s.id}.webp")
    fun sound(p: Pack, s: Sticker): File? =
        if (s.hasAudio) File(packDir(p.id), "${s.id}.${s.ext}") else null

    @Synchronized fun all(): List<Pack> = packs.toList()
    @Synchronized fun get(id: String): Pack? = packs.firstOrNull { it.id == id }

    /** Todos los stickers de todos los packs, del más nuevo al más viejo. */
    @Synchronized
    fun allStickers(): List<Pair<Pack, Sticker>> {
        val out = ArrayList<Pair<Pack, Sticker>>()
        for (p in packs) for (s in p.stickers) out.add(Pair(p, s))
        out.sortByDescending { it.second.time }
        return out
    }

    @Synchronized
    fun ensureDefault() {
        if (packs.isEmpty()) createPack("Mis stickers")
    }

    @Synchronized
    fun createPack(name: String): Pack {
        val p = Pack("p" + newId(), name)
        packs.add(p)
        save()
        return p
    }

    @Synchronized
    fun rename(id: String, name: String) {
        val p = get(id) ?: return
        p.name = name
        p.version++
        save()
    }

    @Synchronized
    fun deletePack(id: String) {
        packs.removeAll { it.id == id }
        packDir(id).deleteRecursively()
        save()
    }

    @Synchronized
    fun addSticker(packId: String, emoji: String, m: Made) {
        val p = get(packId) ?: throw IllegalStateException("Pack no encontrado")
        if (p.stickers.size >= MAX_STICKERS) throw IllegalStateException("El pack ya tiene 30 stickers")
        val dir = packDir(packId)
        dir.mkdirs()
        val id = newId()
        m.webp.copyTo(File(dir, "$id.webp"), true)
        m.sound?.copyTo(File(dir, "$id.${m.soundExt}"), true)
        val tray = File(dir, "tray.png")
        if (!tray.exists()) {
            FileOutputStream(tray).use { m.tray.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        p.stickers.add(Sticker(id, emoji, if (m.sound != null) m.soundExt else "", System.currentTimeMillis()))
        p.version++
        save()
    }

    @Synchronized
    fun removeSticker(packId: String, stickerId: String) {
        val p = get(packId) ?: return
        p.stickers.removeAll { it.id == stickerId }
        val dir = packDir(packId)
        File(dir, "$stickerId.webp").delete()
        File(dir, "$stickerId.opus").delete()
        File(dir, "$stickerId.m4a").delete()
        p.version++
        save()
    }

    private fun save() {
        val arr = JSONArray()
        for (p in packs) {
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("version", p.version)
            val s = JSONArray()
            for (st in p.stickers) {
                val so = JSONObject()
                so.put("id", st.id)
                so.put("emoji", st.emoji)
                so.put("ext", st.ext)
                so.put("t", st.time)
                s.put(so)
            }
            o.put("stickers", s)
            arr.put(o)
        }
        index().writeText(arr.toString())
    }

    private fun load() {
        packs.clear()
        val f = index()
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val p = Pack(o.getString("id"), o.getString("name"), o.optInt("version", 1))
                val s = o.getJSONArray("stickers")
                for (j in 0 until s.length()) {
                    val so = s.getJSONObject(j)
                    val ext = so.optString("ext", if (so.optBoolean("audio", false)) "opus" else "")
                    p.stickers.add(Sticker(so.getString("id"), so.optString("emoji", "😊"), ext, so.optLong("t", 0L)))
                }
                packs.add(p)
            }
        } catch (e: Exception) {
            // índice dañado: se empieza vacío
        }
    }
}
