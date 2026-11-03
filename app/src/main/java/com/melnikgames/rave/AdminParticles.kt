package com.melnikgames.rave
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
class ParticleBackground(ctx: Context) : View(ctx) {
    private val n = 64
    private val px = FloatArray(n)
    private val py = FloatArray(n)
    private val pr = FloatArray(n)
    private val pv = FloatArray(n)
    private val pw = FloatArray(n)
    private val pf = FloatArray(n)
    private val ph = FloatArray(n)
    private val ps = FloatArray(n)
    private val pa = FloatArray(n)
    private val prs = FloatArray(n)
    private val pz = FloatArray(n)
    private val pushX = FloatArray(n)
    private val pushY = FloatArray(n)
    private val pc = IntArray(n)
    private val pt = IntArray(n) // 0 точка, 1 искра, 2 боке-кольцо
    private val bn = 56
    private val bx = FloatArray(bn)
    private val by = FloatArray(bn)
    private val bvx = FloatArray(bn)
    private val bvy = FloatArray(bn)
    private val bl = FloatArray(bn)
    private val bm = FloatArray(bn)
    private val bc = IntArray(bn)
    private var bi = 0
    private val rn = 3
    private val rx = FloatArray(rn)
    private val ry = FloatArray(rn)
    private val rt = FloatArray(rn) { -1f }
    private var ri = 0
    private var tx = 0f
    private var ty = 0f
    private var tOn = false
    private var tAmt = 0f
    private var moveClock = 0f
    private val loc = IntArray(2)
    private var ssWait = 2.5f
    private var ssLife = -1f
    private var ssx = 0f
    private var ssy = 0f
    private var ssvx = 0f
    private var ssvy = 0f
    private val rnd = java.util.Random()
    private val dens = ctx.resources.displayMetrics.density
    private val palette = intArrayOf(0xE1D4FF, 0xC4B5FD, 0xFF9AD5, 0x7DE3FF, 0xFFFFFF, 0xB388FF)
    private val bg = Paint()
    private val glowA = Paint()
    private val glowB = Paint()
    private val glowC = Paint()
    private var shA: RadialGradient? = null
    private var shB: RadialGradient? = null
    private var shC: RadialGradient? = null
    private val mA = Matrix()
    private val mB = Matrix()
    private val mC = Matrix()
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var anim: ValueAnimator? = null
    private var last = 0L
    private var time = 0f
    init {
        for (i in 0 until n) pz[i] = 0.2f + 0.8f * i / (n - 1f)
    }
    private fun spawn(i: Int, anywhere: Boolean) {
        val z = pz[i]
        val r = rnd.nextFloat()
        pt[i] = when {
            z > 0.78f && r < 0.45f -> 2
            r < 0.2f -> 1
            else -> 0
        }
        pr[i] = when (pt[i]) {
            2 -> (7f + rnd.nextFloat() * 10f) * dens
            1 -> (1.6f + rnd.nextFloat() * 1.6f) * dens * (0.7f + z * 0.6f)
            else -> (0.9f + rnd.nextFloat() * 2.6f) * dens * (0.55f + z * 0.8f)
        }
        px[i] = rnd.nextFloat() * width
        py[i] = if (anywhere) rnd.nextFloat() * height else height + pr[i] * 3f
        pv[i] = (5f + 28f * z) * dens * (0.7f + rnd.nextFloat() * 0.6f)
        pw[i] = (4f + rnd.nextFloat() * 16f) * dens
        pf[i] = 0.3f + rnd.nextFloat() * 0.9f
        ph[i] = rnd.nextFloat() * 6.2832f
        ps[i] = 0.6f + rnd.nextFloat() * 1.8f
        pa[i] = rnd.nextFloat() * 6.2832f
        prs[i] = (rnd.nextFloat() - 0.5f) * 1.6f
        pc[i] = if (rnd.nextFloat() < 0.55f) palette[rnd.nextInt(2)] else palette[rnd.nextInt(palette.size)]
        pushX[i] = 0f
        pushY[i] = 0f
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        bg.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF45208F.toInt(), 0xFF2C1466.toInt(), 0xFF190A3D.toInt()),
            null, Shader.TileMode.CLAMP
        )
        shA = RadialGradient(0f, 0f, w * 0.75f, 0x667C4DFF, 0x007C4DFF, Shader.TileMode.CLAMP)
        shB = RadialGradient(0f, 0f, w * 0.80f, 0x55B388FF, 0x00B388FF, Shader.TileMode.CLAMP)
        shC = RadialGradient(0f, 0f, w * 0.60f, 0x337DE3FF, 0x007DE3FF, Shader.TileMode.CLAMP)
        glowA.shader = shA
        glowB.shader = shB
        glowC.shader = shC
        for (i in 0 until n) spawn(i, true)
    }
    fun pointer(rawX: Float, rawY: Float, action: Int) {
        getLocationOnScreen(loc)
        val x = rawX - loc[0]
        val y = rawY - loc[1]
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                tOn = true; tx = x; ty = y
                burst(x, y, 18, 1f)
                rx[ri] = x; ry[ri] = y; rt[ri] = 0f
                ri = (ri + 1) % rn
            }
            MotionEvent.ACTION_MOVE -> { tOn = true; tx = x; ty = y }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> tOn = false
        }
    }
    private fun burst(x: Float, y: Float, count: Int, power: Float) {
        for (k in 0 until count) {
            val a = rnd.nextFloat() * 6.2832f
            val s = (40f + rnd.nextFloat() * 220f) * dens * power
            bx[bi] = x; by[bi] = y
            bvx[bi] = cos(a) * s; bvy[bi] = sin(a) * s
            bm[bi] = 0.5f + rnd.nextFloat() * 0.7f
            bl[bi] = bm[bi]
            bc[bi] = palette[rnd.nextInt(palette.size)]
            bi = (bi + 1) % bn
        }
    }
    private fun start() {
        if (anim != null) return
        last = 0L
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = System.nanoTime()
                val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                step(dt)
                invalidate()
            }
            start()
        }
    }
    private fun step(dt: Float) {
        if (width <= 0 || height <= 0) return
        time += dt
        tAmt += ((if (tOn) 1f else 0f) - tAmt) * min(1f, dt * 8f)
        val damp = max(0f, 1f - 2.4f * dt)
        val reach = 130f * dens
        val reach2 = reach * reach
        if (tOn) {
            moveClock += dt
            if (moveClock > 0.045f) { moveClock = 0f; burst(tx, ty, 1, 0.35f) }
        }
        for (i in 0 until n) {
            val sway = sin(time * pf[i] + ph[i]) * pw[i]
            py[i] -= pv[i] * dt
            px[i] += (sway + pushX[i]) * dt
            py[i] += pushY[i] * dt
            pushX[i] *= damp
            pushY[i] *= damp
            pa[i] += prs[i] * dt
            if (tAmt > 0.01f) {
                val dx = px[i] - tx
                val dy = py[i] - ty
                val d2 = dx * dx + dy * dy
                if (d2 < reach2 && d2 > 1f) {
                    val d = sqrt(d2)
                    val f = 1f - d / reach
                    val k = f * f * 1400f * dens * dt * tAmt * (0.4f + pz[i])
                    pushX[i] += dx / d * k
                    pushY[i] += dy / d * k
                }
            }
            val m = pr[i] * 4f + dens * 40f
            if (py[i] < -m || py[i] > height + m * 2f || px[i] < -m || px[i] > width + m) spawn(i, false)
        }
        val drag = max(0f, 1f - 2.8f * dt)
        for (k in 0 until bn) {
            if (bl[k] <= 0f) continue
            bl[k] -= dt
            bx[k] += bvx[k] * dt
            by[k] += bvy[k] * dt
            bvx[k] *= drag
            bvy[k] = bvy[k] * drag + 40f * dens * dt
        }
        for (k in 0 until rn) {
            if (rt[k] >= 0f) { rt[k] += dt; if (rt[k] > 0.9f) rt[k] = -1f }
        }
        if (ssLife < 0f) {
            ssWait -= dt
            if (ssWait <= 0f) {
                ssx = width * (0.4f + rnd.nextFloat() * 0.6f)
                ssy = height * rnd.nextFloat() * 0.35f
                ssvx = -(500f + rnd.nextFloat() * 300f) * dens
                ssvy = (300f + rnd.nextFloat() * 200f) * dens
                ssLife = 1f
                ssWait = 3f + rnd.nextFloat() * 5f
            }
        } else {
            ssLife -= dt * 1.1f
            ssx += ssvx * dt
            ssy += ssvy * dt
            if (ssLife <= 0f) ssLife = -1f
        }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); start() }
    override fun onDetachedFromWindow() {
        anim?.cancel(); anim = null
        super.onDetachedFromWindow()
    }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        c.drawRect(0f, 0f, w, h, bg)
        val a1 = shA; val b1 = shB; val c1 = shC
        if (a1 != null && b1 != null && c1 != null) {
            mA.setTranslate(w * (0.85f + 0.12f * sin(time * 0.23f)), h * (0.13f + 0.07f * cos(time * 0.19f)))
            a1.setLocalMatrix(mA)
            c.drawRect(0f, 0f, w, h, glowA)
            mB.setTranslate(w * (0.10f + 0.10f * cos(time * 0.17f)), h * (0.90f + 0.05f * sin(time * 0.27f)))
            b1.setLocalMatrix(mB)
            c.drawRect(0f, 0f, w, h, glowB)
            mC.setTranslate(w * (0.50f + 0.30f * sin(time * 0.13f)), h * (0.50f + 0.15f * cos(time * 0.11f)))
            c1.setLocalMatrix(mC)
            c.drawRect(0f, 0f, w, h, glowC)
        }
        if (tAmt > 0.02f) {
            dot.style = Paint.Style.FILL
            dot.color = ((tAmt * 20f).toInt() shl 24) or 0xB388FF
            c.drawCircle(tx, ty, 95f * dens, dot)
            c.drawCircle(tx, ty, 62f * dens, dot)
            c.drawCircle(tx, ty, 34f * dens, dot)
        }
        val link = 105f * dens
        val link2 = link * link
        line.strokeWidth = max(1f, dens * 0.8f)
        for (i in 0 until n) {
            if (pt[i] != 0) continue
            for (j in i + 1 until n) {
                if (pt[j] != 0) continue
                val dx = px[i] - px[j]
                val dy = py[i] - py[j]
                val d2 = dx * dx + dy * dy
                if (d2 < link2) {
                    val f = 1f - sqrt(d2) / link
                    val a = (f * 70f * (min(pz[i], pz[j]) + 0.2f)).toInt()
                    line.color = (a shl 24) or 0xC4B5FD
                    c.drawLine(px[i], py[i], px[j], py[j], line)
                }
            }
        }
        if (tAmt > 0.05f) {
            val tl = 150f * dens
            line.strokeWidth = dens * 1.2f
            for (i in 0 until n) {
                if (pt[i] == 2) continue
                val dx = px[i] - tx
                val dy = py[i] - ty
                val d2 = dx * dx + dy * dy
                if (d2 < tl * tl) {
                    val f = 1f - sqrt(d2) / tl
                    val a = (f * 170f * tAmt).toInt()
                    line.color = (a shl 24) or 0xE1D4FF
                    c.drawLine(px[i], py[i], tx, ty, line)
                }
            }
        }
        for (i in 0 until n) {
            val tw = 0.5f + 0.5f * sin(time * ps[i] + ph[i])
            val base = 0.3f + 0.7f * pz[i]
            val col = pc[i]
            when (pt[i]) {
                0 -> {
                    val a = ((40f + 170f * tw) * base).toInt()
                    dot.style = Paint.Style.FILL
                    dot.color = (a shl 24) or col
                    c.drawCircle(px[i], py[i], pr[i], dot)
                    dot.color = ((a / 4) shl 24) or col
                    c.drawCircle(px[i], py[i], pr[i] * 2.8f, dot)
                }
                1 -> {
                    val a = ((60f + 190f * tw) * base).toInt().coerceAtMost(255)
                    val len = pr[i] * 3.4f * (0.5f + tw)
                    val ca = cos(pa[i])
                    val sa = sin(pa[i])
                    line.strokeWidth = max(1f, pr[i] * 0.45f)
                    line.color = (a shl 24) or col
                    c.drawLine(px[i] - ca * len, py[i] - sa * len, px[i] + ca * len, py[i] + sa * len, line)
                    c.drawLine(px[i] + sa * len, py[i] - ca * len, px[i] - sa * len, py[i] + ca * len, line)
                    dot.style = Paint.Style.FILL
                    dot.color = ((a / 3) shl 24) or col
                    c.drawCircle(px[i], py[i], pr[i] * 1.8f, dot)
                    dot.color = (a shl 24) or 0xFFFFFF
                    c.drawCircle(px[i], py[i], pr[i] * 0.7f, dot)
                }
                else -> {
                    val a = ((18f + 22f * tw) * base).toInt()
                    dot.style = Paint.Style.FILL
                    dot.color = (a shl 24) or col
                    c.drawCircle(px[i], py[i], pr[i], dot)
                    ring.strokeWidth = dens
                    ring.color = (min(255, (a * 2.2f).toInt()) shl 24) or col
                    c.drawCircle(px[i], py[i], pr[i], ring)
                }
            }
        }
        for (k in 0 until bn) {
            if (bl[k] <= 0f) continue
            val f = bl[k] / bm[k]
            val a = (f * 230f).toInt()
            val r = dens * (0.8f + 2.2f * f)
            line.strokeWidth = r * 1.2f
            line.color = ((a / 2) shl 24) or bc[k]
            c.drawLine(bx[k], by[k], bx[k] - bvx[k] * 0.05f, by[k] - bvy[k] * 0.05f, line)
            dot.style = Paint.Style.FILL
            dot.color = (a shl 24) or bc[k]
            c.drawCircle(bx[k], by[k], r, dot)
        }
        for (k in 0 until rn) {
            if (rt[k] < 0f) continue
            val f = rt[k] / 0.9f
            val r = dens * (10f + 130f * (1f - (1f - f) * (1f - f)))
            ring.strokeWidth = dens * (2.4f * (1f - f) + 0.6f)
            ring.color = (((1f - f) * 140f).toInt() shl 24) or 0xE1D4FF
            c.drawCircle(rx[k], ry[k], r, ring)
        }
        if (ssLife > 0f) {
            val fa = min(min(1f, ssLife * 3f), min(1f, (1f - ssLife) * 8f))
            for (k in 0 until 10) {
                val t0 = k * 0.014f
                val t1 = (k + 1) * 0.014f
                val a = ((1f - k / 10f) * 220f * fa).toInt()
                line.strokeWidth = dens * (2.2f - k * 0.18f)
                line.color = (a shl 24) or 0xFFFFFF
                c.drawLine(ssx - ssvx * t0, ssy - ssvy * t0, ssx - ssvx * t1, ssy - ssvy * t1, line)
            }
            dot.style = Paint.Style.FILL
            dot.color = ((fa * 90f).toInt() shl 24) or 0xE1D4FF
            c.drawCircle(ssx, ssy, dens * 4f, dot)
            dot.color = ((fa * 255f).toInt() shl 24) or 0xFFFFFF
            c.drawCircle(ssx, ssy, dens * 1.8f, dot)
        }
    }
}
