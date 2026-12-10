package com.melnikgames.rave
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
class ReplySwipeCallback(
    context: Context,
    private val canReply: (Int) -> Boolean,
    private val onReply: (Int) -> Unit
) : ItemTouchHelper.Callback() {
    private val d = context.resources.displayMetrics.density
    private val maxSwipe = 80 * d
    private val trigger = 56 * d
    private val icon = ContextCompat.getDrawable(context, R.drawable.ic_reply)!!.mutate()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEC4899.toInt() }
    private var active = false
    private var lastDx = 0f
    private var vibrated = false
    @Suppress("DEPRECATION")
    override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
        val pos = vh.adapterPosition
        if (pos == RecyclerView.NO_POSITION || !canReply(pos)) return 0
        return makeMovementFlags(0, ItemTouchHelper.LEFT)
    }
    override fun onMove(
        rv: RecyclerView,
        vh: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ) = false
    override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
    override fun getSwipeThreshold(vh: RecyclerView.ViewHolder) = 10f
    override fun getSwipeEscapeVelocity(defaultValue: Float) = Float.MAX_VALUE
    override fun getSwipeVelocityThreshold(defaultValue: Float) = Float.MAX_VALUE
    @Suppress("DEPRECATION")
    override fun onChildDraw(
        c: Canvas,
        rv: RecyclerView,
        vh: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
            super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
            return
        }
        val tx = max(dX, -maxSwipe)
        if (isCurrentlyActive) {
            active = true
            lastDx = tx
            if (abs(tx) >= trigger) {
                if (!vibrated) {
                    vibrated = true
                    rv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
            } else {
                vibrated = false
            }
        } else if (active) {
            active = false
            if (abs(lastDx) >= trigger) {
                val pos = vh.adapterPosition
                if (pos != RecyclerView.NO_POSITION) onReply(pos)
            }
        }
        val progress = min(1f, abs(tx) / trigger)
        if (progress > 0f) {
            val iv = vh.itemView
            val cx = iv.right - 28 * d
            val cy = iv.top + iv.height / 2f
            bgPaint.alpha = (progress * 60).toInt()
            c.drawCircle(cx, cy, 16 * d * progress, bgPaint)
            icon.alpha = (progress * 255).toInt()
            val half = (9 * d * (0.6f + 0.4f * progress)).toInt()
            icon.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            icon.draw(c)
        }
        super.onChildDraw(c, rv, vh, tx, dY, actionState, isCurrentlyActive)
    }
    override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
        super.clearView(rv, vh)
        active = false
        vibrated = false
        lastDx = 0f
    }
}
