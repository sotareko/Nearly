package com.melnikgames.rave
import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
@SuppressLint("ClickableViewAccessibility")
internal fun pressTap(v: View, minHoldMs: Long = 140L) {
    var downAt = 0L
    val release = Runnable {
        v.animate().scaleX(1f).scaleY(1f)
            .setDuration(280)
            .setInterpolator(OvershootInterpolator(2.4f))
            .start()
    }
    v.setOnTouchListener { view, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.removeCallbacks(release)
                downAt = SystemClock.uptimeMillis()
                view.animate().scaleX(0.94f).scaleY(0.94f)
                    .setDuration(90)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wait = (minHoldMs - (SystemClock.uptimeMillis() - downAt)).coerceAtLeast(0L)
                view.postDelayed(release, wait)
            }
        }
        false
    }
}
