package com.melnikgames.rave
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.Property
class MorphDeco(color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    var progress: Float = 0f
        set(value) {
            field = value
            invalidateSelf()
        }
    override fun draw(canvas: Canvas) {
        val b = bounds
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val r = minOf(b.width(), b.height()) / 2f
        val p = progress
        val half = r * (1f - 0.32f * p)       // 1.0r -> 0.68r
        val radius = half * (1f - 0.7f * p)   // круг -> мягкие углы ромба
        canvas.save()
        canvas.rotate(45f * p, cx, cy)
        rect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawRoundRect(rect, radius, radius, paint)
        canvas.restore()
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
    companion object {
        val PROGRESS: Property<MorphDeco, Float> =
            object : Property<MorphDeco, Float>(Float::class.java, "progress") {
                override fun get(d: MorphDeco): Float = d.progress
                override fun set(d: MorphDeco, value: Float) {
                    d.progress = value
                }
            }
    }
}
