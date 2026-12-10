package com.melnikgames.rave

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

/**
 * Статус как монета: фото с двух сторон, рифлёный гурт в цвет самого фото.
 * Крутится сама (задерживается лицом, быстро проскакивает ребро), по удержанию растёт,
 * крутится пальцем и после броска докручивается по инерции.
 * flat = плоский значок без вращения (смайлик в своём профиле), только вдавливается.
 */
class StatusDrawable(val bmp: Bitmap, val sizePx: Int, val flat: Boolean = false) : Drawable(), Runnable {
    private companion object {
        const val SPIN_MS = 4200f
        const val CAM = 9f
        const val SEG = 40
        const val GROW = 2.4f
        const val SINK = 0.8f
        const val FLICK = 5f
        const val VMAX = 22f
        const val PI_F = 3.1415927f
        const val TWO_PI = 6.2831855f
        const val IDLE = 0
        const val PRESSED = 1
        const val HELD = 2
        const val FREE = 3
    }

    var hidden = false
    var host: View? = null
    var onSettled: (() -> Unit)? = null

    private val half = if (flat) 0f else 0.15f
    private var mode = IDLE
    private var flicking = false
    private var phase = 0f
    private var yaw = 0f
    private var pitch = 0f
    private var vYaw = 0f
    private var vPitch = 0f
    private var tiltYaw = 0f
    private var tiltPitch = 0f
    private var scale = 1f
    private var vScale = 0f
    private var target = 1f
    private var lastFrame = SystemClock.uptimeMillis()
    private var lastDragT = 0L

    // проекция текущего кадра
    private var ct = 1f
    private var st = 0f
    private var cp = 1f
    private var sp = 0f
    private var rad = 1f
    private var cx = 0f
    private var cy = 0f
    private var ox = 0f
    private var oy = 0f

    private val rim = rimColor()
    private val path = Path()
    private val matrix = Matrix()
    private val glareMatrix = Matrix()
    private val src = floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f)
    private val dst = FloatArray(8)
    private val square = RectF(0f, 0f, 100f, 100f)
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = 0.8f
        strokeJoin = Paint.Join.ROUND
    }
    private val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glare = LinearGradient(
        20f, 20f, 80f, 80f,
        intArrayOf(0x00FFFFFF, 0x77FFFFFF, 0x00FFFFFF),
        floatArrayOf(0.3f, 0.5f, 0.7f),
        Shader.TileMode.CLAMP
    )
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = glare }

    init {
        if (!flat) {
            val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val k = 100f / min(bmp.width, bmp.height)
            val m = Matrix()
            m.setScale(k, k)
            m.postTranslate((100f - bmp.width * k) / 2f, (100f - bmp.height * k) / 2f)
            shader.setLocalMatrix(m)
            facePaint.shader = shader
        }
        setBounds(0, 0, sizePx, sizePx)
    }

    /** Средний цвет фото: из него сделан гурт, поэтому у каждой монеты он свой. */
    private fun rimColor(): Int {
        if (flat) return 0
        val s = Bitmap.createScaledBitmap(bmp, 8, 8, true)
        var r = 0
        var g = 0
        var b = 0
        for (x in 0 until 8) for (y in 0 until 8) {
            val c = s.getPixel(x, y)
            r += Color.red(c)
            g += Color.green(c)
            b += Color.blue(c)
        }
        val hsv = FloatArray(3)
        Color.RGBToHSV(r / 64, g / 64, b / 64, hsv)
        if (hsv[1] > 0.08f) hsv[1] = max(hsv[1], 0.35f)
        hsv[2] = hsv[2].coerceIn(0.6f, 0.9f)
        return Color.HSVToColor(hsv)
    }

    private fun angle(p: Float): Float = p - 0.35f * sin(2f * p)

    /** Стороны одинаковые, поэтому на пол-оборота можно сдвинуть незаметно. */
    private fun wrap() {
        yaw -= PI_F * round(yaw / PI_F)
    }

    private fun fold() {
        yaw += angle(phase)
        phase = 0f
        wrap()
    }

    fun pressIn(nx: Float, ny: Float) {
        if (mode != HELD) fold()
        mode = PRESSED
        flicking = false
        target = SINK
        tiltYaw = nx * 0.45f
        tiltPitch = ny * 0.45f
        vYaw = 0f
        vPitch = 0f
        lastFrame = SystemClock.uptimeMillis()
        invalidateSelf()
    }

    fun beginInteract() {
        if (flat) return
        if (mode == IDLE) fold()
        mode = HELD
        flicking = false
        target = GROW
        vYaw = 0f
        vPitch = 0f
        lastDragT = 0L
        lastFrame = SystemClock.uptimeMillis()
        invalidateSelf()
    }

    fun dragBy(dx: Float, dy: Float, dtMs: Long) {
        if (mode != HELD) return
        val k = 2.8f / (sizePx * GROW)
        yaw += dx * k
        pitch = (pitch + dy * k).coerceIn(-1.2f, 1.2f)
        if (dtMs > 0L) {
            val f = 1000f / dtMs
            vYaw = (vYaw * 0.4f + dx * k * f * 0.6f).coerceIn(-VMAX, VMAX)
            vPitch = (vPitch * 0.4f + dy * k * f * 0.6f).coerceIn(-12f, 12f)
        }
        lastDragT = SystemClock.uptimeMillis()
        invalidateSelf()
    }

    fun endInteract() {
        if (mode != HELD || SystemClock.uptimeMillis() - lastDragT > 80L) {
            vYaw = 0f
            vPitch = 0f
        }
        target = 1f
        mode = FREE
        flicking = abs(vYaw) > FLICK
        if (!flicking) wrap()
        lastFrame = SystemClock.uptimeMillis()
        invalidateSelf()
    }

    fun reset() {
        mode = IDLE
        flicking = false
        phase = 0f
        yaw = 0f
        pitch = 0f
        vYaw = 0f
        vPitch = 0f
        scale = 1f
        vScale = 0f
        target = 1f
        invalidateSelf()
    }

    private fun step(dt: Float) {
        if (dt <= 0f) return
        if (mode == IDLE) {
            if (!flat) phase = (phase + dt * TWO_PI * 1000f / SPIN_MS) % TWO_PI
            return
        }
        val n = ceil(dt / 0.004f).toInt().coerceAtLeast(1)
        val h = dt / n
        for (i in 0 until n) {
            if (mode == PRESSED) {
                vYaw += (-700f * (yaw - tiltYaw) - 34f * vYaw) * h
                yaw += vYaw * h
                vPitch += (-700f * (pitch - tiltPitch) - 34f * vPitch) * h
                pitch += vPitch * h
            } else if (mode == FREE) {
                vPitch += (-169f * pitch - 13f * vPitch) * h
                pitch += vPitch * h
                if (flicking) {
                    yaw += vYaw * h
                    vYaw -= vYaw * 1.7f * h
                    if (abs(vYaw) < FLICK) {
                        flicking = false
                        wrap()
                    }
                } else {
                    vYaw += (-169f * yaw - 13f * vYaw) * h
                    yaw += vYaw * h
                }
            }
            val k = if (target == 1f) 169f else 900f
            val c = if (target == 1f) 13f else 45f
            vScale += (-k * (scale - target) - c * vScale) * h
            scale += vScale * h
        }
        if (mode == FREE && !flicking &&
            abs(yaw) < 0.002f && abs(pitch) < 0.002f &&
            abs(vYaw) < 0.02f && abs(vPitch) < 0.02f &&
            abs(scale - 1f) < 0.003f && abs(vScale) < 0.02f
        ) {
            reset()
            val cb = onSettled
            if (cb != null) {
                val hv = host
                if (hv != null) hv.post(cb) else cb()
            }
        }
    }

    private fun project(x: Float, y: Float, z: Float) {
        val x1 = x * ct + z * st
        val z1 = -x * st + z * ct
        val y2 = y * cp - z1 * sp
        val z2 = y * sp + z1 * cp
        val f = CAM / (CAM - z2)
        ox = cx + x1 * f * rad
        oy = cy - y2 * f * rad
    }

    private fun corner(i: Int, x: Float, y: Float, z: Float) {
        project(x, y, z)
        dst[i * 2] = ox
        dst[i * 2 + 1] = oy
    }

    private fun tone(c: Int, k: Float): Int = Color.rgb(
        (Color.red(c) * k).toInt().coerceIn(0, 255),
        (Color.green(c) * k).toInt().coerceIn(0, 255),
        (Color.blue(c) * k).toInt().coerceIn(0, 255)
    )

    fun render(canvas: Canvas, left: Int, top: Int, size: Int) {
        if (size <= 0) return
        val th = angle(phase) + yaw
        ct = cos(th)
        st = sin(th)
        cp = cos(pitch)
        sp = sin(pitch)
        rad = size * 0.47f * scale
        cx = left + size / 2f
        cy = top + size / 2f

        if (!flat) {
            for (i in 0 until SEG) {
                val a0 = TWO_PI * i / SEG
                val a1 = TWO_PI * (i + 1) / SEG
                val am = (a0 + a1) / 2f
                val bx = cos(am)
                val by = sin(am)
                val nx = bx * ct
                val z1 = -bx * st
                val ny = by * cp - z1 * sp
                val nz = by * sp + z1 * cp
                if (nz <= 1f / CAM) continue
                val lit = max(0f, nx * -0.45f + ny * 0.55f + nz * 0.7f)
                rimPaint.color = tone(rim, 0.5f + 0.6f * lit + if (i % 2 == 0) 0.1f else -0.1f)
                path.reset()
                project(cos(a0), sin(a0), half)
                path.moveTo(ox, oy)
                project(cos(a1), sin(a1), half)
                path.lineTo(ox, oy)
                project(cos(a1), sin(a1), -half)
                path.lineTo(ox, oy)
                project(cos(a0), sin(a0), -half)
                path.lineTo(ox, oy)
                path.close()
                canvas.drawPath(path, rimPaint)
            }
        }

        val nz = ct * cp
        val front = nz > half / CAM
        if (!front && -nz <= half / CAM) return
        if (front) {
            corner(0, -1f, 1f, half)
            corner(1, 1f, 1f, half)
            corner(2, 1f, -1f, half)
            corner(3, -1f, -1f, half)
        } else {
            corner(0, 1f, 1f, -half)
            corner(1, -1f, 1f, -half)
            corner(2, -1f, -1f, -half)
            corner(3, 1f, -1f, -half)
        }
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
        canvas.save()
        canvas.concat(matrix)
        val sunk = max(0f, 1f - scale)
        if (flat) {
            val v = (255f * (1f - sunk * 1.8f)).toInt().coerceIn(0, 255)
            facePaint.colorFilter = if (v < 255) LightingColorFilter(Color.rgb(v, v, v), 0) else null
            canvas.drawBitmap(bmp, null, square, facePaint)
        } else {
            canvas.drawCircle(50f, 50f, 50f, facePaint)
            val dark = ((1f - abs(nz)) * 130f + sunk * 380f).toInt().coerceIn(0, 150)
            if (dark > 0) {
                darkPaint.color = dark shl 24
                canvas.drawCircle(50f, 50f, 50f, darkPaint)
            }
            bevelPaint.color = tone(rim, 1.05f)
            canvas.drawCircle(50f, 50f, 47.5f, bevelPaint)
            // блик появляется только когда монету повернули, анфас фото чистое
            val turn = abs(st) + abs(sp)
            if (turn > 0.03f) {
                val shift = (if (front) -st else st) * 55f + sp * 40f
                glareMatrix.setTranslate(shift, shift)
                glare.setLocalMatrix(glareMatrix)
                glarePaint.alpha = (min(1f, turn * 2.2f) * 255f).toInt()
                canvas.drawCircle(50f, 50f, 50f, glarePaint)
            }
        }
        canvas.restore()
    }

    override fun draw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrame) / 1000f).coerceIn(0f, 0.05f)
        lastFrame = now
        step(dt)
        if (!hidden) render(canvas, bounds.left, bounds.top, bounds.width())
        unscheduleSelf(this)
        if (!flat || mode != IDLE) scheduleSelf(this, now + 16L)
    }

    override fun run() {
        invalidateSelf()
        if (mode != IDLE) host?.invalidate()
    }

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

class StatusOverlay(private val coin: StatusDrawable) : Drawable() {
    override fun draw(canvas: Canvas) {
        val b = bounds
        coin.render(canvas, b.left, b.top, b.width())
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
