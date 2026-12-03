package com.example.muzpleer.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.example.muzpleer.util.accentColor

/** Вертикальный ползунок для полос эквалайзера: минимум внизу, максимум вверху, ноль отмечен чертой. */
class VerticalSliderView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var min = -1500
    var max = 1500
    var value = 0
        set(v) { field = v.coerceIn(min, max); invalidate() }
    var onChange: ((Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 255, 255, 255); strokeWidth = 4 * d; strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.accentColor(); strokeWidth = 4 * d; strokeCap = Paint.Cap.ROUND
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.accentColor() }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(160, 255, 255, 255); strokeWidth = 1.5f * d
    }
    private val thumbR = 11 * d

    private fun yFor(v: Int): Float {
        val top = paddingTop + thumbR
        val bottom = height - paddingBottom - thumbR
        return bottom - (v - min).toFloat() / (max - min) * (bottom - top)
    }

    override fun onDraw(c: Canvas) {
        val x = width / 2f
        val top = yFor(max)
        val bottom = yFor(min)
        c.drawLine(x, top, x, bottom, trackPaint)
        val zeroY = yFor(0)
        c.drawLine(x - 9 * d, zeroY, x + 9 * d, zeroY, zeroPaint)
        val ty = yFor(value)
        c.drawLine(x, zeroY, x, ty, fillPaint)
        c.drawCircle(x, ty, thumbR, thumbPaint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        val top = yFor(max)
        val bottom = yFor(min)
        val frac = ((bottom - e.y) / (bottom - top)).coerceIn(0f, 1f)
        //шаг 1 дБ (100 мБ), чтобы ползунок не дрожал; середина «прилипает» к нулю
        var v = min + Math.round(frac * (max - min) / 100f) * 100
        if (kotlin.math.abs(v) < 50) v = 0
        v = v.coerceIn(min, max)
        if (v != value) {
            value = v
            onChange?.invoke(v)
        }
        return true
    }
}
