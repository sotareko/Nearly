package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
class Emoji3DView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val layers = 14
    private var emoji = "🎬"
    private var bmp: Bitmap? = null
    var spinY = 100f
    var spinX = 0f
    var tiltX = 14f
    var wobbleZ = 0f
    var bob = 3f
    var phase = 0f
    private val density = resources.displayMetrics.density
    private val bright = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dark = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.5f, 0.5f, 0.5f, 1f) })
    }
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val m = Matrix()
    private var running = false
    private var t0 = 0L
    fun setup(
        emoji: String,
        spinY: Float,
        spinX: Float,
        tiltX: Float,
        wobbleZ: Float,
        phase: Float
    ) {
        this.emoji = emoji
        this.spinY = spinY
        this.spinX = spinX
        this.tiltX = tiltX
        this.wobbleZ = wobbleZ
        this.phase = phase
        buildBitmap()
        invalidate()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildBitmap()
    }
    private fun buildBitmap() {
        val s = (min(width, height) * 0.56f).toInt()
        if (s <= 0) return
        val old = bmp
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = s * 0.82f
        val tw = p.measureText(emoji)
        val fm = p.fontMetrics
        c.drawText(emoji, (s - tw) / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p)
        bmp = b
        old?.recycle()
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        t0 = SystemClock.uptimeMillis()
        invalidate()
    }
    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }
    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        val k = 0.017453292f
        val t = (SystemClock.uptimeMillis() - t0) / 1000f + phase
        val ay = t * spinY * k
        val ax = (tiltX + t * spinX) * k
        val az = sin(t * 1.3f) * wobbleZ * k
        val cax = cos(ax); val sax = sin(ax)
        val cay = cos(ay); val say = sin(ay)
        val caz = cos(az); val saz = sin(az)
        val size = b.width.toFloat()
        val half = size / 2f
        val depth = size * 0.22f
        val dCam = size * 4f
        val cx = width / 2f
        val cy = height / 2f + sin(t * 2f) * bob * density
        src[0] = 0f; src[1] = 0f
        src[2] = size; src[3] = 0f
        src[4] = size; src[5] = size
        src[6] = 0f; src[7] = size
        val forward = cax * cay >= 0f
        for (n in 0 until layers) {
            val i = if (forward) n else layers - 1 - n
            val z = (i / (layers - 1f) - 0.5f) * depth
            for (j in 0 until 4) {
                val px = if (j == 0 || j == 3) -half else half
                val py = if (j < 2) -half else half
                val y1 = py * cax - z * sax
                val z1 = py * sax + z * cax
                val x2 = px * cay + z1 * say
                val z2 = -px * say + z1 * cay
                val x3 = x2 * caz - y1 * saz
                val y3 = x2 * saz + y1 * caz
                val s = dCam / (dCam - z2)
                dst[j * 2] = cx + x3 * s
                dst[j * 2 + 1] = cy + y3 * s
            }
            m.setPolyToPoly(src, 0, dst, 0, 4)
            canvas.drawBitmap(b, m, if (i == 0 || i == layers - 1) bright else dark)
        }
        if (running) postInvalidateOnAnimation()
    }
}
