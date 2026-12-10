package com.melnikgames.rave
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
class HandcuffsDrawable(val sizePx: Int) : Drawable(), Runnable {
    companion object {
        private const val SPIN_MS = 4000L
        private const val PITCH = 0.33f
        private const val CAM = 70f
        private const val SC = 0.92f
        private const val LX = -0.45f
        private const val LY = 0.50f
        private const val LZ = 0.74f
        private const val HX = -0.241f
        private const val HY = 0.268f
        private const val HZ = 0.932f
        private const val TWO_PI = 6.2831855f
        private const val SCALE_UP = 2.4f
        private const val PITCH_LIM = 1.2217f
        private const val PITCH_HARD = 1.35f
        private const val SPRING_K = 169f
        private const val SPRING_C = 13f
        private const val GROW_K = 900f
        private const val GROW_C = 45f
        private const val VMAX = 12f
        private const val MAXF = 600
        private const val RX = 5.6f          // x центра каждого кольца
        private val C0 = 0xFF1B2128.toInt()
        private val C1 = 0xFF77828F.toInt()
        private val C2 = 0xFFCBD3DC.toInt()
        private val C3 = 0xFFFFFFFF.toInt()
        private val K0 = 0xFF07090C.toInt()
        private val K1 = 0xFF323C48.toInt()
    }
    private val t0 = SystemClock.uptimeMillis()
    private var spin = 0f
    private var autoSpin = true
    private var yaw = 0f
    private var pitch = 0f
    private var vYaw = 0f
    private var vPitch = 0f
    private var uScale = 1f
    private var vScale = 0f
    private var scaleTarget = 1f
    private var dragging = false
    private var settled = true
    private var lastFrame = SystemClock.uptimeMillis()
    private var lastDragT = 0L
    var hidden = false
    var host: View? = null
    var onSettled: (() -> Unit)? = null
    private var fc = 0
    private var vi = 0
    private var bias = 0f
    private val mx = FloatArray(MAXF * 4)
    private val my = FloatArray(MAXF * 4)
    private val mz = FloatArray(MAXF * 4)
    private val fnx = FloatArray(MAXF)
    private val fny = FloatArray(MAXF)
    private val fnz = FloatArray(MAXF)
    private val fmat = IntArray(MAXF)     // 0 — хром, 1 — пластина (с обводкой), 2 — тёмный металл
    private val fbias = FloatArray(MAXF)  // приоритет при сортировке (декор поверх пластины)
    private val sx = FloatArray(MAXF * 4)
    private val sy = FloatArray(MAXF * 4)
    private val bright = FloatArray(MAXF)
    private val depth = FloatArray(MAXF)
    private val order = IntArray(MAXF)
    private val path = Path()
    private val star = Path()
    private var alphaVal = 255
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = 0.3f
        strokeJoin = Paint.Join.ROUND
    }
    private val edgeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.22f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = 0xFF1B2128.toInt()
    }
    private val starP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    init {
        setBounds(0, 0, sizePx, sizePx)
        star.moveTo(0f, -3f)
        star.lineTo(0.7f, -0.7f)
        star.lineTo(3f, 0f)
        star.lineTo(0.7f, 0.7f)
        star.lineTo(0f, 3f)
        star.lineTo(-0.7f, 0.7f)
        star.lineTo(-3f, 0f)
        star.lineTo(-0.7f, -0.7f)
        star.close()
        buildModel()
    }
    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx
    private fun begin(nx: Float, ny: Float, nz: Float, mat: Int) {
        fnx[fc] = nx
        fny[fc] = ny
        fnz[fc] = nz
        fmat[fc] = mat
        fbias[fc] = bias
        vi = 0
    }
    private fun vtx(x: Float, y: Float, z: Float) {
        val i = fc * 4 + vi
        mx[i] = x
        my[i] = y
        mz[i] = z
        vi++
    }
    private fun endFace() {
        fc++
    }
    private fun quad(
        nx: Float, ny: Float, nz: Float, mat: Int,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float
    ) {
        if (fc >= MAXF) return
        begin(nx, ny, nz, mat)
        vtx(ax, ay, az)
        vtx(bx, by, bz)
        vtx(cx, cy, cz)
        vtx(dx, dy, dz)
        endFace()
    }
    private fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, mat: Int) {
        quad(0f, 0f, 1f, mat, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1)
        quad(0f, 0f, -1f, mat, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0)
        quad(1f, 0f, 0f, mat, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1)
        quad(-1f, 0f, 0f, mat, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0)
        quad(0f, 1f, 0f, mat, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0)
        quad(0f, -1f, 0f, mat, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1)
    }
    private fun cyl(cx: Float, cy: Float, z0: Float, h: Float, r: Float, n: Int, mat: Int) {
        val z1 = z0 + h
        val sg = if (h >= 0f) 1f else -1f
        for (i in 0 until n) {
            val a0 = TWO_PI * i / n
            val a1 = TWO_PI * (i + 1) / n
            val am = (a0 + a1) / 2f
            val c0 = cos(a0)
            val s0 = sin(a0)
            val c1 = cos(a1)
            val s1 = sin(a1)
            quad(
                cos(am), sin(am), 0f, mat,
                cx + r * c0, cy + r * s0, z0,
                cx + r * c1, cy + r * s1, z0,
                cx + r * c1, cy + r * s1, z1,
                cx + r * c0, cy + r * s0, z1
            )
        }
        var i = 0
        while (i < n) {
            val a0 = TWO_PI * i / n
            val a1 = TWO_PI * (i + 1) / n
            val a2 = TWO_PI * (i + 2) / n
            quad(
                0f, 0f, sg, mat,
                cx, cy, z1,
                cx + r * cos(a0), cy + r * sin(a0), z1,
                cx + r * cos(a1), cy + r * sin(a1), z1,
                cx + r * cos(a2), cy + r * sin(a2), z1
            )
            i += 2
        }
    }
    private fun band(cx: Float, cy: Float, ro: Float, ri: Float, hz: Float, n: Int, mat: Int) {
        for (i in 0 until n) {
            val a0 = TWO_PI * i / n
            val a1 = TWO_PI * (i + 1) / n
            val am = (a0 + a1) / 2f
            val c0 = cos(a0)
            val s0 = sin(a0)
            val c1 = cos(a1)
            val s1 = sin(a1)
            quad(
                0f, 0f, 1f, mat,
                cx + ri * c0, cy + ri * s0, hz,
                cx + ro * c0, cy + ro * s0, hz,
                cx + ro * c1, cy + ro * s1, hz,
                cx + ri * c1, cy + ri * s1, hz
            )
            quad(
                0f, 0f, -1f, mat,
                cx + ri * c0, cy + ri * s0, -hz,
                cx + ro * c0, cy + ro * s0, -hz,
                cx + ro * c1, cy + ro * s1, -hz,
                cx + ri * c1, cy + ri * s1, -hz
            )
            quad(
                cos(am), sin(am), 0f, mat,
                cx + ro * c0, cy + ro * s0, -hz,
                cx + ro * c0, cy + ro * s0, hz,
                cx + ro * c1, cy + ro * s1, hz,
                cx + ro * c1, cy + ro * s1, -hz
            )
            quad(
                -cos(am), -sin(am), 0f, mat,
                cx + ri * c0, cy + ri * s0, -hz,
                cx + ri * c0, cy + ri * s0, hz,
                cx + ri * c1, cy + ri * s1, hz,
                cx + ri * c1, cy + ri * s1, -hz
            )
        }
    }
    private fun torusPt(
        cx: Float, cy: Float, cz: Float, big: Float, small: Float,
        u: Float, v: Float, axisY: Boolean
    ) {
        val rr = big + small * cos(v)
        if (!axisY) vtx(cx + rr * cos(u), cy + rr * sin(u), cz + small * sin(v))
        else vtx(cx + rr * cos(u), cy + small * sin(v), cz + rr * sin(u))
    }
    private fun torus(
        cx: Float, cy: Float, cz: Float, big: Float, small: Float,
        nu: Int, nv: Int, axisY: Boolean, mat: Int
    ) {
        for (i in 0 until nu) {
            val u0 = TWO_PI * i / nu
            val u1 = TWO_PI * (i + 1) / nu
            val um = (u0 + u1) / 2f
            for (j in 0 until nv) {
                if (fc >= MAXF) return
                val v0 = TWO_PI * j / nv
                val v1 = TWO_PI * (j + 1) / nv
                val vm = (v0 + v1) / 2f
                if (!axisY) {
                    begin(cos(vm) * cos(um), cos(vm) * sin(um), sin(vm), mat)
                } else {
                    begin(cos(vm) * cos(um), sin(vm), cos(vm) * sin(um), mat)
                }
                torusPt(cx, cy, cz, big, small, u0, v0, axisY)
                torusPt(cx, cy, cz, big, small, u1, v0, axisY)
                torusPt(cx, cy, cz, big, small, u1, v1, axisY)
                torusPt(cx, cy, cz, big, small, u0, v1, axisY)
                endFace()
            }
        }
    }
    private fun buildModel() {
        val cy = -3.0f
        bias = 0f
        band(-RX, cy, 4.8f, 3.5f, 0.8f, 20, 0)
        band(RX, cy, 4.8f, 3.5f, 0.8f, 20, 0)
        for (i in 0 until 6) {
            val x = -3.75f + 1.5f * i
            val k = x / 3.75f
            val y = cy + 7.4f + 2.2f * (1f - k * k)
            torus(x, y, 0f, 0.8f, 0.28f, 8, 4, i % 2 == 1, 0)
        }
        for (side in 0 until 2) {
            val px = if (side == 0) -RX else RX
            bias = 0.6f
            box(px - 2.4f, px + 2.4f, 1.3f, 4.0f, -1.0f, 1.0f, 1)
            bias = 0.2f
            val swx = px * 0.7143f
            box(swx - 0.45f, swx + 0.45f, 3.9f, 4.7f, -0.45f, 0.45f, 0)
            bias = 1.6f
            cyl(px - 1.55f, 3.4f, 1.0f, 0.22f, 0.42f, 6, 0)
            cyl(px + 1.55f, 3.4f, 1.0f, 0.22f, 0.42f, 6, 0)
            cyl(px - 1.55f, 1.9f, 1.0f, 0.22f, 0.42f, 6, 0)
            cyl(px + 1.55f, 1.9f, 1.0f, 0.22f, 0.42f, 6, 0)
            box(px - 0.22f, px + 0.22f, 2.1f, 3.2f, 1.0f, 1.12f, 2)
            box(px - 0.22f, px + 0.22f, 2.1f, 3.2f, -1.12f, -1.0f, 2)
            bias = 1.0f
            val hx = px + 4.15f * cos(-2.2f)
            val hy = cy + 4.15f * sin(-2.2f)
            cyl(hx, hy, 0.8f, 0.4f, 0.85f, 8, 0)
            cyl(hx, hy, -0.8f, -0.4f, 0.85f, 8, 0)
        }
        bias = 0f
    }
    fun setAngles(yawRad: Float, pitchRad: Float) {
        yaw = yawRad
        pitch = pitchRad.coerceIn(-PITCH_LIM, PITCH_LIM)
        invalidateSelf()
    }
    fun setScale(s: Float) {
        uScale = s.coerceAtLeast(0.3f)
        invalidateSelf()
    }
    fun setAutoSpin(on: Boolean) {
        autoSpin = on
    }
    fun pressIn() {
        beginInteract()
        scaleTarget = 0.78f
    }
    fun beginInteract() {
        dragging = true
        settled = false
        scaleTarget = SCALE_UP
        vYaw = 0f
        vPitch = 0f
        lastFrame = SystemClock.uptimeMillis()
        invalidateSelf()
    }
    fun dragBy(dx: Float, dy: Float, dtMs: Long) {
        val k = 2.2f / (sizePx * SCALE_UP)
        val dYaw = -dx * k
        val dPitch = dy * k
        yaw += dYaw
        pitch = (pitch + dPitch).coerceIn(-PITCH_LIM, PITCH_LIM)
        if (dtMs > 0L) {
            val f = 1000f / dtMs
            vYaw = (vYaw * 0.4f + dYaw * f * 0.6f).coerceIn(-VMAX, VMAX)
            vPitch = (vPitch * 0.4f + dPitch * f * 0.6f).coerceIn(-VMAX, VMAX)
        }
        lastDragT = SystemClock.uptimeMillis()
        invalidateSelf()
    }
    fun endInteract() {
        dragging = false
        scaleTarget = 1f
        yaw -= TWO_PI * round(yaw / TWO_PI)
        if (SystemClock.uptimeMillis() - lastDragT > 80L) {
            vYaw = 0f
            vPitch = 0f
        }
        lastFrame = SystemClock.uptimeMillis()
        invalidateSelf()
    }
    fun reset() {
        dragging = false
        scaleTarget = 1f
        yaw = 0f; pitch = 0f; vYaw = 0f; vPitch = 0f
        uScale = 1f; vScale = 0f
        settled = true
        invalidateSelf()
    }
    private fun step(dt: Float) {
        if (dt <= 0f) return
        if (settled) {
            if (autoSpin) spin = (spin + dt * TWO_PI * 1000f / SPIN_MS) % TWO_PI
            return
        }
        val grow = scaleTarget != 1f
        val kS = if (grow) GROW_K else SPRING_K
        val cS = if (grow) GROW_C else SPRING_C
        val n = ceil(dt / 0.004f).toInt().coerceAtLeast(1)
        val h = dt / n
        for (i in 0 until n) {
            if (!dragging) {
                vYaw += (-SPRING_K * yaw - SPRING_C * vYaw) * h
                yaw += vYaw * h
                vPitch += (-SPRING_K * pitch - SPRING_C * vPitch) * h
                pitch += vPitch * h
                pitch = pitch.coerceIn(-PITCH_HARD, PITCH_HARD)
            }
            vScale += (-kS * (uScale - scaleTarget) - cS * vScale) * h
            uScale += vScale * h
        }
        if (uScale < 0.3f) uScale = 0.3f
        if (!dragging && scaleTarget == 1f &&
            abs(yaw) < 0.002f && abs(pitch) < 0.002f &&
            abs(vYaw) < 0.02f && abs(vPitch) < 0.02f &&
            abs(uScale - 1f) < 0.003f && abs(vScale) < 0.02f
        ) {
            yaw = 0f; pitch = 0f; vYaw = 0f; vPitch = 0f
            uScale = 1f; vScale = 0f
            settled = true
            val cb = onSettled
            if (cb != null) {
                val hv = host
                if (hv != null) hv.post(cb) else cb()
            }
        }
    }
    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = Color.red(a) + ((Color.red(b) - Color.red(a)) * t).toInt()
        val g = Color.green(a) + ((Color.green(b) - Color.green(a)) * t).toInt()
        val bl = Color.blue(a) + ((Color.blue(b) - Color.blue(a)) * t).toInt()
        return Color.rgb(r, g, bl)
    }
    private fun shade(b: Float, mat: Int): Int {
        val x = b.coerceIn(0f, 1f)
        if (mat == 2) return mix(K0, K1, x)
        return if (x < 0.35f) {
            mix(C0, C1, x / 0.35f)
        } else if (x < 0.70f) {
            mix(C1, C2, (x - 0.35f) / 0.35f)
        } else {
            mix(C2, C3, (x - 0.70f) / 0.30f)
        }
    }
    override fun draw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        var dt = (now - lastFrame) / 1000f
        lastFrame = now
        if (dt < 0f) dt = 0f
        if (dt > 0.05f) dt = 0.05f
        step(dt)
        if (!hidden) render(canvas, bounds.left, bounds.top, bounds.width())
        unscheduleSelf(this)
        scheduleSelf(this, SystemClock.uptimeMillis() + 16L)
    }
    fun render(canvas: Canvas, left: Int, top: Int, size: Int) {
        val s = size / 24f
        if (s <= 0f) return
        val t = SystemClock.uptimeMillis() - t0
        val camPitch = PITCH + pitch
        val cp = cos(camPitch)
        val sp = sin(camPitch)
        val rot = spin + yaw
        val cr = cos(rot)
        val sr = sin(rot)
        var n = 0
        for (f in 0 until fc) {
            val bx = fnx[f]
            val by = fny[f]
            val bz = fnz[f]
            val rnx = bx * cr - bz * sr
            val rnz = bx * sr + bz * cr
            val vny = by * cp - rnz * sp
            val vnz = rnz * cp + by * sp
            if (vnz <= 0f) continue
            val d = max(0f, rnx * LX + vny * LY + vnz * LZ)
            val hd = max(0f, rnx * HX + vny * HY + vnz * HZ)
            val spec = hd.pow(28f)
            val band = 0.5f + 0.5f * sin(vny * 4.6f + rnx * 2.3f + 0.6f)
            val env = band * band * (3f - 2f * band)
            val br = 0.10f + 0.38f * d + 0.30f * env + 0.60f * spec
            bright[f] = br.coerceIn(0f, 1f)
            val b4 = f * 4
            var dz = 0f
            for (k in 0 until 4) {
                val x = mx[b4 + k]
                val y = my[b4 + k]
                val z = mz[b4 + k]
                val rx = x * cr - z * sr
                val rz = x * sr + z * cr
                val ys = y * cp - rz * sp
                val zv = rz * cp + y * sp
                val fp = CAM / (CAM - zv)
                sx[b4 + k] = 12f + rx * fp * SC
                sy[b4 + k] = 12f - ys * fp * SC
                dz += zv
            }
            depth[f] = dz / 4f + fbias[f]
            order[n++] = f
        }
        for (i in 1 until n) {
            val v = order[i]
            val dv = depth[v]
            var j = i - 1
            while (j >= 0 && depth[order[j]] > dv) {
                order[j + 1] = order[j]
                j--
            }
            order[j + 1] = v
        }
        canvas.save()
        canvas.translate(left.toFloat(), top.toFloat())
        canvas.scale(s, s)
        canvas.translate(12f, 12f)
        canvas.scale(uScale, uScale)
        canvas.translate(-12f, -12f)
        for (q in 0 until n) {
            val idx = order[q]
            val b4 = idx * 4
            path.reset()
            path.moveTo(sx[b4], sy[b4])
            path.lineTo(sx[b4 + 1], sy[b4 + 1])
            path.lineTo(sx[b4 + 2], sy[b4 + 2])
            path.lineTo(sx[b4 + 3], sy[b4 + 3])
            path.close()
            val m = fmat[idx]
            fillP.color = shade(bright[idx], m)
            fillP.alpha = alphaVal
            canvas.drawPath(path, fillP)
            if (m != 0) {
                edgeP.alpha = alphaVal * 150 / 255
                canvas.drawPath(path, edgeP)
            }
        }
        val k = abs(sin(t / 650f))
        canvas.save()
        canvas.translate(21f, 3f)
        canvas.scale(k * 0.8f, k * 0.8f)
        canvas.drawPath(star, starP)
        canvas.restore()
        canvas.restore()
    }
    override fun run() {
        invalidateSelf()
        if (!settled) host?.invalidate()
    }
    override fun setAlpha(alpha: Int) {
        alphaVal = alpha
        starP.alpha = alpha
    }
    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillP.colorFilter = colorFilter
        edgeP.colorFilter = colorFilter
        starP.colorFilter = colorFilter
    }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
class HandcuffsOverlay(private val cuffs: HandcuffsDrawable) : Drawable() {
    override fun draw(canvas: Canvas) {
        val b = bounds
        cuffs.render(canvas, b.left, b.top, b.width())
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
