package com.sonosticker

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Paleta estilo iOS con modo claro y oscuro. */
object Pal {
    var dark = false
    fun init(c: Context) {
        dark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    val bg: Int get() = if (dark) Color.BLACK else Color.parseColor("#F2F2F7")
    val card: Int get() = if (dark) Color.parseColor("#1C1C1E") else Color.WHITE
    val ink: Int get() = if (dark) Color.WHITE else Color.BLACK
    val muted: Int get() = Color.parseColor("#8E8E93")
    val line: Int get() = if (dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#1F3C3C43")
    val accent: Int get() = if (dark) Color.parseColor("#0A84FF") else Color.parseColor("#007AFF")
    val danger: Int get() = if (dark) Color.parseColor("#FF453A") else Color.parseColor("#FF3B30")
    val green: Int get() = Color.parseColor("#34C759")
    val fill: Int get() = if (dark) Color.parseColor("#3D787880") else Color.parseColor("#1F787880")
    val tint: Int get() = (accent and 0x00FFFFFF) or 0x24000000
    val thumb: Int get() = if (dark) Color.parseColor("#636366") else Color.WHITE
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun lp(w: Int, h: Int, top: Int = 0, bottom: Int = 0, left: Int = 0, right: Int = 0): LinearLayout.LayoutParams {
    val p = LinearLayout.LayoutParams(w, h)
    p.setMargins(left, top, right, bottom)
    return p
}

fun Context.label(s: String, size: Float = 15f, color: Int = Pal.ink, style: Int = 0): TextView {
    val t = TextView(this)
    t.text = s
    t.textSize = size
    t.setTextColor(color)
    t.typeface = when (style) {
        1 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        2 -> Typeface.create("sans-serif", Typeface.BOLD)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }
    return t
}

fun Context.rounded(color: Int, radiusDp: Int): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = dp(radiusDp).toFloat()
    return g
}

fun Context.spacer(h: Int): View {
    val v = View(this)
    v.layoutParams = LinearLayout.LayoutParams(1, dp(h))
    return v
}

/** Efecto de pulsación estilo iOS: se atenúa y se encoge un poco. */
fun View.pressable(scale: Float = 0.97f, onClick: () -> Unit) {
    isClickable = true
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                v.animate().alpha(0.6f).scaleX(scale).scaleY(scale).setDuration(80).start()
            MotionEvent.ACTION_UP -> {
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140).start()
                if (e.x >= 0f && e.x <= v.width.toFloat() && e.y >= 0f && e.y <= v.height.toFloat()) {
                    v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    onClick()
                }
            }
            MotionEvent.ACTION_CANCEL ->
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        true
    }
}

/** kind: 0 principal (relleno), 1 tonal, 2 texto, 3 texto destructivo */
fun Context.pill(text: String, kind: Int = 0, onClick: () -> Unit): TextView {
    val fg = when (kind) { 0 -> Color.WHITE; 3 -> Pal.danger; else -> Pal.accent }
    val t = label(text, 17f, fg, 1)
    t.gravity = Gravity.CENTER
    t.background = rounded(when (kind) { 0 -> Pal.accent; 1 -> Pal.tint; else -> Color.TRANSPARENT }, 26)
    t.minHeight = dp(52)
    t.setPadding(dp(20), dp(14), dp(20), dp(14))
    t.layoutParams = lp(MATCH, WRAP, top = dp(10))
    t.pressable { onClick() }
    return t
}

fun Context.circleButton(kind: Int, onClick: () -> Unit): View {
    val box = FrameLayout(this)
    box.background = rounded(Pal.accent, 18)
    box.layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
    val ic = IconView(this, kind, Color.WHITE)
    box.addView(ic, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
    box.pressable(0.92f) { onClick() }
    return box
}

/** Iconos dibujados a mano. 0 cuadrícula, 1 carita, 2 más, 3 atrás, 4 adelante, 5 play, 6 nota, 7 check */
class IconView(ctx: Context, var kind: Int, var color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        c.save()
        c.translate((width - s) / 2f, (height - s) / 2f)
        p.color = color
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        val sw = s * 0.1f
        when (kind) {
            0 -> {
                p.style = Paint.Style.FILL
                val m = s * 0.1f
                val g = s * 0.12f
                val q = (s - 2 * m - g) / 2f
                for (i in 0..1) for (j in 0..1) {
                    val l = m + i * (q + g)
                    val t = m + j * (q + g)
                    c.drawRoundRect(RectF(l, t, l + q, t + q), s * 0.1f, s * 0.1f, p)
                }
            }
            1 -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sw
                c.drawCircle(s / 2f, s / 2f, s * 0.42f, p)
                c.drawArc(RectF(s * 0.28f, s * 0.28f, s * 0.72f, s * 0.72f), 25f, 130f, false, p)
                p.style = Paint.Style.FILL
                c.drawCircle(s * 0.38f, s * 0.4f, sw * 0.6f, p)
                c.drawCircle(s * 0.62f, s * 0.4f, sw * 0.6f, p)
            }
            2 -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sw * 1.3f
                c.drawLine(s * 0.15f, s / 2f, s * 0.85f, s / 2f, p)
                c.drawLine(s / 2f, s * 0.15f, s / 2f, s * 0.85f, p)
            }
            3, 4 -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sw * 1.2f
                path.reset()
                if (kind == 3) {
                    path.moveTo(s * 0.68f, s * 0.12f); path.lineTo(s * 0.3f, s * 0.5f); path.lineTo(s * 0.68f, s * 0.88f)
                } else {
                    path.moveTo(s * 0.32f, s * 0.12f); path.lineTo(s * 0.7f, s * 0.5f); path.lineTo(s * 0.32f, s * 0.88f)
                }
                c.drawPath(path, p)
            }
            5 -> {
                p.style = Paint.Style.FILL
                path.reset()
                path.moveTo(s * 0.3f, s * 0.15f); path.lineTo(s * 0.3f, s * 0.85f); path.lineTo(s * 0.85f, s * 0.5f)
                path.close()
                c.drawPath(path, p)
            }
            6 -> {
                p.style = Paint.Style.FILL
                c.drawCircle(s * 0.32f, s * 0.76f, s * 0.16f, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = sw
                c.drawLine(s * 0.46f, s * 0.74f, s * 0.46f, s * 0.16f, p)
                c.drawLine(s * 0.46f, s * 0.16f, s * 0.85f, s * 0.28f, p)
            }
            else -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sw * 1.3f
                path.reset()
                path.moveTo(s * 0.15f, s * 0.55f); path.lineTo(s * 0.4f, s * 0.8f); path.lineTo(s * 0.88f, s * 0.22f)
                c.drawPath(path, p)
            }
        }
        c.restore()
    }
}

/** Colores de las barras del sistema según modo claro u oscuro. */
@Suppress("DEPRECATION")
fun Activity.prepareWindow() {
    Pal.init(this)
    window.statusBarColor = Pal.bg
    window.navigationBarColor = Pal.bg
    window.decorView.systemUiVisibility =
        if (Pal.dark) 0 else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
}

/** Columna con scroll lista para llenar. */
fun Activity.scrollContent(bottomPad: Int = 40, build: LinearLayout.() -> Unit): ScrollView {
    val col = LinearLayout(this)
    col.orientation = LinearLayout.VERTICAL
    col.setPadding(dp(20), dp(12), dp(20), dp(bottomPad))
    col.build()
    val sv = ScrollView(this)
    sv.isFillViewport = true
    sv.overScrollMode = View.OVER_SCROLL_NEVER
    sv.addView(col)
    return sv
}

/** Pantalla base: fondo, barras del sistema y columna con scroll. */
fun Activity.scaffold(bottomPad: Int = 40, build: LinearLayout.() -> Unit): FrameLayout {
    prepareWindow()
    val sv = scrollContent(bottomPad, build)
    val root = FrameLayout(this)
    root.setBackgroundColor(Pal.bg)
    root.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
    setContentView(root)
    return root
}

fun LinearLayout.largeTitle(text: String, trailing: View? = null) {
    val row = LinearLayout(context)
    row.orientation = LinearLayout.HORIZONTAL
    row.gravity = Gravity.CENTER_VERTICAL
    row.layoutParams = lp(MATCH, WRAP, top = context.dp(8), bottom = context.dp(16))
    val t = context.label(text, 34f, Pal.ink, 2)
    t.letterSpacing = -0.02f
    row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
    if (trailing != null) row.addView(trailing)
    addView(row)
}

fun LinearLayout.backRow(text: String, onBack: () -> Unit) {
    val row = LinearLayout(context)
    row.orientation = LinearLayout.HORIZONTAL
    row.gravity = Gravity.CENTER_VERTICAL
    row.setPadding(0, context.dp(8), context.dp(16), context.dp(8))
    row.addView(IconView(context, 3, Pal.accent), LinearLayout.LayoutParams(context.dp(14), context.dp(22)))
    val t = context.label(text, 17f, Pal.accent)
    t.setPadding(context.dp(4), 0, 0, 0)
    row.addView(t)
    row.layoutParams = lp(WRAP, WRAP)
    row.pressable(0.98f) { onBack() }
    addView(row)
}

fun LinearLayout.sectionLabel(text: String) {
    val t = context.label(text.uppercase(), 13f, Pal.muted)
    t.setPadding(context.dp(16), context.dp(8), 0, context.dp(6))
    t.layoutParams = lp(MATCH, WRAP)
    addView(t)
}

/** Tarjeta redondeada con filas separadas por líneas finas. */
fun LinearLayout.group(build: LinearLayout.() -> Unit): LinearLayout {
    val inner = LinearLayout(context)
    inner.orientation = LinearLayout.VERTICAL
    inner.build()
    val kids = ArrayList<View>()
    for (i in 0 until inner.childCount) kids.add(inner.getChildAt(i))
    inner.removeAllViews()
    val card = LinearLayout(context)
    card.orientation = LinearLayout.VERTICAL
    card.background = context.rounded(Pal.card, 20)
    card.layoutParams = lp(MATCH, WRAP, bottom = context.dp(16))
    for ((i, k) in kids.withIndex()) {
        card.addView(k)
        if (i < kids.size - 1) {
            val sep = View(context)
            sep.setBackgroundColor(Pal.line)
            card.addView(sep, lp(MATCH, 1, left = context.dp(16)))
        }
    }
    addView(card)
    return card
}

fun LinearLayout.row(
    title: String, subtitle: String? = null, leading: View? = null, trailing: View? = null,
    titleColor: Int = Pal.ink, onClick: (() -> Unit)? = null
): LinearLayout {
    val r = LinearLayout(context)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
    r.minimumHeight = context.dp(52)
    if (leading != null) {
        r.addView(leading)
        r.addView(context.spacer(1).also { it.layoutParams = LinearLayout.LayoutParams(context.dp(14), 1) })
    }
    val col = LinearLayout(context)
    col.orientation = LinearLayout.VERTICAL
    col.addView(context.label(title, 17f, titleColor))
    if (subtitle != null) col.addView(context.label(subtitle, 13f, Pal.muted))
    r.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
    if (trailing != null) r.addView(trailing)
    r.layoutParams = lp(MATCH, WRAP)
    if (onClick != null) r.pressable(0.99f) { onClick() }
    addView(r)
    return r
}

/** Selector segmentado estilo iOS. */
fun Context.segmented(options: List<String>, current: Int, onPick: (Int) -> Unit): LinearLayout {
    val row = LinearLayout(this)
    row.orientation = LinearLayout.HORIZONTAL
    row.background = rounded(Pal.fill, 12)
    row.setPadding(dp(3), dp(3), dp(3), dp(3))
    val cells = options.map { label(it, 14f, Pal.ink, 1) }
    fun paint(sel: Int) {
        cells.forEachIndexed { i, c ->
            c.background = if (i == sel) rounded(Pal.thumb, 9) else null
            c.setTextColor(Pal.ink)
        }
    }
    cells.forEachIndexed { i, c ->
        c.gravity = Gravity.CENTER
        c.setPadding(dp(6), dp(9), dp(6), dp(9))
        c.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        c.setOnClickListener {
            c.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            paint(i)
            onPick(i)
        }
        row.addView(c)
    }
    paint(current)
    return row
}

fun Context.iosSwitch(checked: Boolean, onChange: (Boolean) -> Unit): Switch {
    val s = Switch(this)
    s.isChecked = checked
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    val off = if (Pal.dark) Color.parseColor("#39393D") else Color.parseColor("#E9E9EA")
    s.trackTintList = ColorStateList(states, intArrayOf(Pal.green, off))
    s.thumbTintList = ColorStateList.valueOf(Color.WHITE)
    s.setOnCheckedChangeListener { _, b -> onChange(b) }
    return s
}

/** Barra de pestañas flotante con burbuja que se desliza entre opciones, como en iOS. */
class TabBar(private val a: Activity, names: List<String>, initial: Int, private val onSelect: (Int) -> Unit) {
    val view = FrameLayout(a)
    var selected = initial
        private set

    private val itemW = a.dp(112)
    private val itemH = a.dp(56)
    private val bubble = View(a)
    private val icons = ArrayList<IconView>()
    private val labels = ArrayList<TextView>()
    private var anim: ValueAnimator? = null

    private fun tone(on: Boolean): Int = if (on) Pal.accent else Pal.muted

    init {
        val pad = a.dp(6)
        view.setPadding(pad, pad, pad, pad)
        val bg = a.rounded((Pal.card and 0x00FFFFFF) or 0xF2000000.toInt(), 36)
        bg.setStroke(1, Pal.line)
        view.background = bg
        view.elevation = a.dpf(10f)

        bubble.background = a.rounded(Pal.tint, 28)
        view.addView(bubble, FrameLayout.LayoutParams(itemW, itemH))
        bubble.translationX = (initial * itemW).toFloat()

        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        for (i in names.indices) {
            val item = LinearLayout(a)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            val ic = IconView(a, if (i == 0) 0 else 1, tone(i == initial))
            item.addView(ic, LinearLayout.LayoutParams(a.dp(24), a.dp(24)))
            val t = a.label(names[i], 11f, tone(i == initial), 1)
            t.gravity = Gravity.CENTER
            t.isSingleLine = true
            t.setPadding(0, a.dp(2), 0, 0)
            item.addView(t, LinearLayout.LayoutParams(MATCH, WRAP))
            item.pressable(0.95f) { select(i, true) }
            row.addView(item, LinearLayout.LayoutParams(itemW, itemH))
            icons.add(ic)
            labels.add(t)
        }
        view.addView(row, FrameLayout.LayoutParams(WRAP, WRAP))
    }

    private fun paintFinal() {
        for (i in icons.indices) {
            val c = tone(i == selected)
            icons[i].color = c
            icons[i].invalidate()
            labels[i].setTextColor(c)
        }
    }

    fun select(i: Int, animate: Boolean) {
        if (i == selected) return
        val from = selected
        selected = i
        onSelect(i)
        val x0 = (from * itemW).toFloat()
        val x1 = (i * itemW).toFloat()
        anim?.cancel()
        if (!animate) {
            bubble.translationX = x1
            paintFinal()
            return
        }
        val ev = ArgbEvaluator()
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = 400
        va.interpolator = PathInterpolator(0.25f, 0.85f, 0.25f, 1f)
        va.addUpdateListener { u ->
            val t = u.animatedValue as Float
            bubble.translationX = x0 + (x1 - x0) * t
            val stretch = Math.sin(Math.PI * t).toFloat()
            bubble.scaleX = 1f + 0.18f * stretch
            bubble.scaleY = 1f - 0.07f * stretch
            val on = ev.evaluate(t, Pal.muted, Pal.accent) as Int
            val off = ev.evaluate(t, Pal.accent, Pal.muted) as Int
            icons[i].color = on
            icons[i].invalidate()
            labels[i].setTextColor(on)
            icons[from].color = off
            icons[from].invalidate()
            labels[from].setTextColor(off)
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                bubble.scaleX = 1f
                bubble.scaleY = 1f
                bubble.translationX = x1
                paintFinal()
            }
        })
        anim = va
        va.start()
    }
}

// ---------------- Hojas deslizables ----------------

fun Activity.sheet(cancelable: Boolean = true, build: LinearLayout.(Dialog) -> Unit): Dialog {
    val d = Dialog(this)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    val r = dpf(28f)
    val bg = GradientDrawable()
    bg.setColor(Pal.card)
    bg.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    root.background = bg
    root.setPadding(dp(20), dp(10), dp(20), dp(28))
    val handle = View(this)
    handle.background = rounded(Pal.fill, 3)
    val hp = lp(dp(38), dp(5), bottom = dp(14))
    hp.gravity = Gravity.CENTER_HORIZONTAL
    root.addView(handle, hp)
    root.build(d)
    d.setContentView(root)
    d.setCancelable(cancelable)
    val w = d.window
    if (w != null) {
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.setLayout(MATCH, WRAP)
        w.setGravity(Gravity.BOTTOM)
        w.setDimAmount(0.4f)
        w.setWindowAnimations(android.R.style.Animation_InputMethod)
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    d.show()
    return d
}

private fun LinearLayout.sheetTitle(title: String, message: String?) {
    val t = context.label(title, 20f, Pal.ink, 2)
    t.gravity = Gravity.CENTER
    addView(t, lp(MATCH, WRAP, bottom = context.dp(6)))
    if (message != null) {
        val m = context.label(message, 15f, Pal.muted)
        m.gravity = Gravity.CENTER
        addView(m, lp(MATCH, WRAP, bottom = context.dp(8)))
    }
}

fun Activity.infoSheet(title: String, message: String) {
    sheet { d ->
        sheetTitle(title, message)
        addView(pill("Entendido", 1) { d.dismiss() })
    }
}

fun Activity.confirmSheet(title: String, message: String?, okLabel: String, destructive: Boolean, onOk: () -> Unit) {
    sheet { d ->
        sheetTitle(title, message)
        addView(pill(okLabel, if (destructive) 3 else 0) { d.dismiss(); onOk() })
        addView(pill("Cancelar", 2) { d.dismiss() })
    }
}

fun Activity.inputSheet(title: String, hint: String, initial: String, okLabel: String, onDone: (String) -> Unit) {
    sheet { d ->
        sheetTitle(title, null)
        val et = EditText(this@inputSheet)
        et.hint = hint
        et.setText(initial)
        et.setSelection(initial.length)
        et.setSingleLine()
        et.setTextColor(Pal.ink)
        et.setHintTextColor(Pal.muted)
        et.textSize = 17f
        et.background = rounded(Pal.fill, 14)
        et.setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(et, lp(MATCH, WRAP, bottom = dp(4)))
        addView(pill(okLabel, 0) {
            val v = et.text.toString().trim()
            if (v.isNotEmpty()) { d.dismiss(); onDone(v) }
        })
        addView(pill("Cancelar", 2) { d.dismiss() })
        et.requestFocus()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
}

fun Activity.listSheet(title: String, items: List<String>, onPick: (Int) -> Unit) {
    sheet { d ->
        sheetTitle(title, null)
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.background = rounded(Pal.bg, 16)
        for ((i, name) in items.withIndex()) {
            val r = context.label(name, 17f, Pal.accent)
            r.setPadding(dp(18), dp(15), dp(18), dp(15))
            r.pressable(0.99f) { d.dismiss(); onPick(i) }
            box.addView(r, lp(MATCH, WRAP))
            if (i < items.size - 1) {
                val sep = View(context)
                sep.setBackgroundColor(Pal.line)
                box.addView(sep, lp(MATCH, 1, left = dp(18)))
            }
        }
        addView(box, lp(MATCH, WRAP, bottom = dp(4)))
        addView(pill("Cancelar", 2) { d.dismiss() })
    }
}

// ---------------- Sonido y miniaturas ----------------

object Player {
    private var mp: MediaPlayer? = null

    fun play(f: File): Boolean {
        stop()
        return try {
            val m = MediaPlayer()
            m.setDataSource(f.path)
            m.prepare()
            m.start()
            mp = m
            true
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        try { mp?.release() } catch (e: Exception) {}
        mp = null
    }
}

object Thumbs {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(2)
    private val ui = Handler(Looper.getMainLooper())
    val errors = ConcurrentHashMap<String, String>()

    fun load(file: File, size: Int, onDone: (Bitmap?) -> Unit) {
        val key = file.path + "@" + file.lastModified() + "@" + size
        val hit = cache.get(key)
        if (hit != null) {
            onDone(hit)
            return
        }
        pool.execute {
            var bmp: Bitmap? = null
            try {
                bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { dec, _, _ -> dec.setTargetSize(size, size) }
            } catch (e: Exception) {
                errors[file.path] = e.javaClass.simpleName + ": " + (e.message ?: "")
            }
            if (bmp != null) cache.put(key, bmp)
            ui.post { onDone(bmp) }
        }
    }
}

/** Miniatura cuadrada de un sticker (primer fotograma). */
fun Context.thumb(file: File?, sizeDp: Int, radius: Int = 14): ImageView {
    val iv = ImageView(this)
    iv.scaleType = ImageView.ScaleType.FIT_CENTER
    iv.background = rounded(Pal.fill, radius)
    iv.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    if (file != null) Thumbs.load(file, dp(sizeDp)) { b -> if (b != null) iv.setImageBitmap(b) }
    return iv
}

/** Celda de sticker para cuadrículas. */
fun Context.stickerTile(pack: Pack, s: Sticker, sizePx: Int, onClick: () -> Unit): View {
    val box = FrameLayout(this)
    box.background = rounded(Pal.card, 16)
    val img = Store.image(pack, s)
    val iv = ImageView(this)
    iv.scaleType = ImageView.ScaleType.FIT_CENTER
    iv.setPadding(dp(6), dp(6), dp(6), dp(6))
    box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
    Thumbs.load(img, sizePx) { b ->
        if (b != null) {
            iv.setImageBitmap(b)
        } else {
            val bang = label("!", 22f, Pal.muted, 2)
            bang.gravity = Gravity.CENTER
            box.addView(bang, FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }
    if (s.hasAudio) {
        val note = IconView(this, 6, Pal.muted)
        val np = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.END or Gravity.TOP)
        np.setMargins(0, dp(8), dp(8), 0)
        box.addView(note, np)
    }
    box.pressable(0.95f) { onClick() }
    return box
}

/** Coloca vistas en filas de `cols` columnas. */
fun Context.gridOf(tiles: List<View>, cols: Int, sizePx: Int, gapDp: Int = 10): LinearLayout {
    val grid = LinearLayout(this)
    grid.orientation = LinearLayout.VERTICAL
    val gap = dp(gapDp)
    var i = 0
    while (i < tiles.size) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for (c in 0 until cols) {
            val idx = i + c
            if (idx < tiles.size) {
                val v = tiles[idx]
                val p = LinearLayout.LayoutParams(sizePx, sizePx)
                if (c > 0) p.leftMargin = gap
                row.addView(v, p)
            }
        }
        grid.addView(row, lp(WRAP, WRAP, bottom = gap))
        i += cols
    }
    return grid
}

fun Context.tileSize(cols: Int, gapDp: Int = 10): Int =
    (resources.displayMetrics.widthPixels - dp(40) - dp(gapDp) * (cols - 1)) / cols

/** Hoja con la vista grande del sticker, su sonido y acciones. */
fun Activity.stickerSheet(pack: Pack, s: Sticker, onChanged: () -> Unit) {
    val img = Store.image(pack, s)
    val snd = Store.sound(pack, s)
    sheet { d ->
        val box = FrameLayout(context)
        box.background = rounded(Pal.fill, 20)
        val iv = ImageView(context)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        var anim: AnimatedImageDrawable? = null
        var err: String? = null
        try {
            val dr = ImageDecoder.decodeDrawable(ImageDecoder.createSource(img))
            iv.setImageDrawable(dr)
            if (dr is AnimatedImageDrawable) {
                dr.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                dr.start()
                anim = dr
            }
        } catch (e: Exception) {
            err = e.javaClass.simpleName + ": " + (e.message ?: "")
        }
        box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(box, lp(MATCH, dp(260), bottom = dp(10)))
        val kb = (img.length() + 1023) / 1024
        val info = pack.name + " · " + kb + " KB" + (if (s.hasAudio) " · sonido " + s.ext else "")
        val t = label(info, 13f, Pal.muted)
        t.gravity = Gravity.CENTER
        addView(t, lp(MATCH, WRAP, bottom = dp(4)))
        if (err != null) {
            val e = label(err, 12f, Pal.danger)
            e.gravity = Gravity.CENTER
            addView(e, lp(MATCH, WRAP))
        }
        if (snd != null) {
            addView(pill("Reproducir sonido", 0) {
                Player.play(snd)
                anim?.stop()
                anim?.start()
            })
        }
        addView(pill("Eliminar sticker", 3) {
            d.dismiss()
            confirmSheet("¿Eliminar este sticker?", "Se borrará del pack «${pack.name}».", "Eliminar", true) {
                Store.removeSticker(pack.id, s.id)
                onChanged()
            }
        })
        d.setOnDismissListener {
            Player.stop()
            anim?.stop()
        }
    }
}

fun Activity.progressSheet(title: String, onCancel: () -> Unit): Pair<Dialog, TextView> {
    val status = label("Preparando…", 15f, Pal.muted)
    status.gravity = Gravity.CENTER
    val d = sheet(cancelable = false) { _ ->
        sheetTitle(title, null)
        val pb = ProgressBar(context)
        val pp = lp(dp(36), dp(36), bottom = dp(10))
        pp.gravity = Gravity.CENTER_HORIZONTAL
        addView(pb, pp)
        addView(status, lp(MATCH, WRAP, bottom = dp(6)))
        addView(pill("Cancelar", 2) { onCancel() })
    }
    return Pair(d, status)
}
