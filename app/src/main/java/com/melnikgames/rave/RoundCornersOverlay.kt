package com.melnikgames.rave
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
class RoundCornersOverlay @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {
    private val strokeW = Math.max(1f, Math.round(ctx.resources.getDimension(R.dimen.video_outline_w)).toFloat())
    private val strokePaint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.STROKE
        strokeWidth = strokeW
        color = ContextCompat.getColor(ctx, R.color.video_outline)
    }
    private val rect = RectF()
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val half = strokeW / 2f
        rect.set(half, half, w - half, h - half)
    }
    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(rect, strokePaint)
    }
}
