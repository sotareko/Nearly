package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
class StyleIconView(ctx: Context, private val kind: Int) : View(ctx) {
    companion object {
        const val WALLPAPER = 0
        const val BUBBLE = 1
        const val GRADIENT = 2
        private const val TWO_PI = 6.2831855f
        private const val PI_F = 3.1415927f
    }
    private val d = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val path = Path()
    private val clipP = Path()
    private val rect = RectF()
    private val mat = Matrix()
    private var accent: Int? = null
    private var gTop = 0
    private var gBottom = 0
    private var shader: LinearGradient? = null
    private var shaderTop = 0
    private var shaderBottom = 0
    private var t = 0f
    private var pulse = 0f
    private var loop: ValueAnimator? = null
    private var pulseAnim: ValueAnimator? = null
    fun setAccent(c: Int?) {
        accent = c
        invalidate()
    }
    fun setGradient(top: Int, bottom: Int) {
        if (top == 0 && bottom == 0) {
            gTop = 0
            gBottom = 0
        } else {
            gTop = bright(top)
            gBottom = bright(bottom)
        }
        invalidate()
    }
    private fun bright(c: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[1] = min(1f, hsv[1] * 1.1f + 0.1f)
        hsv[2] = min(1f, max(hsv[2] * 2.4f, 0.72f))
        return Color.HSVToColor(hsv)
    }
    private fun contrast(c: Int): Int {
        val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        return if (lum > 0.62f) 0xFF111111.toInt() else Color.WHITE
    }
    private fun withAlpha(c: Int, a: Int): Int =
        Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
    private fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v
    private fun startLoop() {
        val l = loop
        if (l != null && l.isRunning) return
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 3200L
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
        loop = a
        a.start()
    }
    private fun stopLoop() {
        loop?.cancel()
        loop = null
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startLoop()
    }
    override fun onDetachedFromWindow() {
        stopLoop()
        pulseAnim?.cancel()
        super.onDetachedFromWindow()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startLoop() else stopLoop()
    }
    private fun startPulse() {
        pulseAnim?.cancel()
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 520L
        a.addUpdateListener {
            pulse = it.animatedValue as Float
            invalidate()
        }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                pulse = 0f
                invalidate()
            }
        })
        pulseAnim = a
        a.start()
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animate().cancel()
                animate().scaleX(0.86f).scaleY(0.86f).setDuration(90L).start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animate().cancel()
                animate().scaleX(1f).scaleY(1f).setDuration(280L)
                    .setInterpolator(OvershootInterpolator(3f)).start()
            }
        }
        return super.onTouchEvent(e)
    }
    override fun performClick(): Boolean {
        startPulse()
        return super.performClick()
    }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = min(w, h) / 2f
        val cx = w / 2f
        val cy = h / 2f
        val bubbleBg: Int? = if (kind == BUBBLE) accent else null
        bgPaint.color = bubbleBg ?: 0x99000000.toInt()
        canvas.drawCircle(cx, cy, r, bgPaint)
        if (pulse > 0f && pulse < 1f) {
            ring.alpha = ((1f - pulse) * 200f).toInt()
            ring.strokeWidth = 2f * d * (1f - pulse * 0.5f)
            canvas.drawCircle(cx, cy, r * (0.55f + 0.45f * pulse), ring)
        }
        canvas.save()
        canvas.translate(cx, cy)
        val s = r * 2f * 0.62f / 16f
        canvas.scale(s, s)
        when (kind) {
            WALLPAPER -> drawWallpaper(canvas)
            BUBBLE -> {
                val fg = if (bubbleBg != null) contrast(bubbleBg) else Color.WHITE
                val hole = bubbleBg ?: 0xFF16191C.toInt()
                drawBubble(canvas, fg, hole)
            }
            else -> drawGradient(canvas)
        }
        canvas.restore()
    }
    private fun drawWallpaper(canvas: Canvas) {
        val pop = sin(PI_F * pulse)
        canvas.save()
        canvas.rotate(-12f - 6f * pop + 3f * sin(TWO_PI * t))
        line.strokeWidth = 1.3f
        line.color = 0x99FFFFFF.toInt()
        rect.set(-6f, -5.5f, 6f, 5.5f)
        canvas.drawRoundRect(rect, 2.2f, 2.2f, line)
        canvas.restore()
        canvas.save()
        canvas.translate(0.9f, 0.6f)
        canvas.rotate(3f + 4f * pop)
        rect.set(-6f, -5f, 6f, 5f)
        clipP.reset()
        clipP.addRoundRect(rect, 2.2f, 2.2f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipP)
        fill.color = 0xFFECEAE4.toInt()
        canvas.drawRect(rect, fill)
        val sunR = 1.5f * (1f + 0.12f * sin(TWO_PI * t) + 0.5f * pop)
        fill.color = 0xFFFFB84D.toInt()
        canvas.drawCircle(2.4f, -1.6f + 0.5f * sin(TWO_PI * t), sunR, fill)
        path.reset()
        path.moveTo(-6.5f, 5.5f)
        path.lineTo(-6.5f, 2f)
        path.lineTo(-3f, -0.6f)
        path.lineTo(-0.3f, 2.4f)
        path.lineTo(1.6f, 0.6f)
        path.lineTo(6.5f, 5f)
        path.lineTo(6.5f, 5.5f)
        path.close()
        fill.color = 0xFF4CC2A1.toInt()
        canvas.drawPath(path, fill)
        val s = if (pulse > 0f) pulse else clamp01(t / 0.45f)
        if (s > 0f && s < 1f) {
            val x0 = -12f + 24f * s
            path.reset()
            path.moveTo(x0, -6f)
            path.lineTo(x0 + 3f, -6f)
            path.lineTo(x0 + 1f, 6f)
            path.lineTo(x0 - 2f, 6f)
            path.close()
            fill.color = 0x80FFFFFF.toInt()
            canvas.drawPath(path, fill)
        }
        canvas.restore()   // clip
        canvas.restore()
    }
    private fun drawBubble(canvas: Canvas, fg: Int, hole: Int) {
        val pop = sin(PI_F * pulse)
        canvas.save()
        canvas.translate(0f, 0.6f * sin(TWO_PI * t))
        canvas.scale(1f + 0.12f * pop, 1f + 0.12f * pop, 4f, 2f)
        fill.color = withAlpha(fg, 130)
        path.reset()
        rect.set(-1f, -2f, 8f, 5.5f)
        path.addRoundRect(rect, 3f, 3f, Path.Direction.CW)
        path.moveTo(5.6f, 5f)
        path.lineTo(7.2f, 7.8f)
        path.lineTo(3f, 5.2f)
        path.close()
        canvas.drawPath(path, fill)
        canvas.restore()
        canvas.save()
        canvas.scale(1f + 0.14f * pop, 1f + 0.14f * pop, -2f, -2f)
        path.reset()
        rect.set(-8f, -7f, 4f, 2.5f)
        path.addRoundRect(rect, 3.2f, 3.2f, Path.Direction.CW)
        path.moveTo(-5.8f, 2f)
        path.lineTo(-7.6f, 5.8f)
        path.lineTo(-2f, 2.2f)
        path.close()
        line.strokeWidth = 2.4f
        line.color = hole
        canvas.drawPath(path, line)
        fill.color = fg
        canvas.drawPath(path, fill)
        var g1 = clamp01(t / 0.3f)
        var g2 = clamp01((t - 0.3f) / 0.25f)
        if (t > 0.88f) {
            val k = 1f - (t - 0.88f) / 0.12f
            g1 *= k
            g2 *= k
        }
        line.strokeWidth = 1.5f
        line.color = hole
        if (g1 > 0.03f) canvas.drawLine(-5.5f, -4f, -5.5f + 7f * g1, -4f, line)
        if (g2 > 0.03f) canvas.drawLine(-5.5f, -1.2f, -5.5f + 4.6f * g2, -1.2f, line)
        canvas.restore()
    }
    private fun drawGradient(canvas: Canvas) {
        val c1 = if (gTop == 0 && gBottom == 0) 0xFF4CC2A1.toInt() else gTop
        val c2 = if (gTop == 0 && gBottom == 0) 0xFF4CC2A1.toInt() else gBottom
        var sd = shader
        if (sd == null || shaderTop != c1 || shaderBottom != c2) {
            sd = LinearGradient(0f, -7f, 0f, 7f, c1, c2, Shader.TileMode.MIRROR)
            shader = sd
            shaderTop = c1
            shaderBottom = c2
        }
        mat.reset()
        mat.setTranslate(0f, 28f * t)
        sd.setLocalMatrix(mat)
        rect.set(-7f, -7f, 7f, 7f)
        fill.shader = sd
        canvas.drawRoundRect(rect, 3.6f, 3.6f, fill)
        fill.shader = null
        line.strokeWidth = 1.2f
        line.color = 0xCCFFFFFF.toInt()
        canvas.drawRoundRect(rect, 3.6f, 3.6f, line)
        val k = 2.0f * (0.75f + 0.25f * sin(TWO_PI * t * 2f)) + 2.6f * sin(PI_F * pulse)
        star(canvas, 3.6f, -3.6f, k)
    }
    private fun star(canvas: Canvas, x: Float, y: Float, a: Float) {
        val b = a * 0.26f
        path.reset()
        path.moveTo(x, y - a)
        path.lineTo(x + b, y - b)
        path.lineTo(x + a, y)
        path.lineTo(x + b, y + b)
        path.lineTo(x, y + a)
        path.lineTo(x - b, y + b)
        path.lineTo(x - a, y)
        path.lineTo(x - b, y - b)
        path.close()
        fill.color = Color.WHITE
        canvas.drawPath(path, fill)
    }
}
