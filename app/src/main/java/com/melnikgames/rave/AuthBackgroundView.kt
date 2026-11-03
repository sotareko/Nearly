package com.melnikgames.rave
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
class AuthBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private class P(
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        var r: Float, var phase: Float, var tw: Float
    )
    private val d = resources.displayMetrics.density
    private val rnd = java.util.Random()
    private val parts = ArrayList<P>()
    private val bgPaint = Paint()
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowA: RadialGradient? = null
    private var glowB: RadialGradient? = null
    private var glowR = 0f
    private var lastNs = 0L
    private var time = 0f
    private val linkDist = 110f * d
    init {
        line.strokeWidth = 1f * d
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF140A33.toInt(), 0xFF2E1065.toInt(), 0xFF5B21B6.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        glowR = max(w, h) * 0.55f
        glowA = RadialGradient(
            0f, 0f, glowR,
            0x80A855F7.toInt(), 0x00A855F7, Shader.TileMode.CLAMP
        )
        glowB = RadialGradient(
            0f, 0f, glowR,
            0x66EC4899.toInt(), 0x00EC4899, Shader.TileMode.CLAMP
        )
        parts.clear()
        val count = (w * h / (d * d * 9000f)).toInt().coerceIn(28, 70)
        for (i in 0 until count) {
            parts.add(
                P(
                    rnd.nextFloat() * w,
                    rnd.nextFloat() * h,
                    (rnd.nextFloat() - 0.5f) * 14f * d,
                    -(6f + rnd.nextFloat() * 18f) * d,
                    (1f + rnd.nextFloat() * 2.2f) * d,
                    rnd.nextFloat() * 6.28f,
                    0.8f + rnd.nextFloat() * 1.8f
                )
            )
        }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastNs = 0L
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastNs == 0L) 0.016f else min((now - lastNs) / 1e9f, 0.05f)
        lastNs = now
        time += dt
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        glow.shader = glowA
        canvas.save()
        canvas.translate(
            w * (0.25f + 0.12f * sin(time * 0.25f)),
            h * (0.22f + 0.08f * cos(time * 0.20f))
        )
        canvas.drawCircle(0f, 0f, glowR, glow)
        canvas.restore()
        glow.shader = glowB
        canvas.save()
        canvas.translate(
            w * (0.78f + 0.10f * cos(time * 0.22f)),
            h * (0.80f + 0.07f * sin(time * 0.27f))
        )
        canvas.drawCircle(0f, 0f, glowR, glow)
        canvas.restore()
        val m = 12f * d
        for (p in parts) {
            p.x += p.vx * dt
            p.y += p.vy * dt
            if (p.y < -m) { p.y = h + m; p.x = rnd.nextFloat() * w }
            if (p.x < -m) p.x = w + m
            if (p.x > w + m) p.x = -m
        }
        val ld2 = linkDist * linkDist
        for (i in 0 until parts.size) {
            val a = parts[i]
            for (j in i + 1 until parts.size) {
                val b = parts[j]
                val dx = a.x - b.x
                val dy = a.y - b.y
                val dd = dx * dx + dy * dy
                if (dd < ld2) {
                    val k = 1f - sqrt(dd) / linkDist
                    line.color = Color.argb((k * 0.28f * 255).toInt(), 221, 200, 255)
                    canvas.drawLine(a.x, a.y, b.x, b.y, line)
                }
            }
        }
        for (p in parts) {
            val a = 0.4f + 0.6f * (0.5f + 0.5f * sin(time * p.tw + p.phase))
            dot.color = Color.argb((a * 60).toInt(), 216, 180, 254)
            canvas.drawCircle(p.x, p.y, p.r * 3.2f, dot)
            dot.color = Color.argb((a * 255).toInt(), 255, 255, 255)
            canvas.drawCircle(p.x, p.y, p.r, dot)
        }
        postInvalidateOnAnimation()
    }
}
