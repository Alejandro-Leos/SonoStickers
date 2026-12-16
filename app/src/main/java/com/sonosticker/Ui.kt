package com.sonosticker

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object Pal {
    val bg = Color.WHITE
    val ink = Color.parseColor("#111111")
    val muted = Color.parseColor("#8A8A8A")
    val soft = Color.parseColor("#F3F3F1")
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.label(s: String, size: Float = 15f, color: Int = Pal.ink, bold: Boolean = false): TextView {
    val t = TextView(this)
    t.text = s
    t.textSize = size
    t.setTextColor(color)
    if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
    return t
}

fun Context.flat(color: Int, radius: Int = 14): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = dp(radius).toFloat()
    return g
}

fun Context.spacer(h: Int): View {
    val v = View(this)
    v.layoutParams = LinearLayout.LayoutParams(1, dp(h))
    return v
}

fun Context.button(s: String, primary: Boolean = true, onClick: () -> Unit): TextView {
    val t = label(s, 15f, if (primary) Color.WHITE else Pal.ink, true)
    t.gravity = Gravity.CENTER
    t.background = flat(if (primary) Pal.ink else Pal.soft)
    t.setPadding(dp(16), dp(14), dp(16), dp(14))
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.topMargin = dp(10)
    t.layoutParams = lp
    t.setOnClickListener { onClick() }
    return t
}

fun Context.segmented(options: List<String>, current: Int, onPick: (Int) -> Unit): LinearLayout {
    val row = LinearLayout(this)
    row.orientation = LinearLayout.HORIZONTAL
    val rlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    rlp.topMargin = dp(10)
    row.layoutParams = rlp
    val cells = options.map { label(it, 14f, Pal.ink, true) }
    fun paint(sel: Int) {
        cells.forEachIndexed { i, c ->
            c.background = flat(if (i == sel) Pal.ink else Pal.soft, 12)
            c.setTextColor(if (i == sel) Color.WHITE else Pal.ink)
        }
    }
    cells.forEachIndexed { i, c ->
        c.gravity = Gravity.CENTER
        c.setPadding(dp(8), dp(12), dp(8), dp(12))
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        if (i > 0) lp.leftMargin = dp(8)
        c.layoutParams = lp
        c.setOnClickListener { paint(i); onPick(i) }
        row.addView(c)
    }
    paint(current)
    return row
}

@Suppress("DEPRECATION")
fun Activity.page(build: LinearLayout.() -> Unit) {
    window.statusBarColor = Color.WHITE
    window.navigationBarColor = Color.WHITE
    window.decorView.systemUiVisibility =
        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    val col = LinearLayout(this)
    col.orientation = LinearLayout.VERTICAL
    col.setPadding(dp(20), dp(24), dp(20), dp(32))
    col.build()
    val sv = ScrollView(this)
    sv.setBackgroundColor(Pal.bg)
    sv.isFillViewport = true
    sv.addView(col)
    setContentView(sv)
}
