package com.melnikgames.rave
import android.graphics.Color
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.melnikgames.rave.WatchActivity.Companion.TICKER_GAP_DP
import com.melnikgames.rave.WatchActivity.Companion.TICKER_SPEED_DP_PER_SEC
internal class WatchTicker(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    private val tickerQueue = java.util.ArrayDeque<String>()
    private var tickerRunning = false
    private var tickerFreeAt = 0L
    private var activeTickers = 0
    private val tickerNextRunnable = Runnable { runNextTicker() }
    fun enqueueTicker(text: String) {
        if (tickerQueue.size >= 20) tickerQueue.pollFirst()
        tickerQueue.addLast(text)
        if (!tickerRunning) {
            tickerRunning = true
            val wait = maxOf(0L, tickerFreeAt - SystemClock.uptimeMillis())
            handler.postDelayed(tickerNextRunnable, wait)
        }
    }
    private fun runNextTicker() {
        val layer = b.tickerLayer
        val text = tickerQueue.pollFirst()
        if (text == null) {
            tickerRunning = false
            if (activeTickers <= 0) layer.visibility = View.GONE
            return
        }
        layer.visibility = View.VISIBLE
        if (layer.width == 0) {
            tickerQueue.addFirst(text)
            handler.postDelayed(tickerNextRunnable, 100)
            return
        }
        val density = a.resources.displayMetrics.density
        val tv = TextView(a)
        tv.text = text
        tv.setTextColor(Color.WHITE)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        tv.isSingleLine = true
        tv.gravity = Gravity.CENTER_VERTICAL
        tv.setShadowLayer(4f, 0f, 1f, Color.BLACK)
        tv.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val tw = tv.measuredWidth
        layer.addView(tv, FrameLayout.LayoutParams(tw, ViewGroup.LayoutParams.MATCH_PARENT))
        tv.translationX = layer.width.toFloat()
        val speed = TICKER_SPEED_DP_PER_SEC * density / 1000f
        val duration = ((layer.width + tw) / speed).toLong().coerceAtLeast(1L)
        activeTickers++
        tv.animate()
            .translationX(-tw.toFloat())
            .setDuration(duration)
            .setInterpolator(LinearInterpolator())
            .withEndAction {
                layer.removeView(tv)
                activeTickers--
                if (activeTickers <= 0 && tickerQueue.isEmpty() && !tickerRunning) {
                    layer.visibility = View.GONE
                }
            }
            .start()
        val gap = TICKER_GAP_DP * density
        val delay = ((tw + gap) / speed).toLong().coerceAtLeast(1L)
        tickerFreeAt = SystemClock.uptimeMillis() + delay
        handler.postDelayed(tickerNextRunnable, delay)
    }
    fun clearTicker() {
        handler.removeCallbacks(tickerNextRunnable)
        tickerQueue.clear()
        tickerRunning = false
        activeTickers = 0
        tickerFreeAt = 0L
        val layer = b.tickerLayer
        for (i in 0 until layer.childCount) layer.getChildAt(i).animate().cancel()
        layer.removeAllViews()
        layer.visibility = View.GONE
    }
}
