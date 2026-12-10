package com.melnikgames.rave
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import kotlin.math.min
class SendButtonDrawable : Drawable() {
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bodyP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x00FFFFFF
    }
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val arrowP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFFF5F3FF.toInt()
    }
    private val path = Path()
    private val clip = Path()
    private var body: LinearGradient? = null
    private var glow: RadialGradient? = null
    private var q = 0f
    private var anim: ValueAnimator? = null
    fun fly() {
        anim?.cancel()
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 460L
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            q = it.animatedValue as Float
            invalidateSelf()
        }
        anim = a
        a.start()
    }
    fun reset() {
        anim?.cancel()
        anim = null
        q = 0f
        invalidateSelf()
    }
    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val rad = min(b.width(), b.height()) / 2f
        body = LinearGradient(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(0xFF8B5CF6.toInt(), 0xFFBC52CA.toInt(), 0xFFEC4899.toInt()),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        if (rad > 0f) {
            glow = RadialGradient(
                cx, cy, rad,
                intArrayOf(0x008B5CF6, 0x008B5CF6, 0x008B5CF6),
                floatArrayOf(0f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    }
    override fun draw(c: Canvas) {
        val r = bounds
        if (r.isEmpty) return
        val cx = r.exactCenterX()
        val cy = r.exactCenterY()
        val rad = min(r.width(), r.height()) / 2f
        val rr = rad * 0.84f
        glowP.shader = glow
        c.drawCircle(cx, cy, rad, glowP)
        glowP.shader = null
        bodyP.shader = body
        c.drawCircle(cx, cy, rr, bodyP)
        bodyP.shader = null
        rimP.strokeWidth = rr * 0.06f
        c.drawCircle(cx, cy, rr - rimP.strokeWidth / 2f, rimP)
        if (q > 0f && q < 1f) {
            ringP.strokeWidth = rad * 0.07f
            ringP.alpha = ((1f - q) * 170f).toInt().coerceIn(0, 255)
            c.drawCircle(cx, cy, rr + (rad - rr) * q, ringP)
        }
        c.save()
        clip.reset()
        clip.addCircle(cx, cy, rr, Path.Direction.CW)
        c.clipPath(clip)
        val reach = rr * 1.5f
        val off: Float
        val a: Float
        if (q < 0.5f) {
            val p = q / 0.5f
            off = -p * p * reach
            a = 1f - p
        } else {
            val p = (q - 0.5f) / 0.5f
            val e = 1f - (1f - p) * (1f - p)
            off = (1f - e) * reach
            a = e
        }
        arrowP.alpha = (255f * a).toInt().coerceIn(0, 255)
        val s = rr * 0.057f
        c.translate(cx, cy + off + rr * 0.02f)
        c.scale(s, s)
        arrowP.strokeWidth = 2.6f
        path.reset()
        path.moveTo(0f, 6.8f)
        path.lineTo(0f, -6.4f)
        path.moveTo(-5.5f, -1.0f)
        path.lineTo(0f, -6.6f)
        path.lineTo(5.5f, -1.0f)
        c.drawPath(path, arrowP)
        c.restore()
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
