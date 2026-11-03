package com.melnikgames.rave
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
private fun drawGlass(c: Canvas, w: Int, h: Int, p: Paint) {
    val r = min(w, h) / 2f - 2f
    p.style = Paint.Style.FILL
    p.color = 0x1AFFFFFF
    c.drawCircle(w / 2f, h / 2f, r, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = 2f
    p.color = 0x33FFFFFF
    c.drawCircle(w / 2f, h / 2f, r, p)
}
class BroomIcon(ctx: Context) : View(ctx) {
    private var t = 0f
    private var burst = 0f
    private var idle: ValueAnimator? = null
    private var hit: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handle = Path().apply {
        moveTo(892f, 126f)
        cubicTo(905f, 105f, 935f, 100f, 955f, 115f)
        cubicTo(975f, 128f, 975f, 150f, 968f, 170f)
        lineTo(860f, 391f)
        lineTo(892f, 408f)
        cubicTo(925f, 427f, 940f, 465f, 928f, 525f)
        lineTo(908f, 587f)
        lineTo(554f, 387f)
        lineTo(596f, 339f)
        cubicTo(625f, 310f, 665f, 305f, 700f, 325f)
        lineTo(734f, 349f)
        close()
    }
    private val bristles = Path().apply {
        moveTo(504f, 451f)
        lineTo(886f, 665f)
        cubicTo(820f, 860f, 740f, 940f, 697f, 972f)
        lineTo(560f, 909f)
        cubicTo(610f, 857f, 660f, 795f, 673f, 763f)
        cubicTo(610f, 800f, 520f, 835f, 442f, 844f)
        lineTo(346f, 785f)
        cubicTo(370f, 772f, 395f, 757f, 408f, 747f)
        cubicTo(370f, 757f, 320f, 755f, 284f, 746f)
        lineTo(107f, 640f)
        cubicTo(250f, 632f, 400f, 555f, 504f, 451f)
        close()
    }
    private fun startIdle() {
        if (idle != null) return
        idle = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }
    fun sweep() {
        hit?.cancel()
        hit = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            addUpdateListener { burst = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { burst = 0f; invalidate() }
            })
            start()
        }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); startIdle() }
    override fun onDetachedFromWindow() {
        idle?.cancel(); idle = null; hit?.cancel(); hit = null
        super.onDetachedFromWindow()
    }
    override fun onDraw(c: Canvas) {
        drawGlass(c, width, height, p)
        val s = min(width, height) * 0.54f
        c.save()
        c.translate((width - s) / 2f, (height - s) / 2f)
        c.scale(s / 1092f, s / 1092f)
        p.style = Paint.Style.FILL
        p.color = 0xFFFFFFFF.toInt()
        val bo = sin(PI * burst).toFloat()
        val pulse = 1f + 0.10f * sin(2.0 * PI * t).toFloat()
        c.drawCircle(143f - 60f * bo, 288f - 50f * bo, 36f * pulse, p)
        c.drawCircle(216f - 50f * bo, 432f - 40f * bo, 73f * pulse, p)
        val ang = (3f + 14f * bo) * sin(2.0 * PI * (t + burst * 3f)).toFloat()
        c.rotate(ang, 930f, 130f)
        c.drawPath(handle, p)
        c.drawPath(bristles, p)
        c.restore()
    }
}
class RefreshIcon(ctx: Context) : View(ctx) {
    private val glass = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 125f
        color = 0xFFFFFFFF.toInt()
    }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 44f
        color = 0xFFFFFFFF.toInt()
    }
    private val rect = RectF()
    private val path = Path()
    private var spinner: ValueAnimator? = null
    private var spinning = false
    fun setSpinning(on: Boolean) {
        if (on == spinning) return
        spinning = on
        spinner?.cancel()
        if (on) {
            spinner = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 900
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { rotation = it.animatedValue as Float }
                start()
            }
        } else {
            val from = rotation % 360f
            spinner = ValueAnimator.ofFloat(from, 360f).apply {
                duration = (500f * (360f - from) / 360f + 200f).toLong()
                interpolator = DecelerateInterpolator()
                addUpdateListener { rotation = it.animatedValue as Float }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) { if (!spinning) rotation = 0f }
                })
                start()
            }
        }
    }
    override fun onDetachedFromWindow() {
        spinner?.cancel(); spinner = null
        super.onDetachedFromWindow()
    }
    override fun onDraw(c: Canvas) {
        drawGlass(c, width, height, glass)
        val r = 400f
        c.save()
        c.translate(width / 2f, height / 2f)
        val k = min(width, height) * 0.60f / 1300f
        c.scale(k, k)
        rect.set(-r, -r, r, r)
        for (i in 0..1) {
            c.save()
            c.rotate(180f * i)
            c.drawArc(rect, -164f, 148f, false, arc)
            val a = Math.toRadians(-164.0)
            val nx = cos(a).toFloat()
            val ny = sin(a).toFloat()
            val tx = ny
            val ty = -nx
            val ex = r * nx
            val ey = r * ny
            val hw = r * 0.50f
            val hl = r * 0.55f
            path.reset()
            path.moveTo(ex + nx * hw, ey + ny * hw)
            path.lineTo(ex - nx * hw, ey - ny * hw)
            path.lineTo(ex + tx * hl, ey + ty * hl)
            path.close()
            c.drawPath(path, head)
            c.restore()
        }
        c.restore()
    }
}
