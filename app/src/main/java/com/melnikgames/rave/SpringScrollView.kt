package com.melnikgames.rave
import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.core.widget.NestedScrollView
import kotlin.math.abs
class SpringScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : NestedScrollView(context, attrs, defStyleAttr) {
    companion object {
        private const val OMEGA = 12f          // собственная частота пружины (рад/с)
        private const val ZETA = 0.92f         // коэффициент затухания (≈ критическое)
        private const val RUBBER_C = 0.55f     // «жёсткость» резинки при оттягивании
        private const val FLING_FACTOR = 0.5f  // доля скорости броска, уходящая в отскок
        private const val MAX_FLING_V = 9000f
    }
    private val k = OMEGA * OMEGA
    private val c = 2f * ZETA * OMEGA
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var pulling = false
    private var pullSign = 1f
    private var raw = 0f
    private var childLocked = false
    private var offset = 0f
    private var vel = 0f
    private var running = false
    private var lastFrame = 0L
    private val frameCb: Choreographer.FrameCallback = Choreographer.FrameCallback { now -> step(now) }
    private var flinging = false
    private var lastScrollTime = 0L
    private var lastScrollVel = 0f
    private fun dMax() = height * 0.45f
    private fun rubber(x: Float): Float {
        val d = dMax()
        return d * (1f - 1f / (x * RUBBER_C / d + 1f))
    }
    private fun inverseRubber(y: Float): Float {
        val d = dMax()
        val r = (y / d).coerceIn(0f, 0.98f)
        return d / RUBBER_C * (1f / (1f - r) - 1f)
    }
    private fun setOffset(v: Float) {
        offset = v
        getChildAt(0)?.translationY = v
    }
    private fun startSpring(from: Float, v0: Float) {
        setOffset(from)
        vel = v0
        lastFrame = 0L
        if (!running) {
            running = true
            Choreographer.getInstance().postFrameCallback(frameCb)
        }
    }
    private fun stopSpring() {
        if (running) {
            running = false
            Choreographer.getInstance().removeFrameCallback(frameCb)
        }
        vel = 0f
        lastFrame = 0L
    }
    private fun step(now: Long) {
        if (!running) return
        val dt = if (lastFrame == 0L) 0.016f
        else ((now - lastFrame) / 1_000_000_000f).coerceAtMost(0.034f)
        lastFrame = now
        var t = dt
        while (t > 0f) {
            val h = minOf(0.004f, t)
            vel += (-k * offset - c * vel) * h
            offset += vel * h
            t -= h
        }
        setOffset(offset)
        if (abs(offset) < 0.3f && abs(vel) < 6f) {
            setOffset(0f)
            vel = 0f
            running = false
            lastFrame = 0L
        } else {
            Choreographer.getInstance().postFrameCallback(frameCb)
        }
    }
    override fun fling(velocityY: Int) {
        val atTop = !canScrollVertically(-1)
        val atBottom = !canScrollVertically(1)
        if (velocityY < 0 && atTop) {
            kick(-velocityY.toFloat())
            return
        }
        if (velocityY > 0 && atBottom) {
            kick(-velocityY.toFloat())
            return
        }
        flinging = true
        lastScrollVel = velocityY.toFloat()
        super.fling(velocityY)
    }
    private fun kick(v: Float) {
        val vv = (v * FLING_FACTOR).coerceIn(-MAX_FLING_V, MAX_FLING_V)
        if (abs(vv) > 200f) startSpring(0f, vv)
    }
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val now = SystemClock.uptimeMillis()
        if (flinging) {
            val hitTop = t <= 0 && t < oldt
            val hitBottom = t > oldt && !canScrollVertically(1)
            if (hitTop || hitBottom) {
                flinging = false
                kick(-lastScrollVel)
            } else {
                val gap = now - lastScrollTime
                if (gap in 1..100) lastScrollVel = (t - oldt) * 1000f / gap
            }
        }
        lastScrollTime = now
    }
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        childLocked = disallowIntercept
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val child = getChildAt(0) ?: return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                childLocked = false
                flinging = false
                stopSpring()
                downY = e.y
                lastY = e.y
                val t = child.translationY
                if (abs(t) > 0.5f) {
                    pulling = true
                    pullSign = if (t > 0f) 1f else -1f
                    raw = pullSign * inverseRubber(abs(t))
                    offset = t
                    return true
                }
                pulling = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - lastY
                lastY = e.y
                if (!pulling) {
                    val total = e.y - downY
                    val atTop = !canScrollVertically(-1)
                    val atBottom = !canScrollVertically(1)
                    val start = (dy > 0 && total > slop && atTop) ||
                        (dy < 0 && total < -slop && atBottom)
                    if (!start || childLocked) return super.dispatchTouchEvent(e)
                    pulling = true
                    pullSign = if (dy > 0) 1f else -1f
                    raw = 0f
                    val cancel = MotionEvent.obtain(e)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                raw += dy
                if (raw * pullSign <= 0f) {
                    setOffset(0f)
                    pulling = false
                    downY = e.y
                    val down = MotionEvent.obtain(e)
                    down.action = MotionEvent.ACTION_DOWN
                    val r = super.dispatchTouchEvent(down)
                    down.recycle()
                    return r
                }
                setOffset(pullSign * rubber(abs(raw)))
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                childLocked = false
                if (pulling) {
                    pulling = false
                    startSpring(offset, 0f)
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }
    override fun onDetachedFromWindow() {
        stopSpring()
        super.onDetachedFromWindow()
    }
}
