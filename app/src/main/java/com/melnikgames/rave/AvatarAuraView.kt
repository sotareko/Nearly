package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
class AvatarAuraView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val d = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val tau = (2.0 * PI).toFloat()
    private val pi = PI.toFloat()
    private var sweep: SweepGradient? = null
    private var cx = 0f
    private var cy = 0f
    private var outerR = 1f
    private var ringR = 1f
    private var t = 0f
    private var animator: ValueAnimator? = null
    init {
        ring.style = Paint.Style.STROKE
        ring.strokeWidth = 3f * d
        dotGlow.color = 0x55C4B5FD
        dot.color = 0xFFFFFFFF.toInt()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f
        cy = h / 2f
        outerR = min(w, h) / 2f
        ringR = outerR * (66f / 78f)
        val violet = 0xFF8B5CF6.toInt()
        val pink = 0xFFEC4899.toInt()
        val cyan = 0xFF22D3EE.toInt()
        val sw = SweepGradient(cx, cy, intArrayOf(violet, pink, cyan, violet), null)
        sweep = sw
        ring.shader = sw
        halo.shader = RadialGradient(
            cx, cy, outerR,
            intArrayOf(0x668B5CF6, 0x558B5CF6, 0x008B5CF6),
            floatArrayOf(0f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    override fun onDraw(c: Canvas) {
        val sw = sweep ?: return
        halo.alpha = (170f + 85f * sin(tau * 2f * t)).toInt()
        c.drawCircle(cx, cy, outerR, halo)
        m.setRotate(t * 360f, cx, cy)
        sw.setLocalMatrix(m)
        c.drawCircle(cx, cy, ringR, ring)
        val a1 = tau * 2f * t
        val a2 = pi - tau * t
        drawDot(c, cx + ringR * cos(a1), cy + ringR * sin(a1))
        drawDot(c, cx + ringR * cos(a2), cy + ringR * sin(a2))
    }
    private fun drawDot(c: Canvas, x: Float, y: Float) {
        c.drawCircle(x, y, 7f * d, dotGlow)
        c.drawCircle(x, y, 3f * d, dot)
    }
    private fun startAnim() {
        if (animator != null) return
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 6000L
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
