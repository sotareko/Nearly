package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
class FlameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    companion object {
        const val MAX_RANK = 12
        private val OUT = intArrayOf(
            0xFF7A6A62.toInt(), 0xFFFF7A2A.toInt(), 0xFFFF5A14.toInt(), 0xFFFF4D00.toInt(),
            0xFFE63B0E.toInt(), 0xFFD3201A.toInt(), 0xFFB0123C.toInt(), 0xFFF5A300.toInt(),
            0xFF1F5FD6.toInt(), 0xFF0E9F6E.toInt(), 0xFFD97706.toInt(), 0xFF7C3AED.toInt(), 0xFF4338CA.toInt()
        )
        private val MID = intArrayOf(
            0xFF988679.toInt(), 0xFFFF9E2C.toInt(), 0xFFFFA42B.toInt(), 0xFFFFB02E.toInt(),
            0xFFFF8A1F.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF4A1C.toInt(), 0xFFFFE066.toInt(),
            0xFF4FA3FF.toInt(), 0xFF34D399.toInt(), 0xFFFBBF24.toInt(), 0xFFC026D3.toInt(), 0xFF93C5FD.toInt()
        )
        private val COR = intArrayOf(
            0xFFB9A99B.toInt(), 0xFFFFE27A.toInt(), 0xFFFFE27A.toInt(), 0xFFFFEB8A.toInt(),
            0xFFFFD84D.toInt(), 0xFFFFE97A.toInt(), 0xFFFFD23F.toInt(), 0xFFFFFFFF.toInt(),
            0xFFBFE3FF.toInt(), 0xFFD1FAE5.toInt(), 0xFFFEF3C7.toInt(), 0xFFF5D0FE.toInt(), 0xFFFFFFFF.toInt()
        )
        private val LCORE = intArrayOf(
            0xB3FFFFFF.toInt(), 0xFFFFA62E.toInt(), 0xFFFFA62E.toInt(), 0xFFFF9A1F.toInt(),
            0xFFFF7A1A.toInt(), 0xFFFF5A14.toInt(), 0xFFE0245E.toInt(), 0xFFFFB300.toInt(),
            0xFF3B82F6.toInt(), 0xFF10B981.toInt(), 0xFFF59E0B.toInt(), 0xFFD946EF.toInt(), 0xFFBFDBFE.toInt()
        )
        private val GLOW = intArrayOf(
            0, 0xFFFF6A00.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF8A1A.toInt(),
            0xFFFF5A14.toInt(), 0xFFFF3B14.toInt(), 0xFFFF1F4D.toInt(), 0xFFFFC83D.toInt(),
            0xFF2F80FF.toInt(), 0xFF22C55E.toInt(), 0xFFFBBF24.toInt(), 0xFFC026D3.toInt(), 0xFF60A5FA.toInt()
        )
        private val TEXT = intArrayOf(
            0xFF9A8A7E.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF8A2B.toInt(), 0xFFFF9A1F.toInt(),
            0xFFFF5A14.toInt(), 0xFFFF3B30.toInt(), 0xFFE0245E.toInt(), 0xFFF5B301.toInt(),
            0xFF4FA3FF.toInt(), 0xFF34D399.toInt(), 0xFFFBBF24.toInt(), 0xFFE879F9.toInt(), 0xFF93C5FD.toInt()
        )
        private val SCALE = floatArrayOf(0.80f, 0.62f, 0.74f, 0.84f, 0.90f, 0.94f, 1.00f, 1.00f, 1.00f, 1.02f, 1.04f, 1.06f, 1.08f)
        private val DUR = longArrayOf(0L, 2100L, 1900L, 1700L, 1500L, 1350L, 1200L, 1600L, 1100L, 1000L, 900L, 850L, 800L)
        private val SPARKS = intArrayOf(0, 1, 2, 3, 4, 5, 7, 8, 9, 10, 11, 12, 12)
        fun rankOf(days: Int): Int = when {
            days >= 90 -> 12
            days >= 75 -> 11
            days >= 60 -> 10
            days >= 50 -> 9
            days >= 40 -> 8
            days >= 30 -> 7
            days >= 22 -> 6
            days >= 15 -> 5
            days >= 10 -> 4
            days >= 6 -> 3
            days >= 3 -> 2
            days >= 1 -> 1
            else -> 0
        }
        fun rankColor(rank: Int): Int = TEXT[rank.coerceIn(0, MAX_RANK)]
    }
    var active: Boolean = false
        set(v) {
            if (field != v) {
                field = v
                restartAnim()
                invalidate()
            }
        }
    var light: Boolean = false
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }
    var rank: Int = 0
        set(v) {
            val c = v.coerceIn(0, MAX_RANK)
            if (field != c) {
                field = c
                restartAnim()
                invalidate()
            }
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outer = Path()
    private val mid = Path()
    private val core = Path()
    private val star = Path()
    private val logRect = RectF()
    private var phase = 0f
    private var anim: ValueAnimator? = null
    private fun tier(): Int = if (!active) 0 else maxOf(1, rank)
    private fun restartAnim() {
        anim?.cancel()
        anim = null
        syncAnim()
    }
    private fun syncAnim() {
        if (active && isAttachedToWindow) {
            if (anim == null) {
                anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = DUR[tier()]
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        phase = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            anim?.cancel()
            anim = null
        }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncAnim()
    }
    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }
    private fun build(
        p: Path, x0: Float, y0: Float, w: Float, h: Float,
        sway: Float, lift: Float, wob: Float
    ) {
        fun x(n: Float) = x0 + n * w
        fun y(n: Float) = y0 + n * h
        val tx = 0.5f + sway * 0.07f
        p.reset()
        p.moveTo(x(tx), y(lift))
        p.cubicTo(x(0.60f + sway * 0.05f), y(0.20f), x(0.90f), y(0.42f), x(0.88f), y(0.70f))
        p.cubicTo(x(0.86f), y(0.90f), x(0.70f), y(1.00f), x(0.50f), y(1.00f))
        p.cubicTo(x(0.30f), y(1.00f), x(0.14f), y(0.90f), x(0.12f), y(0.70f))
        p.cubicTo(x(0.10f), y(0.52f), x(0.24f), y(0.44f), x(0.30f + wob * 0.03f), y(0.28f))
        p.cubicTo(x(0.38f), y(0.38f), x(0.42f), y(0.36f), x(0.44f), y(0.30f))
        p.cubicTo(x(0.44f), y(0.18f), x(0.46f + sway * 0.04f), y(0.10f), x(tx), y(lift))
        p.close()
    }
    private fun drawFlame(
        c: Canvas, x0: Float, y0: Float, bw: Float, bh: Float,
        sway: Float, lift: Float, wob: Float, cO: Int, cM: Int, cC: Int
    ) {
        build(outer, x0, y0, bw, bh, sway, lift, wob)
        build(mid, x0 + bw * 0.17f, y0 + bh * 0.30f, bw * 0.66f, bh * 0.66f,
            sway * 0.8f, lift + 0.05f, -wob)
        build(core, x0 + bw * 0.32f, y0 + bh * 0.52f, bw * 0.36f, bh * 0.42f,
            sway * 0.6f, lift + 0.05f, wob)
        paint.style = Paint.Style.FILL
        paint.color = cO
        c.drawPath(outer, paint)
        paint.color = cM
        c.drawPath(mid, paint)
        paint.color = cC
        c.drawPath(core, paint)
    }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = tier()
        val m = minOf(w, h)
        val pad = m * 0.10f
        val ph = h - 2f * pad
        val fullW = w - 2f * pad
        val logs = t >= 4
        val areaH = if (logs) ph * 0.92f else ph
        val on = t > 0
        val a = (phase * 2.0 * PI).toFloat()
        val sway = if (on) (sin(a) * 0.6f + sin(2f * a + 1f) * 0.4f) else 0f
        val amp = if (t >= 6) 0.09f else 0.05f
        val lift = if (on) 0.03f + amp * (0.5f + 0.5f * sin(2f * a + 0.5f)) else 0.20f
        val wob = if (on) sin(3f * a) else 0f
        val white = 0xFFFFFFFF.toInt()
        val cO: Int
        val cM: Int
        val cC: Int
        if (t == 0) {
            if (light) {
                cO = 0x80FFFFFF.toInt(); cM = 0x99FFFFFF.toInt(); cC = 0xB3FFFFFF.toInt()
            } else {
                cO = OUT[0]; cM = MID[0]; cC = COR[0]
            }
        } else if (light) {
            cO = ColorUtils.blendARGB(OUT[t], white, 0.8f)
            cM = ColorUtils.blendARGB(MID[t], white, 0.5f)
            cC = LCORE[t]
        } else {
            cO = OUT[t]; cM = MID[t]; cC = COR[t]
        }
        if (on) {
            val r = m / 2f
            val gc = if (light) white else GLOW[t]
            val pulse = 0.5f + 0.5f * sin(2f * a)
            val al = (40 + 6 * t + (20 + 4 * t) * pulse).toInt().coerceIn(0, 255)
            glow.shader = RadialGradient(
                w / 2f, h / 2f, r,
                intArrayOf(
                    Color.argb(al, Color.red(gc), Color.green(gc), Color.blue(gc)),
                    Color.argb(0, Color.red(gc), Color.green(gc), Color.blue(gc))
                ),
                floatArrayOf(0.15f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(w / 2f, h / 2f, r, glow)
        }
        if (t >= 7) {
            val sc = if (light) white else 0xFFFFF3B0.toInt()
            val s = m * 0.07f
            val rr = m * 0.5f - s - m * 0.01f
            for (i in 0 until 3) {
                val ang = a + i * (2f * PI.toFloat() / 3f)
                val px = w / 2f + rr * cos(ang)
                val py = h / 2f + rr * sin(ang)
                star.reset()
                star.moveTo(px, py - s)
                star.lineTo(px + s * 0.28f, py - s * 0.28f)
                star.lineTo(px + s, py)
                star.lineTo(px + s * 0.28f, py + s * 0.28f)
                star.lineTo(px, py + s)
                star.lineTo(px - s * 0.28f, py + s * 0.28f)
                star.lineTo(px - s, py)
                star.lineTo(px - s * 0.28f, py - s * 0.28f)
                star.close()
                spark.color = sc
                spark.alpha = (140 + 115 * sin(2f * a + i * 2f)).toInt().coerceIn(0, 255)
                canvas.drawPath(star, spark)
            }
        }
        val bh = areaH * SCALE[t]
        val twin = t >= 5
        val wt = if (twin) minOf(fullW, bh * 1.10f) else 0f
        val mw = if (twin) minOf(wt * 0.64f, bh * 0.80f) else minOf(fullW, bh * 0.80f)
        val x0 = (w - mw) / 2f
        val y0 = pad + (areaH - bh)
        if (twin) {
            val sideW = wt * 0.34f
            val sideH = bh * 0.55f
            val ys = pad + areaH - sideH
            drawFlame(canvas, w / 2f - wt / 2f, ys, sideW, sideH,
                if (on) sin(a + 2f) * 0.6f else 0f, lift, if (on) sin(3f * a + 1f) else 0f, cO, cM, cC)
            drawFlame(canvas, w / 2f + wt / 2f - sideW, ys, sideW, sideH,
                if (on) sin(a + 4f) * 0.6f else 0f, lift, if (on) sin(3f * a + 2f) else 0f, cO, cM, cC)
        }
        drawFlame(canvas, x0, y0, mw, bh, sway, lift, wob, cO, cM, cC)
        val n = SPARKS[t]
        if (on && n > 0) {
            val spread = if (twin) wt else mw
            val from = if (t >= 6) 0.70f else 0.55f
            for (i in 0 until n) {
                val tt = (phase + i.toFloat() / n) % 1f
                val frac = 0.2f + 0.6f * ((i * 0.37f) % 1f)
                val sx = w / 2f + (frac - 0.5f) * spread * 0.9f +
                        sin(((tt * 2f + i) * 2.0 * PI).toFloat()) * 0.05f * spread
                val sy = y0 + bh * (from - from * tt + 0.0f)
                spark.color = if (t >= 5 && i % 2 == 1) cM else cC
                spark.alpha = (255 * (1f - tt)).toInt().coerceIn(0, 255)
                canvas.drawCircle(sx, sy, m * (0.03f + 0.004f * t) * (1f - 0.5f * tt), spark)
            }
        }
        if (logs) {
            val lh = ph * 0.085f
            val lw = fullW * 0.78f
            val yb = h - pad
            val left = w / 2f - lw / 2f
            val c1 = if (light) 0xFF8A4A16.toInt() else 0xFF6D4326.toInt()
            val c2 = if (light) 0xFFA55F22.toInt() else 0xFF8A5A33.toInt()
            for (k in 0 until 2) {
                canvas.save()
                canvas.rotate(if (k == 0) -6f else 6f, w / 2f, yb - lh / 2f)
                logRect.set(left, yb - lh, left + lw, yb)
                paint.color = if (k == 0) c1 else c2
                canvas.drawRoundRect(logRect, lh / 2f, lh / 2f, paint)
                canvas.restore()
            }
        }
    }
}
