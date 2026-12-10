package com.melnikgames.rave
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin
import kotlin.random.Random
class ConfettiView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private class P(
        val x: Float,
        val vy: Float,
        val size: Float,
        val color: Int,
        val rot: Float,
        val vr: Float,
        val sway: Float,
        val phase: Float,
        val delay: Float
    )
    private val density = resources.displayMetrics.density
    private val colors = intArrayOf(
        0xFFFFD166.toInt(), 0xFFFFFFFF.toInt(), 0xFFC4B5FD.toInt(),
        0xFF60A5FA.toInt(), 0xFFFDE68A.toInt(), 0xFFF9A8D4.toInt()
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var parts: List<P> = emptyList()
    private var started = false
    private var startTime = 0L
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(0, widthMeasureSpec),
            resolveSize(0, heightMeasureSpec)
        )
    }
    fun start() {
        started = true
        parts = emptyList()
        startTime = SystemClock.uptimeMillis()
        invalidate()
    }
    private fun build() {
        parts = List(48) {
            P(
                x = Random.nextFloat(),
                vy = (180f + Random.nextFloat() * 220f) * density,
                size = (7f + Random.nextFloat() * 7f) * density,
                color = colors[Random.nextInt(colors.size)],
                rot = Random.nextFloat() * 360f,
                vr = (-240f + Random.nextFloat() * 480f),
                sway = 2f + Random.nextFloat() * 3f,
                phase = Random.nextFloat() * 6.28f,
                delay = Random.nextFloat() * 1.3f
            )
        }
    }
    override fun onDraw(canvas: Canvas) {
        if (!started || width == 0 || height == 0) return
        if (parts.isEmpty()) build()
        val t = (SystemClock.uptimeMillis() - startTime) / 1000f
        var alive = false
        for (p in parts) {
            val tt = t - p.delay
            if (tt < 0f) {
                alive = true
                continue
            }
            val y = -p.size * 2f + p.vy * tt
            if (y > height + p.size) continue
            alive = true
            val x = p.x * width + sin(tt * p.sway + p.phase) * 22f * density
            paint.color = p.color
            canvas.save()
            canvas.rotate(p.rot + p.vr * tt, x, y)
            rect.set(x - p.size / 2f, y - p.size * 0.3f, x + p.size / 2f, y + p.size * 0.3f)
            canvas.drawRoundRect(rect, 2f * density, 2f * density, paint)
            canvas.restore()
        }
        if (alive) postInvalidateOnAnimation()
    }
}
