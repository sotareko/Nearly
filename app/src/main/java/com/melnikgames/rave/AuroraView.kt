package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
class AuroraView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private class Blob(
        val color: Int,
        val bx: Float, val by: Float,
        val ax: Float, val ay: Float,
        val kx: Int, val ky: Int,
        val ph: Float, val rf: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var shader: RadialGradient? = null
        var radius = 1f
    }
    private val blobs = listOf(
        Blob(0x668B5CF6, 0.20f, 0.18f, 0.22f, 0.12f, 1, 2, 0.00f, 0.70f),
        Blob(0x55EC4899, 0.85f, 0.45f, 0.18f, 0.16f, 2, 1, 0.30f, 0.60f),
        Blob(0x4422D3EE, 0.30f, 0.85f, 0.25f, 0.10f, 1, 1, 0.65f, 0.65f)
    )
    private val n = 22
    private val sx = FloatArray(n)
    private val sy0 = FloatArray(n)
    private val sv = IntArray(n)
    private val sr = FloatArray(n)
    private val stw = IntArray(n)
    private val sph = FloatArray(n)
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val tau = (2.0 * PI).toFloat()
    private val pi = PI.toFloat()
    private var t = 0f
    private var animator: ValueAnimator? = null
    init {
        val d = resources.displayMetrics.density
        val r = Random(7)
        for (i in 0 until n) {
            sx[i] = r.nextFloat()
            sy0[i] = r.nextFloat()
            sv[i] = 1 + r.nextInt(3)
            sr[i] = (1f + r.nextFloat() * 1.6f) * d
            stw[i] = 2 + r.nextInt(4)
            sph[i] = r.nextFloat()
        }
        spark.color = 0xFFFFFFFF.toInt()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val big = max(w, h).toFloat()
        for (b in blobs) {
            b.radius = max(1f, big * b.rf)
            val sh = RadialGradient(
                0f, 0f, b.radius,
                intArrayOf(b.color, b.color and 0x00FFFFFF),
                null,
                Shader.TileMode.CLAMP
            )
            b.shader = sh
            b.paint.shader = sh
        }
    }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        for (b in blobs) {
            val sh = b.shader ?: continue
            val cx = w * (b.bx + b.ax * sin(tau * (b.kx * t + b.ph)))
            val cy = h * (b.by + b.ay * cos(tau * (b.ky * t + b.ph)))
            m.setTranslate(cx, cy)
            sh.setLocalMatrix(m)
            c.drawCircle(cx, cy, b.radius, b.paint)
        }
        for (i in 0 until n) {
            val p = (t * sv[i] + sy0[i]) % 1f
            val y = h * (1f - p)
            val x = w * (sx[i] + 0.015f * sin(tau * (t * 2f + sph[i])))
            val tw = 0.5f + 0.5f * sin(tau * (t * stw[i] + sph[i]))
            val edge = sin(pi * p)
            val a = (255f * 0.7f * tw * edge).toInt()
            spark.alpha = if (a < 0) 0 else if (a > 255) 255 else a
            c.drawCircle(x, y, sr[i], spark)
        }
    }
    private fun startAnim() {
        if (animator != null) return
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 40000L
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = ValueAnimator.RESTART
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            t = it.animatedFraction
            invalidate()
        }
        animator = a
        a.start()
    }
    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == VISIBLE) startAnim()
    }
    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startAnim() else stopAnim()
    }
}
