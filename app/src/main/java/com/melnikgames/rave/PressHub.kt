package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.hypot
import kotlin.math.max
class PressHub(context: Context) {
    private class T(
        val view: View,
        val isList: Boolean,
        val scale: Float,
        val tilt: Float,
        val fast: Boolean
    )
    private val activity: Activity? = findActivity(context)
    private val density = context.resources.displayMetrics.density
    private val targets = ArrayList<T>()
    private val loc = IntArray(2)
    private var active: View? = null
    private var aTilt = 6f
    private var aFast = false
    private var downX = 0f
    private var downY = 0f
    fun add(v: View, scale: Float = 0.95f, tilt: Float = 6f, fast: Boolean = false) {
        targets.add(T(v, false, scale, tilt, fast))
    }
    fun addList(v: ViewGroup, scale: Float = 0.97f, tilt: Float = 4f) {
        targets.add(T(v, true, scale, tilt, false))
    }
    fun install() {
        val w = activity?.window ?: return
        val base = w.callback ?: return
        if (base is Hook) return
        w.callback = Hook(base)
    }
    private inner class Hook(val base: Window.Callback) : Window.Callback by base {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            try {
                onTouch(event)
            } catch (_: Throwable) {
            }
            return base.dispatchTouchEvent(event)
        }
    }
    private fun onTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                release()
                downX = e.rawX
                downY = e.rawY
                find(e.rawX, e.rawY)
            }
            MotionEvent.ACTION_MOVE -> {
                val v = active ?: return
                if (hypot(e.rawX - downX, e.rawY - downY) > 48f * density) {
                    release()
                } else {
                    tilt(v, e.rawX, e.rawY, if (aFast) 40 else 70)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
    }
    private fun inside(v: View, x: Float, y: Float): Boolean {
        if (!v.isShown || v.width == 0) return false
        v.getLocationOnScreen(loc)
        return x >= loc[0] && x <= loc[0] + v.width && y >= loc[1] && y <= loc[1] + v.height
    }
    private fun find(x: Float, y: Float) {
        for (t in targets) {
            if (t.isList) {
                val g = t.view as ViewGroup
                if (!inside(g, x, y)) continue
                for (i in g.childCount - 1 downTo 0) {
                    val c = g.getChildAt(i)
                    if (inside(c, x, y)) {
                        start(c, t, x, y)
                        return
                    }
                }
            } else if (inside(t.view, x, y)) {
                start(t.view, t, x, y)
                return
            }
        }
    }
    private fun start(v: View, t: T, x: Float, y: Float) {
        active = v
        aTilt = t.tilt
        aFast = t.fast
        v.cameraDistance = max(v.width, 1) * 8f * density
        v.animate().cancel()
        v.animate()
            .scaleX(t.scale).scaleY(t.scale)
            .setDuration(if (t.fast) 50 else 120)
            .setInterpolator(DecelerateInterpolator())
            .start()
        tilt(v, x, y, if (t.fast) 50 else 120, t.scale)
    }
    private fun tilt(v: View, x: Float, y: Float, dur: Long, scale: Float? = null) {
        v.getLocationOnScreen(loc)
        val hw = max(1f, v.width / 2f)
        val hh = max(1f, v.height / 2f)
        val nx = ((x - (loc[0] + hw)) / hw).coerceIn(-1f, 1f)
        val ny = ((y - (loc[1] + hh)) / hh).coerceIn(-1f, 1f)
        val a = v.animate()
            .rotationY(nx * aTilt)
            .rotationX(-ny * aTilt)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
        if (scale != null) a.scaleX(scale).scaleY(scale)
        a.start()
    }
    private fun release() {
        val v = active ?: return
        active = null
        v.animate().cancel()
        v.animate()
            .scaleX(1f).scaleY(1f).rotationX(0f).rotationY(0f)
            .setDuration(380)
            .setInterpolator(OvershootInterpolator(2.2f))
            .start()
    }
    private fun findActivity(c: Context): Activity? {
        var x: Context? = c
        while (x is ContextWrapper) {
            if (x is Activity) return x
            x = x.baseContext
        }
        return null
    }
}
