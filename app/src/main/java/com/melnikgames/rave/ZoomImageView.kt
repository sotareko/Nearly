package com.melnikgames.rave

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

/** Картинка с зумом двумя пальцами, перетаскиванием и двойным тапом. */
class ZoomImageView(context: Context) : AppCompatImageView(context) {

    var onSingleTap: (() -> Unit)? = null

    private val m = Matrix()
    private val rect = RectF()
    private val vals = FloatArray(9)
    private var minScale = 1f

    private val scaler = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoomBy(d.scaleFactor, d.focusX, d.focusY)
                return true
            }
        })

    private val gestures = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (!scaler.isInProgress && isZoomed()) {
                    m.postTranslate(-dx, -dy)
                    fix()
                    imageMatrix = m
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val cur = scale()
                val target = if (cur > minScale * 1.1f) minScale else minScale * 2.5f
                zoomBy(target / cur, e.x, e.y)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap?.invoke()
                return true
            }
        })

    init {
        scaleType = ScaleType.MATRIX
    }

    fun isZoomed(): Boolean = scale() > minScale * 1.05f

    private fun scale(): Float {
        m.getValues(vals)
        return vals[Matrix.MSCALE_X]
    }

    private fun zoomBy(f: Float, fx: Float, fy: Float) {
        val cur = scale()
        if (cur <= 0f) return
        val t = (cur * f).coerceIn(minScale, minScale * MAX_ZOOM)
        val k = t / cur
        m.postScale(k, k, fx, fy)
        fix()
        imageMatrix = m
    }

    // Не даём утащить картинку за края; если она меньше экрана — держим по центру
    private fun fix() {
        val d = drawable ?: return
        rect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        m.mapRect(rect)
        var dx = 0f
        var dy = 0f
        if (rect.width() <= width) dx = (width - rect.width()) / 2f - rect.left
        else if (rect.left > 0f) dx = -rect.left
        else if (rect.right < width) dx = width - rect.right
        if (rect.height() <= height) dy = (height - rect.height()) / 2f - rect.top
        else if (rect.top > 0f) dy = -rect.top
        else if (rect.bottom < height) dy = height - rect.bottom
        m.postTranslate(dx, dy)
    }

    private fun fit() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f || width == 0 || height == 0) return
        minScale = minOf(width / dw, height / dh)
        m.reset()
        m.postScale(minScale, minScale)
        m.postTranslate((width - dw * minScale) / 2f, (height - dh * minScale) / 2f)
        imageMatrix = m
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        fit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    private companion object {
        const val MAX_ZOOM = 5f
    }
}
