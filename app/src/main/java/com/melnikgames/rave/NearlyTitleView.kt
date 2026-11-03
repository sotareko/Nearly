package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import android.text.TextPaint
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.widget.NestedScrollView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
class NearlyTitleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : AppCompatTextView(context, attrs, defStyleAttr) {
    private companion object {
        const val SPREAD_MS = 560f      // разъезд
        const val WIND_MS = 140f        // замах перед ударом
        const val SLAM_START = 860f     // начало удара
        const val SLAM_MS = 130f        // сам удар (очень быстро)
        const val IMPACT_MS = SLAM_START + SLAM_MS
        const val END_MS = IMPACT_MS + 800f
    }
    private val TWO_PI = (2.0 * PI).toFloat()
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val star = Path()
    private val shaderMatrix = Matrix()
    private val overshoot = OvershootInterpolator(2.4f)
    private var shader: LinearGradient? = null
    private var shaderW = 0f
    private var t0 = SystemClock.uptimeMillis()
    private var tap = -1L
    private var hit = false
    private var cxs = FloatArray(0)
    private var tx = FloatArray(0)   // целевой сдвиг по X, px
    private var ty = FloatArray(0)   // целевой сдвиг по Y, px
    private var rt = FloatArray(0)   // целевой поворот, град
    private var sz = FloatArray(0)   // целевой масштаб
    private var dly = FloatArray(0)  // задержка старта, мс
    private var wp = FloatArray(0)   // фаза дрожания
    private var ws = FloatArray(0)   // частота дрожания
    private val loc = IntArray(2)
    private val fo = FloatArray(5) // dx, dy, rot, sx, sy
    private val sparkColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFF472B6.toInt(), 0xFFC4B5FD.toInt())
    private val ticker = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { invalidate() }
    }
    init {
        setOnClickListener { burst() }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        t0 = SystemClock.uptimeMillis()
        var p = parent
        var n = 0
        while (p is ViewGroup && n < 4) {
            if (p is NestedScrollView || p is android.widget.ScrollView) break
            p.clipChildren = false
            p.clipToPadding = false
            p = p.parent
            n++
        }
        ticker.start()
    }
    override fun onDetachedFromWindow() {
        ticker.cancel()
        super.onDetachedFromWindow()
    }
    fun burst(force: Boolean = false) {
        val s = text?.toString().orEmpty()
        val n = s.length
        if (n < 2) return
        val nowAbs = SystemClock.uptimeMillis()
        if (!force && nowAbs - t0 < 1400L) return                 // ещё играет появление
        if (tap >= 0L && nowAbs - tap < END_MS) return  // уже идёт
        tp.set(paint)
        val size = tp.textSize
        val total = tp.measureText(s)
        if (cxs.size != n) {
            cxs = FloatArray(n); tx = FloatArray(n); ty = FloatArray(n); rt = FloatArray(n)
            sz = FloatArray(n); dly = FloatArray(n); wp = FloatArray(n); ws = FloatArray(n)
        }
        for (i in 0 until n) {
            cxs[i] = tp.measureText(s, 0, i) + tp.measureText(s[i].toString()) / 2f
        }
        getLocationInWindow(loc)
        val d = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels.toFloat()
        val m = 14f * d
        val x0 = loc[0] + paddingLeft.toFloat()
        val rnd = Random.Default
        val reach = size * (1.4f + rnd.nextFloat() * 2.8f)   // общий размах по X
        val radial = rnd.nextFloat()                         // 0 = хаос, 1 = веер от точки
        val anchor = total * rnd.nextFloat()                 // откуда «взрыв»
        val vert = size * (0.4f + rnd.nextFloat() * 0.7f)    // размах по Y
        val rotMax = 25f + rnd.nextFloat() * 200f            // размах поворота
        val step = 40f + rnd.nextFloat() * 40f               // шаг волны между буквами, мс
        for (i in 0 until n) {
            val wi = tp.measureText(s[i].toString())
            val center = x0 + cxs[i]
            val lo = min(0f, (m + wi / 2f - center) * 0.85f)
            val hi = max(0f, (screenW - m - wi / 2f - center) * 0.85f)
            val rel = cxs[i] - anchor
            val dir = if (rel == 0f) (if (rnd.nextBoolean()) 1f else -1f) else (if (rel > 0f) 1f else -1f)
            val fan = dir * reach * (0.3f + 0.7f * rnd.nextFloat())
            val scatter = (rnd.nextFloat() * 2f - 1f) * reach
            tx[i] = (radial * fan + (1f - radial) * scatter).coerceIn(lo, hi)
            ty[i] = (rnd.nextFloat() * 2f - 1f) * vert
            rt[i] = (rnd.nextFloat() * 2f - 1f) * rotMax
            sz[i] = 0.85f + rnd.nextFloat() * 0.7f
            dly[i] = i * step + rnd.nextFloat() * 25f
            wp[i] = rnd.nextFloat() * TWO_PI
            ws[i] = 7f + rnd.nextFloat() * 6f
        }
        hit = false
        tap = nowAbs
    }
    private fun spreadOf(bt: Float, i: Int): Float {
        if (bt < SLAM_START) {
            val t = ((bt - dly[i]) / (SPREAD_MS - 130f)).coerceIn(0f, 1f)
            val o = 1f - (1f - t) * (1f - t) * (1f - t)
            val w = ((bt - (SLAM_START - WIND_MS)) / WIND_MS).coerceIn(0f, 1f)
            return o + 0.08f * w * w
        }
        if (bt < IMPACT_MS) {
            val u = ((bt - SLAM_START) / SLAM_MS).coerceIn(0f, 1f)
            return 1.08f * (1f - u * u * u * u)
        }
        val tau = (bt - IMPACT_MS) / 1000f
        return -0.14f * exp(-tau * 10f) * sin(tau * TWO_PI / 0.22f)
    }
    private fun fx(i: Int, spv: Float, bt: Float, tau: Float) {
        val spc = spv.coerceIn(0f, 1.08f)
        val tt = bt / 1000f
        fo[0] = tx[i] * spv
        fo[1] = ty[i] * spv + sin(tt * ws[i] + wp[i]) * 0.03f * textSize * spc
        fo[2] = rt[i] * spc + sin(tt * (ws[i] - 1f) + wp[i] * 2f) * 4f * spc
        val base = 1f + (sz[i] - 1f) * spc
        val imp = if (tau >= 0f) exp(-tau * 10f) * cos(tau * TWO_PI / 0.2f) else 0f
        fo[3] = base + 0.2f * imp
        fo[4] = base - 0.2f * imp
    }
    private fun fr(x: Float): Float = x - floor(x)
    private fun letter(
        c: Canvas, ch: String, x: Float, base: Float, w: Float, size: Float,
        dx: Float, dy: Float, rot: Float, sx: Float, sy: Float, alpha: Int
    ) {
        tp.alpha = alpha.coerceIn(0, 255)
        val px = x + w / 2f
        val py = base - size * 0.35f
        c.save()
        c.translate(dx, dy)
        c.rotate(rot, px, py)
        c.scale(sx, sy, px, py)
        c.drawText(ch, x, base, tp)
        c.restore()
    }
    override fun onDraw(canvas: Canvas) {
        val s = text?.toString().orEmpty()
        if (s.isEmpty()) return
        tp.set(paint)
        val size = tp.textSize
        val nowAbs = SystemClock.uptimeMillis()
        val now = (nowAbs - t0).toFloat()
        val total = tp.measureText(s)
        val gw = max(total * 1.6f, 1f)
        if (shader == null || shaderW != gw) {
            shader = LinearGradient(
                0f, 0f, gw, 0f,
                intArrayOf(
                    0xFFFFFFFF.toInt(),
                    0xFFC4B5FD.toInt(),
                    0xFFF472B6.toInt(),
                    0xFF8B5CF6.toInt(),
                    0xFFFFFFFF.toInt()
                ),
                null,
                Shader.TileMode.REPEAT
            )
            shaderW = gw
        }
        val sh = shader!!
        val shift = (now % 3600f) / 3600f * gw
        shaderMatrix.setTranslate(paddingLeft + shift, 0f)
        sh.setLocalMatrix(shaderMatrix)
        tp.shader = sh
        var bt = if (tap >= 0L) (nowAbs - tap).toFloat() else -1f
        if (bt > END_MS) {
            tap = -1L
            bt = -1f
        }
        val bursting = bt >= 0f && cxs.size == s.length
        val tau = if (bursting && bt >= IMPACT_MS) (bt - IMPACT_MS) / 1000f else -1f
        if (bursting && !hit && bt >= IMPACT_MS) {
            hit = true
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        val flash = if (tau >= 0f) exp(-tau * 9f) else 0f
        val ghosts = if (bursting && bt >= SLAM_START && bt < IMPACT_MS) 2 else 0
        val pulse = 0.5f + 0.5f * sin(TWO_PI * now / 2600f)
        tp.setShadowLayer(
            size * (0.16f + 0.14f * pulse + 0.5f * flash), 0f, 0f,
            Color.argb(
                (160 + 95 * flash).toInt().coerceAtMost(255),
                (168 + 76 * flash).toInt(),
                (85 + 29 * flash).toInt(),
                (247 - 65 * flash).toInt()
            )
        )
        val base = baseline.toFloat()
        val settle = ((now - 1500f) / 1000f).coerceIn(0f, 1f)
        for (i in s.indices) {
            val ch = s[i].toString()
            val x = paddingLeft + tp.measureText(s, 0, i)
            val w = tp.measureText(ch)
            val lt = ((now - i * 150f) / 750f).coerceIn(0f, 1f)
            val e = overshoot.getInterpolation(lt)
            val wave = sin(TWO_PI * now / 2400f - i * 0.9f) * size * 0.05f * settle
            val dy = -(1f - e) * size * 0.9f + wave
            val sc = 0.5f + 0.5f * e
            val a = (255f * min(1f, lt * 3f)).toInt()
            if (bursting && lt >= 1f) {
                val sp = spreadOf(bt, i)
                for (g in ghosts downTo 0) {
                    fx(i, sp + g * 0.16f, bt, tau)
                    val al = if (g == 0) a else (a * 0.26f / g).toInt()
                    letter(canvas, ch, x, base, w, size,
                        fo[0], dy + fo[1], fo[2], sc * fo[3], sc * fo[4], al)
                }
            } else {
                letter(canvas, ch, x, base, w, size, 0f, dy, 0f, sc, sc, a)
            }
        }
        if (bursting && tau in 0f..0.5f) {
            val p = tau / 0.5f
            val ease = 1f - (1f - p) * (1f - p) * (1f - p)
            val cy = base - size * 0.35f
            for (j in 1 until s.length) {
                val jx = paddingLeft + tp.measureText(s, 0, j)
                for (q in 0 until 4) {
                    val up = if (q < 2) -1f else 1f
                    val side = if (q % 2 == 0) -1f else 1f
                    val ang = up * (PI.toFloat() / 2f) +
                        side * (0.35f + 0.5f * fr(j * 0.61f + q * 0.29f + wp[j] * 0.1f))
                    val dist = size * (0.2f + (0.55f + 0.5f * fr(j * 0.37f + q * 0.53f + wp[j] * 0.1f)) * ease)
                    val px = jx + cos(ang) * dist
                    val py = cy + sin(ang) * dist * 0.9f
                    fxPaint.color = sparkColors[(j + q) % sparkColors.size]
                    fxPaint.alpha = (255f * (1f - p)).toInt().coerceIn(0, 255)
                    canvas.drawCircle(px, py, size * 0.03f * (1f - p) + 0.6f, fxPaint)
                }
            }
        }
        val k = max(0f, sin(TWO_PI * now / 2800f))
        if (!bursting && now > 1600f && k > 0.02f) {
            val r = size * 0.2f * k * k
            val cx = paddingLeft + total - size * 0.05f
            val cy = base - size * 0.78f
            star.reset()
            star.moveTo(0f, -r)
            star.quadTo(0f, 0f, r, 0f)
            star.quadTo(0f, 0f, 0f, r)
            star.quadTo(0f, 0f, -r, 0f)
            star.quadTo(0f, 0f, 0f, -r)
            star.close()
            starPaint.setShadowLayer(r * 0.8f, 0f, 0f, 0xFFF472B6.toInt())
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(now * 0.05f)
            canvas.drawPath(star, starPaint)
            canvas.restore()
        }
    }
}
