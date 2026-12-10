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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin
class CrownDrawable(val sizePx: Int) : Drawable(), Runnable {
    companion object {
        private const val K = 30            // сегментов по окружности
        private const val PEAKS = 5         // зубцов
        private const val SEG = K / PEAKS   // сегментов на зубец
        private const val SPIN_MS = 4000L   // полный оборот
        private const val R = 9.5f          // внешний радиус
        private const val RI = 8.4f         // внутренний радиус
        private const val Y0 = -5f          // низ обруча
        private const val YLOW = -1.5f      // впадины между зубцами
        private const val YHIGH = 5.5f      // кончики зубцов
        private const val PITCH = 0.33f     // наклон камеры сверху, рад
        private const val CAM = 70f         // дистанция камеры (перспектива)
        private const val SC = 0.92f
        private const val LX = -0.45f
        private const val LZ = 0.70f
        private const val TWO_PI = 6.2831855f
        private const val SCALE_UP = 2.4f       // во сколько раз растёт при удержании
        private const val PITCH_LIM = 1.2217f   // ±70° при перетаскивании
        private const val PITCH_HARD = 1.35f    // жёсткий предел для перелёта пружины
        private const val SPRING_K = 169f       // жёсткость пружины (ω = 13 рад/с)
        private const val SPRING_C = 13f        // затухание (ζ ≈ 0.5 — даёт перелёт)
        private const val GROW_K = 900f         // быстрая пружина для мгновенного роста
        private const val GROW_C = 45f
        private const val VMAX = 12f            // предел скорости инерции, рад/с
        private val DARK = 0xFF7A3E00.toInt()
        private val MID = 0xFFFFB300.toInt()
        private val LIGHT = 0xFFFFF2A8.toInt()
    }
    private val t0 = SystemClock.uptimeMillis()
    private var cp = cos(PITCH)
    private var sp = sin(PITCH)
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
    private val baseAng = FloatArray(K) { it * 2f * PI.toFloat() / K }
    private val hTop = FloatArray(K) { k ->
        val u = (k % SEG) / SEG.toFloat()
        val tri = 1f - abs(2f * u - 1f)
        YLOW + (YHIGH - YLOW) * tri
    }
    private val vx = FloatArray(K * 4)
    private val vy = FloatArray(K * 4)
    private val vz = FloatArray(K * 4)
    private val itemCount = 3 * K + PEAKS
    private val depth = FloatArray(itemCount)
    private val bright = FloatArray(itemCount)
    private val order = IntArray(itemCount) { it }
    private val gx = FloatArray(PEAKS)
    private val gy = FloatArray(PEAKS)
    private val gr = FloatArray(PEAKS)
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
        strokeWidth = 0.45f
        strokeCap = Paint.Cap.ROUND
        color = 0xFF8A4B00.toInt()
    }
    private val gemP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFE11D48.toInt()
    }
    private val gemRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.35f
        color = 0xFF7F1D1D.toInt()
    }
    private val hiP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xCCFFFFFF.toInt()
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
    }
    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx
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
        yaw -= TWO_PI * round(yaw / TWO_PI)   // возвращаемся кратчайшим путём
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
    private fun proj(i: Int, x: Float, y: Float, z: Float) {
        val ys = y * cp - z * sp
        val zv = z * cp + y * sp
        val f = CAM / (CAM - zv)
        vx[i] = 12f + x * f * SC
        vy[i] = 12f - ys * f * SC
        vz[i] = zv
    }
    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = Color.red(a) + ((Color.red(b) - Color.red(a)) * t).toInt()
        val g = Color.green(a) + ((Color.green(b) - Color.green(a)) * t).toInt()
        val bl = Color.blue(a) + ((Color.blue(b) - Color.blue(a)) * t).toInt()
        return Color.rgb(r, g, bl)
    }
    private fun gold(b: Float): Int {
        val x = b.coerceIn(0f, 1f)
        return if (x < 0.5f) mix(DARK, MID, x * 2f) else mix(MID, LIGHT, (x - 0.5f) * 2f)
    }
    private fun quad(a: Int, b: Int, c: Int, d: Int, color: Int) {
        path.reset()
        path.moveTo(vx[a], vy[a])
        path.lineTo(vx[b], vy[b])
        path.lineTo(vx[c], vy[c])
        path.lineTo(vx[d], vy[d])
        path.close()
        fillP.color = color
        fillP.alpha = alphaVal
        canvasRef?.drawPath(path, fillP)
    }
    private fun edge(a: Int, b: Int, c: Canvas) {
        c.drawLine(vx[a], vy[a], vx[b], vy[b], edgeP)
    }
    private var canvasRef: Canvas? = null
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
        canvasRef = canvas
        val camPitch = PITCH + pitch
        cp = cos(camPitch)
        sp = sin(camPitch)
        val rot = spin + yaw
        for (k in 0 until K) {
            val th = baseAng[k] + rot
            val c = cos(th)
            val sn = sin(th)
            val i = k * 4
            proj(i, R * c, Y0, R * sn)
            proj(i + 1, R * c, hTop[k], R * sn)
            proj(i + 2, RI * c, hTop[k], RI * sn)
            proj(i + 3, RI * c, Y0, RI * sn)
        }
        val half = PI.toFloat() / K
        for (k in 0 until K) {
            val k2 = (k + 1) % K
            val a = k * 4
            val b = k2 * 4
            val thm = baseAng[k] + rot + half
            val d = (cos(thm) * LX + sin(thm) * LZ) / 0.83f
            depth[k] = (vz[a] + vz[a + 1] + vz[b + 1] + vz[b]) / 4f
            bright[k] = 0.2f + 0.8f * max(0f, d)
            depth[K + k] = (vz[a + 3] + vz[a + 2] + vz[b + 2] + vz[b + 3]) / 4f
            bright[K + k] = (0.2f + 0.8f * max(0f, -d)) * 0.8f
            depth[2 * K + k] = (vz[a + 1] + vz[b + 1] + vz[a + 2] + vz[b + 2]) / 4f
            bright[2 * K + k] = 0.85f
        }
        val rm = (R + RI) / 2f
        for (p in 0 until PEAKS) {
            val k = p * SEG + SEG / 2
            val th = baseAng[k] + rot
            val x = rm * cos(th)
            val z = rm * sin(th)
            val y = hTop[k] + 0.5f
            val ys = y * cp - z * sp
            val zv = z * cp + y * sp
            val f = CAM / (CAM - zv)
            gx[p] = 12f + x * f * SC
            gy[p] = 12f - ys * f * SC
            gr[p] = 1.3f * f * SC
            depth[3 * K + p] = zv + 0.6f
        }
        for (i in 1 until itemCount) {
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
        for (n in 0 until itemCount) {
            val idx = order[n]
            when {
                idx < K -> {
                    val k = idx
                    val k2 = (k + 1) % K
                    quad(k * 4, k2 * 4, k2 * 4 + 1, k * 4 + 1, gold(bright[idx]))
                    edge(k * 4 + 1, k2 * 4 + 1, canvas)
                }
                idx < 2 * K -> {
                    val k = idx - K
                    val k2 = (k + 1) % K
                    quad(k * 4 + 3, k2 * 4 + 3, k2 * 4 + 2, k * 4 + 2, gold(bright[idx]))
                    edge(k * 4 + 2, k2 * 4 + 2, canvas)
                }
                idx < 3 * K -> {
                    val k = idx - 2 * K
                    val k2 = (k + 1) % K
                    quad(k * 4 + 1, k2 * 4 + 1, k2 * 4 + 2, k * 4 + 2, gold(bright[idx]))
                }
                else -> {
                    val p = idx - 3 * K
                    canvas.drawCircle(gx[p], gy[p], gr[p], gemP)
                    canvas.drawCircle(gx[p], gy[p], gr[p], gemRing)
                    canvas.drawCircle(gx[p] - gr[p] * 0.35f, gy[p] - gr[p] * 0.4f, gr[p] * 0.3f, hiP)
                }
            }
        }
        val k = abs(sin(t / 650f))
        canvas.save()
        canvas.translate(21f, 3f)
        canvas.scale(k * 0.8f, k * 0.8f)
        canvas.drawPath(star, starP)
        canvas.restore()
        canvas.restore()
        canvasRef = null
    }
    override fun run() {
        invalidateSelf()
        if (!settled) host?.invalidate()
    }
    override fun setAlpha(alpha: Int) {
        alphaVal = alpha
        edgeP.alpha = alpha
        gemP.alpha = alpha
        gemRing.alpha = alpha
        hiP.alpha = alpha
        starP.alpha = alpha
    }
    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillP.colorFilter = colorFilter
        edgeP.colorFilter = colorFilter
        gemP.colorFilter = colorFilter
        gemRing.colorFilter = colorFilter
        hiP.colorFilter = colorFilter
        starP.colorFilter = colorFilter
    }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
class CrownOverlay(private val crown: CrownDrawable) : Drawable() {
    override fun draw(canvas: Canvas) {
        val b = bounds
        crown.render(canvas, b.left, b.top, b.width())
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
