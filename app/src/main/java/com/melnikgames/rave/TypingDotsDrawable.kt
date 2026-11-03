package com.melnikgames.rave
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import kotlin.math.sin
class TypingDotsDrawable(private val d: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var base = Color.WHITE
    private var t = 0f
    private var anim: ValueAnimator? = null
    fun setDotColor(c: Int) {
        base = c
        invalidateSelf()
    }
    fun start() {
        val cur = anim
        if (cur != null && cur.isRunning) return
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 1100L
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            t = it.animatedValue as Float
            invalidateSelf()
        }
        anim = a
        a.start()
    }
    fun stop() {
        anim?.cancel()
        anim = null
    }
    override fun getIntrinsicWidth(): Int = (32 * d).toInt()
    override fun getIntrinsicHeight(): Int = (18 * d).toInt()
    override fun draw(c: Canvas) {
        val r = bounds
        if (r.isEmpty) return
        val cx = r.exactCenterX()
        val cy = r.exactCenterY()
        val gap = 9f * d
        val rad = 3.3f * d
        for (i in 0..2) {
            var local = t - i * 0.16f
            if (local < 0f) local += 1f
            val up = if (local < 0.45f) sin(Math.PI * local / 0.45).toFloat() else 0f
            val a = (110 + 145 * up).toInt().coerceIn(0, 255)
            paint.color = Color.argb(
                a * Color.alpha(base) / 255,
                Color.red(base), Color.green(base), Color.blue(base)
            )
            c.drawCircle(cx + (i - 1) * gap, cy - up * 3.4f * d, rad * (1f + 0.18f * up), paint)
        }
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
