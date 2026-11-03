package com.melnikgames.rave
import android.os.SystemClock
internal class WatchDoubleTap(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    private var dtChainUntil = 0L
    private var dtSide = 0
    private var dtSeconds = 0
    fun setupDoubleTapSeek() {
        val gd = android.view.GestureDetector(
            a,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: android.view.MotionEvent): Boolean = true
                override fun onSingleTapUp(e: android.view.MotionEvent): Boolean {
                    if (SystemClock.uptimeMillis() < dtChainUntil) {
                        doubleTapSeek(e.x)
                        return true
                    }
                    return false
                }
                override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                    doubleTapSeek(e.x)
                    return true
                }
                override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                    if (SystemClock.uptimeMillis() < dtChainUntil) return true
                    val pl = a.wPlayer
                    if (pl.panelShown) {
                        handler.removeCallbacks(pl.hideControlsRunnable)
                        pl.hideControlsInFullscreen()
                    } else {
                        pl.showControlsInFullscreen()
                    }
                    return true
                }
            }
        )
        b.playerContainer.setOnTouchListener { _, ev ->
            gd.onTouchEvent(ev)
            true
        }
    }
    private fun doubleTapSeek(x: Float) {
        val p = a.player ?: return
        val w = b.playerContainer.width
        if (w <= 0) return
        val side = if (x < w / 2f) -1 else 1
        val now = SystemClock.uptimeMillis()
        dtSeconds = if (now < dtChainUntil && side == dtSide) dtSeconds + 10 else 10
        dtSide = side
        dtChainUntil = now + 700L
        val d = p.duration
        val t = p.currentPosition + side * 10000L
        p.seekTo(
            if (side < 0) maxOf(0L, t)
            else if (d > 0) minOf(t, d) else t
        )
        a.wSync.publishState()
        b.seekRipple.show(side, "$dtSeconds сек.")
    }
}
