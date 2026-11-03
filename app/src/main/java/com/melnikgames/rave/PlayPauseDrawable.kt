package com.melnikgames.rave
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.PathInterpolator
import kotlin.math.min
class PlayPauseDrawable(color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        this.color = color
    }
    private val path = Path()
    private var progress = 0f   // 0 = play, 1 = pause
    private var anim: ValueAnimator? = null
    fun setPlaying(pause: Boolean, animate: Boolean) {
        anim?.cancel()
        val target = if (pause) 1f else 0f
        if (!animate) {
            progress = target
            invalidateSelf()
            return
        }
        val a = ValueAnimator.ofFloat(progress, target)
        a.duration = 260L
        a.interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
        a.addUpdateListener {
            progress = it.animatedValue as Float
            invalidateSelf()
        }
        anim = a
        a.start()
    }
    private fun lerp(a: Float, b: Float): Float = a + (b - a) * progress
    override fun draw(c: Canvas) {
        val r = bounds
        if (r.isEmpty) return
        val full = min(r.width(), r.height()) * 0.40f   // видимый размер значка
        val sw = full * 0.16f                           // радиус скругления = sw / 2
        paint.strokeWidth = sw
        val w = full - sw
        val h = full * 1.06f - sw
        val cx = r.exactCenterX() + (1f - progress) * full * 0.05f   // оптический центр треугольника
        val cy = r.exactCenterY()
        val l = cx - w / 2f
        val t = cy - h / 2f
        val bw = w * 0.22f   // ширина полоски (без обводки)
        path.reset()
        path.moveTo(l, t)
        path.lineTo(l + lerp(w / 2f, bw), t + lerp(h / 4f, 0f))
        path.lineTo(l + lerp(w / 2f, bw), t + lerp(3f * h / 4f, h))
        path.lineTo(l, t + h)
        path.close()
        path.moveTo(l + lerp(w / 2f, w - bw), t + lerp(h / 4f, 0f))
        path.lineTo(l + w, t + lerp(h / 2f, 0f))
        path.lineTo(l + w, t + lerp(h / 2f, h))
        path.lineTo(l + lerp(w / 2f, w - bw), t + lerp(3f * h / 4f, h))
        path.close()
        c.drawPath(path, paint)
    }
    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }
    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
