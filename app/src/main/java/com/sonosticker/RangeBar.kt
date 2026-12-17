package com.sonosticker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToLong

/** Selector de rango con dos puntos (inicio y fin del tramo), estilo iOS. */
class RangeBar(ctx: Context) : View(ctx) {
    var max = 1000L
    var start = 0L
    var end = 1000L
    var minSpan = 500L
    var maxSpan = 9800L
    var onChange: ((Long, Long, Boolean) -> Unit)? = null

    private var active = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = ctx.dpf(14f)

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    private fun xFor(ms: Long): Float {
        val w = width - 2 * r
        return r + w * ms.toFloat() / max.toFloat()
    }

    override fun onDraw(c: Canvas) {
        val cy = height / 2f
        val th = context.dpf(6f)
        paint.clearShadowLayer()
        paint.style = Paint.Style.FILL
        paint.color = Pal.fill
        c.drawRoundRect(RectF(r, cy - th / 2f, width - r, cy + th / 2f), th / 2f, th / 2f, paint)
        val xs = xFor(start)
        val xe = xFor(end)
        paint.color = Pal.accent
        c.drawRoundRect(RectF(xs, cy - th / 2f, xe, cy + th / 2f), th / 2f, th / 2f, paint)
        paint.color = Pal.thumb
        paint.setShadowLayer(context.dpf(4f), 0f, context.dpf(1.5f), 0x55000000)
        c.drawCircle(xs, cy, r - context.dpf(2f), paint)
        c.drawCircle(xe, cy, r - context.dpf(2f), paint)
        paint.clearShadowLayer()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val xs = xFor(start)
                val xe = xFor(end)
                active = if (xs == xe) {
                    if (e.x < xs) 1 else 2
                } else if (abs(e.x - xs) <= abs(e.x - xe)) 1 else 2
                parent?.requestDisallowInterceptTouchEvent(true)
                move(e.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                move(e.x)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                active = 0
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    private fun move(x: Float) {
        val w = (width - 2 * r).coerceAtLeast(1f)
        val frac = ((x - r) / w).coerceIn(0f, 1f)
        val ms = (frac * max.toFloat() / 100f).roundToLong() * 100L
        if (active == 1) {
            val lo = maxOf(0L, end - maxSpan)
            val hi = maxOf(lo, end - minSpan)
            start = ms.coerceIn(lo, hi)
        } else if (active == 2) {
            val lo = start + minSpan
            val hi = maxOf(lo, minOf(max, start + maxSpan))
            end = ms.coerceIn(lo, hi)
        }
        onChange?.invoke(start, end, active == 1)
        invalidate()
    }
}
