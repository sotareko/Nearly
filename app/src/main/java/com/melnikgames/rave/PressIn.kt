package com.melnikgames.rave
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.max
@SuppressLint("ClickableViewAccessibility")
fun View.installPressIn(
    pressScale: Float = 0.95f,
    maxTiltDeg: Float = 7f,
    onClick: (() -> Unit)? = null
) {
    addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
        if (v.width > 0) v.cameraDistance = v.width * 8f * v.resources.displayMetrics.density
    }
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val hw = max(1f, v.width / 2f)
                val hh = max(1f, v.height / 2f)
                val nx = ((e.x - hw) / hw).coerceIn(-1f, 1f)
                val ny = ((e.y - hh) / hh).coerceIn(-1f, 1f)
                v.animate()
                    .scaleX(pressScale).scaleY(pressScale)
                    .rotationY(nx * maxTiltDeg)
                    .rotationX(-ny * maxTiltDeg)
                    .setDuration(if (e.actionMasked == MotionEvent.ACTION_DOWN) 120 else 70)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate()
                    .scaleX(1f).scaleY(1f).rotationX(0f).rotationY(0f)
                    .setDuration(380)
                    .setInterpolator(OvershootInterpolator(2.2f))
                    .start()
                if (e.actionMasked == MotionEvent.ACTION_UP) onClick?.invoke()
                true
            }
            else -> false
        }
    }
}
