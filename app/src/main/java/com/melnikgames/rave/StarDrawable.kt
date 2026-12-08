package com.melnikgames.rave

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.cos
import kotlin.math.sin

/** Контурная звезда под стать плюсу в реакциях. crossed = перечёркнутая (стикер уже у меня). */
class StarDrawable(
    color: Int,
    strokePx: Float,
    private val radiusPx: Float,
    private val crossed: Boolean
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun draw(c: Canvas) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY() + radiusPx * 0.07f
        val rIn = radiusPx * 0.42f
        path.reset()
        for (i in 0 until 10) {
            val ang = -Math.PI / 2 + i * Math.PI / 5
            val r = if (i % 2 == 0) radiusPx else rIn
            val x = cx + (r * cos(ang)).toFloat()
            val y = cy + (r * sin(ang)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        c.drawPath(path, paint)
        if (crossed) {
            val k = radiusPx * 0.95f
            c.drawLine(cx - k, cy - k, cx + k, cy + k, paint)
        }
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
