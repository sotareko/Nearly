package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import java.util.Random
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
class ParticlesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private companion object {
        const val DUST = 0
        const val ORB = 1
        const val BOKEH = 2
        const val STAR = 3
    }
    private class P(val kind: Int, val col: Int) {
        var x = 0f      // 0..1 по ширине
        var y = 0f      // 0..1 по высоте (может выходить за границы на размер частицы)
        var vy = 0f     // скорость вверх, доля высоты в секунду
        var half = 0f   // половина размера отрисовки, px
        var alpha = 0f
        var ph = 0f
        var ts = 0f     // скорость мерцания
        var amp = 0f    // амплитуда покачивания по X (доля ширины)
        var wf = 0f     // частота покачивания
        var par = 0f    // коэффициент параллакса
    }
    private val d = resources.displayMetrics.density
    private val tau = (2.0 * PI).toFloat()
    private val rnd = Random(77)
    private val palette = intArrayOf(
        0xFFA78BFA.toInt(), // фиолетовый
        0xFFF472B6.toInt(), // розовый
        0xFF67E8F9.toInt(), // голубой
        0xFFFDF4FF.toInt()  // тёплый белый
    )
    private val glowSprites = arrayOfNulls<Bitmap>(palette.size)
    private val bokehSprites = arrayOfNulls<Bitmap>(palette.size)
    private val starSprites = arrayOfNulls<Bitmap>(palette.size)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val dst = RectF()
    private val ps = ArrayList<P>()
    private var time = 0f
    private var last = 0L
    private var parallax = 0f
    private var animator: ValueAnimator? = null
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        for (i in palette.indices) {
            glowSprites[i] = makeGlow(palette[i])
            bokehSprites[i] = makeBokeh(palette[i])
            starSprites[i] = makeStar(palette[i])
        }
        repeat(34) { add(DUST) }
        repeat(15) { add(ORB) }
        repeat(6) { add(BOKEH) }
        repeat(7) { add(STAR) }
    }
    fun setScroll(y: Float) {
        parallax = y
        invalidate()
    }
    private fun makeGlow(color: Int): Bitmap {
        val s = 64
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val core = ColorUtils.blendARGB(color, 0xFFFFFFFF.toInt(), 0.75f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            s / 2f, s / 2f, s / 2f,
            intArrayOf(
                core,
                ColorUtils.setAlphaComponent(color, 230),
                ColorUtils.setAlphaComponent(color, 60),
                ColorUtils.setAlphaComponent(color, 0)
            ),
            floatArrayOf(0f, 0.18f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(s / 2f, s / 2f, s / 2f, p)
        return bmp
    }
    private fun makeBokeh(color: Int): Bitmap {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rim = ColorUtils.blendARGB(color, 0xFFFFFFFF.toInt(), 0.35f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            s / 2f, s / 2f, s / 2f,
            intArrayOf(
                ColorUtils.setAlphaComponent(color, 34),
                ColorUtils.setAlphaComponent(color, 52),
                ColorUtils.setAlphaComponent(rim, 120),
                ColorUtils.setAlphaComponent(rim, 0)
            ),
            floatArrayOf(0f, 0.72f, 0.90f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(s / 2f, s / 2f, s / 2f, p)
        return bmp
    }
    private fun makeStar(color: Int): Bitmap {
        val s = 96
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val hot = ColorUtils.blendARGB(color, 0xFFFFFFFF.toInt(), 0.8f)
        val clear = ColorUtils.setAlphaComponent(hot, 0)
        val half = s / 2f
        val g = Paint(Paint.ANTI_ALIAS_FLAG)
        g.shader = RadialGradient(
            half, half, half * 0.55f,
            intArrayOf(hot, ColorUtils.setAlphaComponent(color, 110), clear),
            floatArrayOf(0f, 0.35f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(half, half, half * 0.55f, g)
        fun spikes(len: Float, thick: Float, alpha: Int) {
            val a = ColorUtils.setAlphaComponent(hot, alpha)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG)
            sp.shader = LinearGradient(
                half - len, 0f, half + len, 0f,
                intArrayOf(clear, a, clear),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(half - len, half - thick, half + len, half + thick, sp)
            c.save()
            c.rotate(90f, half, half)
            c.drawRect(half - len, half - thick, half + len, half + thick, sp)
            c.restore()
        }
        spikes(half, 1.6f, 255)           // основные лучи
        c.save()
        c.rotate(45f, half, half)
        spikes(half * 0.5f, 1.1f, 170)    // короткие диагональные
        c.restore()
        return bmp
    }
    private fun add(kind: Int) {
        val p = P(kind, rnd.nextInt(palette.size))
        ps.add(p)
        spawn(p, true)
    }
    private fun spawn(p: P, anywhere: Boolean) {
        p.x = rnd.nextFloat()
        p.ph = rnd.nextFloat() * tau
        when (p.kind) {
            DUST -> {
                p.half = (1.6f + rnd.nextFloat() * 1.8f) * d
                p.alpha = 0.40f + rnd.nextFloat() * 0.45f
                p.vy = -(0.006f + rnd.nextFloat() * 0.010f)
                p.ts = 0.7f + rnd.nextFloat() * 1.6f
                p.amp = 0.006f + rnd.nextFloat() * 0.010f
                p.wf = 0.25f + rnd.nextFloat() * 0.35f
                p.par = 0.05f
            }
            ORB -> {
                p.half = (5f + rnd.nextFloat() * 6f) * d
                p.alpha = 0.55f + rnd.nextFloat() * 0.35f
                p.vy = -(0.012f + rnd.nextFloat() * 0.020f)
                p.ts = 0.5f + rnd.nextFloat() * 1.0f
                p.amp = 0.015f + rnd.nextFloat() * 0.020f
                p.wf = 0.20f + rnd.nextFloat() * 0.30f
                p.par = 0.11f
            }
            BOKEH -> {
                p.half = (20f + rnd.nextFloat() * 28f) * d
                p.alpha = 0.55f + rnd.nextFloat() * 0.35f
                p.vy = -(0.004f + rnd.nextFloat() * 0.008f)
                p.ts = 0.25f + rnd.nextFloat() * 0.35f
                p.amp = 0.025f + rnd.nextFloat() * 0.030f
                p.wf = 0.10f + rnd.nextFloat() * 0.15f
                p.par = 0.24f
            }
            else -> { // STAR
                p.half = (7f + rnd.nextFloat() * 6f) * d
                p.alpha = 0.75f + rnd.nextFloat() * 0.25f
                p.vy = -(0.008f + rnd.nextFloat() * 0.014f)
                p.ts = 0.55f + rnd.nextFloat() * 0.9f
                p.amp = 0.010f + rnd.nextFloat() * 0.015f
                p.wf = 0.20f + rnd.nextFloat() * 0.25f
                p.par = 0.15f
            }
        }
        val h = max(height, 1).toFloat()
        p.y = if (anywhere) rnd.nextFloat() else 1f + p.half / h
    }
    private fun step(dt: Float) {
        time += dt
        val h = max(height, 1).toFloat()
        for (p in ps) {
            p.y += p.vy * dt
            if (p.y * h < -p.half) spawn(p, false)
        }
    }
    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        for (p in ps) {
            val pad = p.half
            val span = h + 2f * pad
            var y = p.y * h - parallax * p.par + pad
            y %= span
            if (y < 0f) y += span
            val ny = y / span
            y -= pad
            y += pad * 0.12f * sin(time * p.wf * 1.3f + p.ph)
            val edge = smooth(min(ny, 1f - ny) * 5f)
            if (edge <= 0.01f) continue
            val x = w * (p.x + p.amp * sin(time * p.wf + p.ph))
            val tw = 0.5f + 0.5f * sin(time * p.ts + p.ph * 1.7f)
            var a: Float
            var scale = 1f
            val bmp: Bitmap?
            when (p.kind) {
                DUST -> {
                    a = p.alpha * (0.45f + 0.55f * tw)
                    bmp = glowSprites[p.col]
                }
                ORB -> {
                    a = p.alpha * (0.6f + 0.4f * tw)
                    scale = 0.92f + 0.08f * tw
                    bmp = glowSprites[p.col]
                }
                BOKEH -> {
                    a = p.alpha * (0.65f + 0.35f * tw)
                    scale = 1f + 0.06f * sin(time * p.ts + p.ph)
                    bmp = bokehSprites[p.col]
                }
                else -> {
                    val f = tw * tw * tw // резкие вспышки
                    a = p.alpha * f
                    scale = 0.55f + 0.45f * f
                    bmp = starSprites[p.col]
                }
            }
            if (bmp == null) continue
            a *= edge
            val al = (a * 255f).toInt()
            if (al <= 2) continue
            paint.alpha = if (al > 255) 255 else al
            val r = p.half * scale
            dst.set(x - r, y - r, x + r, y + r)
            if (p.kind == STAR) {
                c.save()
                c.rotate(25f * sin(time * 0.35f + p.ph), x, y)
                c.drawBitmap(bmp, null, dst, paint)
                c.restore()
            } else {
                c.drawBitmap(bmp, null, dst, paint)
            }
        }
    }
    private fun startAnim() {
        if (animator != null) return
        last = 0L
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 1000L
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            val now = System.nanoTime()
            val dt = if (last == 0L) 0.016f
            else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
            last = now
            step(dt)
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
