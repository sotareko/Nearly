package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
class SeekRippleView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {
    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics
        )
    }
    private val shape = Path()
    private val tri = Path()
    private var side = 1          // 1 = вперёд (справа), -1 = назад (слева)
    private var label = ""
    private var grow = 0f         // 0..1 — раскрытие подсветки
    private var fade = 0f         // 0..1 — общая прозрачность
    private var phase = 0f        // 0..1 — анимация стрелок
    private var growAnim: ValueAnimator? = null
    private var fadeAnim: ValueAnimator? = null
    private var arrowAnim: ValueAnimator? = null
    private val hideRunnable = Runnable { fadeTo(0f, 250L) }
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    fun show(newSide: Int, text: String) {
        removeCallbacks(hideRunnable)
        val wasVisible = fade > 0.01f && side == newSide
        side = newSide
        label = text
        if (!wasVisible) {
            growAnim?.cancel()
            grow = 0f
            growAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 260L
                interpolator = DecelerateInterpolator()
                addUpdateListener { grow = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        fadeTo(1f, 140L)
        arrowAnim?.cancel()
        phase = 0f
        arrowAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700L
            interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
        postDelayed(hideRunnable, 800L)
        invalidate()
    }
    private fun fadeTo(target: Float, ms: Long) {
        fadeAnim?.cancel()
        fadeAnim = ValueAnimator.ofFloat(fade, target).apply {
            duration = ms
            addUpdateListener { fade = it.animatedValue as Float; invalidate() }
            start()
        }
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(hideRunnable)
        growAnim?.cancel()
        fadeAnim?.cancel()
        arrowAnim?.cancel()
        fade = 0f
        super.onDetachedFromWindow()
    }
    override fun onDraw(canvas: Canvas) {
        if (fade <= 0.01f) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cornerFinal = if (side > 0) w * 0.545f else w * 0.455f
        val midFinal = w * 0.5f
        val startX = if (side > 0) w else 0f
        val corner = startX + (cornerFinal - startX) * grow
        val mid = startX + (midFinal - startX) * grow
        val ctrl = 2f * mid - corner
        val outer = if (side > 0) w else 0f
        shape.reset()
        shape.moveTo(outer, 0f)
        shape.lineTo(corner, 0f)
        shape.quadTo(ctrl, h / 2f, corner, h)
        shape.lineTo(outer, h)
        shape.close()
        bgPaint.alpha = (64 * fade).toInt()
        canvas.drawPath(shape, bgPaint)
        val aw = 11f * density
        val ah = 12f * density
        val gap = 1.5f * density
        val total = 3 * aw + 2 * gap
        val cx = if (side > 0) w * 0.78f else w * 0.22f
        val cy = h * 0.5f
        val x0 = cx - total / 2f
        for (k in 0..2) {
            val b = (phase * 4f - k).coerceIn(0f, 1f)
            val a = (0.28f + 0.72f * b) * fade
            arrowPaint.alpha = (255 * a).toInt()
            val slot = if (side > 0) k else 2 - k
            val left = x0 + slot * (aw + gap)
            tri.reset()
            if (side > 0) {
                tri.moveTo(left, cy - ah / 2f)
                tri.lineTo(left, cy + ah / 2f)
                tri.lineTo(left + aw, cy)
            } else {
                tri.moveTo(left + aw, cy - ah / 2f)
                tri.lineTo(left + aw, cy + ah / 2f)
                tri.lineTo(left, cy)
            }
            tri.close()
            canvas.drawPath(tri, arrowPaint)
        }
        textPaint.alpha = (255 * fade).toInt()
        canvas.drawText(label, cx, cy + ah / 2f + 16f * density, textPaint)
    }
}
