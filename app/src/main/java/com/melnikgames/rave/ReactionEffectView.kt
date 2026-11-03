package com.melnikgames.rave
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
class ReactionEffectView @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {
    private class P(
        val emoji: String, val xBase: Float, val y0: Float, val rise: Float,
        val sway: Float, val phase: Float, val size: Float,
        val born: Long, val life: Long
    )
    private val parts = ArrayList<P>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dp = ctx.resources.displayMetrics.density
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
    }
    private fun rf(a: Float, b: Float) = a + Random.nextFloat() * (b - a)
    fun burst(emoji: String, strength: Int = 1) {
        burstInternal(emoji, strength, 0)
    }
    private fun burstInternal(emoji: String, strength: Int, tries: Int) {
        if (emoji.isEmpty()) return
        if (width == 0 || height == 0) {
            RfxLog.d("3 view WAIT w=" + width + " h=" + height)
            if (tries < 20 && isAttachedToWindow) {
                postDelayed({ burstInternal(emoji, strength, tries + 1) }, 50L)
            }
            return
        }
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 4f * dp
        val n = 3 + strength * 2
        for (i in 0 until n) {
            val size = rf(12f, 17f) * dp
            val y0 = h - pad - size * 0.3f
            val topY = pad + size
            val rise = max(0f, (y0 - topY)) * rf(0.7f, 1f)
            parts.add(
                P(
                    emoji, rf(0.15f, 0.85f), y0, rise,
                    rf(3f, 8f) * dp, rf(0f, 6.28f), size,
                    now + Random.nextLong(0L, 350L), Random.nextLong(1600L, 2300L)
                )
            )
        }
        while (parts.size > MAX_PARTS) parts.removeAt(0)
        postInvalidateOnAnimation()
    }
    fun clear() {
        parts.clear()
        invalidate()
    }
    override fun onDetachedFromWindow() {
        parts.clear()
        super.onDetachedFromWindow()
    }
    override fun onDraw(canvas: Canvas) {
        if (parts.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat()
        val pad = 4f * dp
        val iter = parts.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            val t = (now - p.born).toFloat() / p.life
            if (t >= 1f) { iter.remove(); continue }
            if (t < 0f) continue
            val e = 1f - (1f - t) * (1f - t)
            val y = p.y0 - p.rise * e
            val alpha = if (t > 0.6f) 1f - (t - 0.6f) / 0.4f else 1f
            val scale = if (t < 0.15f) 0.6f + 0.4f * (t / 0.15f) else 1f
            val sz = p.size * scale
            val half = sz * 0.65f
            val minX = half + pad
            val maxX = w - half - pad
            val x = if (maxX <= minX) {
                w / 2f
            } else {
                val sway = min(p.sway, (maxX - minX) / 2f)
                val c = minX + (maxX - minX) * p.xBase + sway * sin(p.phase + t * 9.42f)
                max(minX, min(maxX, c))
            }
            paint.textSize = sz
            paint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawText(p.emoji, x, y, paint)
        }
        if (parts.isNotEmpty()) postInvalidateOnAnimation()
    }
    companion object { private const val MAX_PARTS = 60 }
}
object RfxLog {
    var sink: ((String) -> Unit)? = null
    fun d(s: String) {
        android.util.Log.d("RFX", s)
        sink?.invoke(s)
    }
}
