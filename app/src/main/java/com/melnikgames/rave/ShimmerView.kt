package com.melnikgames.rave
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
class ShimmerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val density = resources.displayMetrics.density
    private val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val loc = IntArray(2)
    private val shaderMatrix = Matrix()
    private val screenW = resources.displayMetrics.widthPixels.toFloat()
    private val bandW = screenW * 0.5f
    private val shader = LinearGradient(
        0f, 0f, bandW, 0f,
        intArrayOf(0x00FFFFFF, 0x40FFFFFF, 0x00FFFFFF),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP
    )
    private val period = 1500L
    init {
        shine.shader = shader
    }
    override fun onDraw(canvas: Canvas) {
        val r = minOf(12f * density, height / 2f)
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, r, r, base)
        getLocationOnScreen(loc)
        val phase = (SystemClock.uptimeMillis() % period) / period.toFloat()
        val bandX = -bandW + phase * (screenW + bandW * 2f)
        shaderMatrix.setTranslate(bandX - loc[0], 0f)
        shader.setLocalMatrix(shaderMatrix)
        canvas.drawRoundRect(rect, r, r, shine)
        postInvalidateOnAnimation()
    }
}
