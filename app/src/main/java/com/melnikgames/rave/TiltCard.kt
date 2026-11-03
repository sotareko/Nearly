package com.melnikgames.rave
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.content.Context
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
class TiltCard(context: Context, private val card: View) {
    companion object {
        private const val MAX_TOUCH_DEG = 16f     // макс. угол от пальца
        private const val OMEGA = 15f             // жёсткость пружины
        private const val ZETA_TOUCH = 0.8f       // затухание, пока палец на карточке
        private const val ZETA_RELEASE = 0.5f     // затухание при возврате (даёт лёгкий отскок)
        private const val PRESS_SCALE = 0.02f     // насколько карточка «вжимается» при касании
        private const val AUTO_SPIN_DEG_PER_SEC = 360f
        private const val AUTO_SPIN_MS = 2600f
        private const val AUTO_SPIN_FADE_IN_MS = 120f
        private const val AUTO_SPIN_FADE_OUT_MS = 1200f
        private const val AUTO_SPIN_POP = 0f
        private const val AUTO_SPIN_POP_MS = 360f
        private const val AUTO_SPIN_TILT_Y = 12f
        private const val AUTO_SPIN_TILT_X = 2f
    }
    private val density = context.resources.displayMetrics.density
    private val inner: FrameLayout? = (card as? ViewGroup)?.getChildAt(0) as? FrameLayout
    private val deco: View? = inner?.getChildAt(0)
    private val sheen = Sheen()
    private var rotX = 0f
    private var rotY = 0f
    private var velX = 0f
    private var velY = 0f
    private var press = 0f
    private var autoSpin = false
    private var spinAngle = 0f
    private var spinElapsed = 0f
    private var spinPop = 1f
    private var touching = false
    private var touchNx = 0f
    private var touchNy = 0f
    private var running = false
    private var lastFrame = 0L
    private val frameCb = Choreographer.FrameCallback { now -> step(now) }
    init {
        var p = card.parent
        while (p is ViewGroup) {
            p.clipChildren = false
            p.clipToPadding = false
            p = p.parent
        }
        inner?.foreground = sheen
        updateCamera()
        card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateCamera() }
        installTouch()
    }
    private fun updateCamera() {
        val w = card.width
        if (w > 0) card.cameraDistance = w * 7f
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun installTouch() {
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (autoSpin) {
                        autoSpin = false
                        spinAngle = 0f
                    }
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    val hw = max(1f, v.width / 2f)
                    val hh = max(1f, v.height / 2f)
                    touchNx = ((e.x - hw) / hw).coerceIn(-1f, 1f)
                    touchNy = ((e.y - hh) / hh).coerceIn(-1f, 1f)
                    touching = true
                    schedule()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touching = false
                    schedule()
                    true
                }
                else -> false
            }
        }
    }
    fun start() {}
    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCb)
        spinPop = 1f
        autoSpin = false
        spinAngle = 0f
        touching = false
        rotX = 0f
        rotY = 0f
        velX = 0f
        velY = 0f
        press = 0f
        apply()
    }
    fun startAutoSpin() {
        if (autoSpin) return
        spinElapsed = 0f
        autoSpin = true
        spinAngle = 0f
        schedule()
    }
    fun stopAutoSpin() {
        if (!autoSpin) return
        autoSpin = false
        schedule()
    }
    private fun schedule() {
        if (running) return
        running = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(frameCb)
    }
    private fun step(now: Long) {
        if (!running) return
        val dt = if (lastFrame == 0L) 0.016f
        else ((now - lastFrame) / 1_000_000_000f).coerceAtMost(0.034f)
        lastFrame = now
        if (autoSpin && !touching) {
            spinAngle = (spinAngle + dt * AUTO_SPIN_DEG_PER_SEC) % 360f
            spinElapsed += dt * 1000f
            val spinIn = min(1f, spinElapsed / AUTO_SPIN_FADE_IN_MS)
            val spinOut = ((AUTO_SPIN_MS - spinElapsed) / AUTO_SPIN_FADE_OUT_MS).coerceIn(0f, 1f)
            val spinEnv = spinIn * spinIn * (3f - 2f * spinIn) * (spinOut * spinOut * (3f - 2f * spinOut))
            val popT = min(1f, spinElapsed / AUTO_SPIN_POP_MS)
            spinPop = 1f + AUTO_SPIN_POP * kotlin.math.sin(Math.PI * popT).toFloat()
            if (spinElapsed >= AUTO_SPIN_MS) autoSpin = false
            val rad = Math.toRadians(spinAngle.toDouble())
            rotY = AUTO_SPIN_TILT_Y * spinEnv * kotlin.math.sin(rad).toFloat()
            rotX = AUTO_SPIN_TILT_X * spinEnv * kotlin.math.cos(rad * 0.7).toFloat()
            velX = 0f
            velY = 0f
            press = 0f
            apply()
            Choreographer.getInstance().postFrameCallback(frameCb)
            return
        }
        spinPop = 1f
        val targetY = if (touching) touchNx * MAX_TOUCH_DEG else 0f   // нажали справа — правая сторона уходит вглубь
        val targetX = if (touching) -touchNy * MAX_TOUCH_DEG else 0f  // нажали снизу — нижняя сторона уходит вглубь
        val zeta = if (touching) ZETA_TOUCH else ZETA_RELEASE
        val k = OMEGA * OMEGA
        val c = 2f * zeta * OMEGA
        var t = dt
        while (t > 0f) {
            val h = min(0.004f, t)
            velX += (-k * (rotX - targetX) - c * velX) * h
            rotX += velX * h
            velY += (-k * (rotY - targetY) - c * velY) * h
            rotY += velY * h
            t -= h
        }
        press += ((if (touching) 1f else 0f) - press) * min(1f, dt * 14f)
        apply()
        val settled = !touching &&
            abs(rotX) < 0.04f && abs(rotY) < 0.04f &&
            abs(velX) < 0.4f && abs(velY) < 0.4f &&
            press < 0.01f
        if (settled) {
            rotX = 0f
            rotY = 0f
            velX = 0f
            velY = 0f
            press = 0f
            apply()
            running = false
        } else {
            Choreographer.getInstance().postFrameCallback(frameCb)
        }
    }
    private fun apply() {
        card.rotationX = rotX
        card.rotationY = rotY
        val s = (1f - PRESS_SCALE * press) * spinPop * (1f - 0.04f * hypot(rotX, rotY) / MAX_TOUCH_DEG)
        card.scaleX = s
        card.scaleY = s
        sheen.setTilt(
            (-rotY / MAX_TOUCH_DEG).coerceIn(-1f, 1f),
            (rotX / MAX_TOUCH_DEG).coerceIn(-1f, 1f)
        )
        deco?.let {
            it.translationX = -rotY * 0.6f * density
            it.translationY = rotX * 0.6f * density
        }
    }
}
private class Sheen : Drawable() {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private var radial: RadialGradient? = null
    private var bandW = 1f
    private var sx = 0f
    private var sy = 0f
    fun setTilt(x: Float, y: Float) {
        if (x == sx && y == sy) return
        sx = x
        sy = y
        invalidateSelf()
    }
    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val r = max(1f, max(bounds.width(), bounds.height()) * 0.7f)
        radial = RadialGradient(
            0f, 0f, r,
            intArrayOf(0x44FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        bandW = max(1f, bounds.width() * 0.32f)
        glint.shader = LinearGradient(
            -bandW / 2f, 0f, bandW / 2f, 0f,
            intArrayOf(0x00FFFFFF, 0x2EFFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val rg = radial
        if (rg != null) {
            m.setTranslate(b.exactCenterX() + sx * w * 0.45f, b.exactCenterY() + sy * h * 0.45f)
            rg.setLocalMatrix(m)
            glow.shader = rg
            canvas.drawRect(b, glow)
        }
        glint.alpha = (255 * min(1f, 0.25f + hypot(sx, sy))).toInt()
        val save = canvas.save()
        canvas.clipRect(b)
        canvas.translate(b.exactCenterX() + sx * w * 0.6f, b.exactCenterY())
        canvas.rotate(20f)
        canvas.drawRect(-bandW / 2f, -h * 1.5f, bandW / 2f, h * 1.5f, glint)
        canvas.restoreToCount(save)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
