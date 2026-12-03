package com.example.muzpleer.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.example.muzpleer.util.accentColor
import com.example.muzpleer.util.panelLightColor
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Крутилка с делениями (для баса и объёма): значение 0..1000, шкала на 270° с разрывом внизу.
 * Крутится пальцем по кругу; деления до текущего значения окрашены акцентом.
 */
class KnobView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var value = 0
        set(v) { field = v.coerceIn(0, MAX); invalidate() }
    var onChange: ((Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val accent = context.accentColor()
    private val tickOn = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent; strokeWidth = 2 * d; strokeCap = Paint.Cap.ROUND
    }
    private val tickOff = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(110, 255, 255, 255); strokeWidth = 2 * d; strokeCap = Paint.Cap.ROUND
    }
    //цвет корпуса - как у чипсов (цвет панелей темы)
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.panelLightColor() }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(160, 20, 20, 30); style = Paint.Style.STROKE; strokeWidth = 3 * d
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 10 * d; textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 14 * d; textAlign = Paint.Align.CENTER
    }

    override fun onMeasure(w: Int, h: Int) {
        val size = min(MeasureSpec.getSize(w), (120 * d).toInt())
        setMeasuredDimension(size, size)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 2 * d
        //деления
        for (i in 0..TICKS) {
            val a = Math.toRadians((START + SWEEP * i / TICKS).toDouble())
            val on = i * MAX / TICKS <= value && value > 0 || (i == 0 && value > 0)
            val r1 = r * 0.84f
            c.drawLine(
                cx + (r1 * cos(a)).toFloat(), cy + (r1 * sin(a)).toFloat(),
                cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(),
                if (on) tickOn else tickOff
            )
        }
        val rb = r * 0.72f
        c.drawCircle(cx, cy, rb, body)
        c.drawCircle(cx, cy, rb, rim)
        //указатель
        val a = Math.toRadians((START + SWEEP * value / MAX.toFloat()).toDouble())
        c.drawCircle(cx + (rb * 0.68f * cos(a)).toFloat(), cy + (rb * 0.68f * sin(a)).toFloat(), 6 * d, dot)
        c.drawText("${value / 10}%", cx, cy + 6 * d, valuePaint)
        //подписи концов шкалы
        val ly = cy + r * 0.86f + 4 * d
        c.drawText("MIN", cx - r * 0.62f, ly, label)
        c.drawText("MAX", cx + r * 0.62f, ly, label)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            parent.requestDisallowInterceptTouchEvent(false)
            return true
        }
        val dx = e.x - width / 2f
        val dy = e.y - height / 2f
        if (dx * dx + dy * dy < (8 * d) * (8 * d)) return true
        var deg = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        if (deg < 0) deg += 360f
        var rel = (deg - START + 360f) % 360f
        //внизу шкала разорвана: ближайший край
        if (rel > SWEEP) rel = if (rel - SWEEP < (360f - SWEEP) / 2f) SWEEP else 0f
        val v = Math.round(rel / SWEEP * MAX / 10f) * 10
        if (v != value) {
            value = v
            onChange?.invoke(value)
        }
        return true
    }

    private companion object {
        const val MAX = 1000
        const val TICKS = 30
        const val START = 135f
        const val SWEEP = 270f
    }
}
