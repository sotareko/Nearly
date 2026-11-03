package com.melnikgames.rave
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.Drawable
import kotlin.math.max
class ChatBackdropDrawable : Drawable(), Drawable.Callback {
    private var base: Drawable? = null
    private var bmp: Bitmap? = null
    private var fade = 1f
    private var fadeAnim: ValueAnimator? = null
    private var refW = 0
    private var refH = 0
    private val m = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(0x59000000, PorterDuff.Mode.SRC_ATOP)
    }
    fun setBase(d: Drawable?) {
        base?.setCallback(null)
        base = d
        if (d != null) {
            d.setCallback(this)
            val r = bounds
            d.setBounds(r.left, r.top, r.right, r.bottom)
        }
        invalidateSelf()
    }
    fun setWallpaper(b: Bitmap?) {
        fadeAnim?.cancel()
        bmp = b
        if (b == null) {
            fade = 1f
            invalidateSelf()
            return
        }
        fade = 0f
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 350L
        a.addUpdateListener {
            fade = it.animatedValue as Float
            invalidateSelf()
        }
        fadeAnim = a
        a.start()
    }
    override fun onBoundsChange(r: Rect) {
        super.onBoundsChange(r)
        base?.setBounds(r.left, r.top, r.right, r.bottom)
        if (r.width() != refW) {
            refW = r.width()
            refH = 0
        }
        if (r.height() > refH) refH = r.height()
    }
    override fun draw(c: Canvas) {
        val r = bounds
        if (r.isEmpty) return
        base?.draw(c)
        val b = bmp ?: return
        val w = r.width().toFloat()
        val h = max(refH, r.height()).toFloat()
        val s = max(w / b.width, h / b.height)
        val dx = (w - b.width * s) / 2f
        val dy = (h - b.height * s) / 2f
        m.setScale(s, s)
        m.postTranslate(r.left + dx, r.top + dy)
        paint.alpha = (255f * fade).toInt()
        c.save()
        c.clipRect(r)
        c.drawBitmap(b, m, paint)
        c.restore()
    }
    override fun invalidateDrawable(who: Drawable) {
        invalidateSelf()
    }
    override fun scheduleDrawable(who: Drawable, what: Runnable, time: Long) {
        scheduleSelf(what, time)
    }
    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        unscheduleSelf(what)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
