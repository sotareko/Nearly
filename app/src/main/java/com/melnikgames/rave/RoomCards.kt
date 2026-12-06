package com.melnikgames.rave
import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import com.melnikgames.rave.databinding.ItemRoomBinding
data class RoomListItem(
    val code: String,
    val videoName: String,
    val durationMs: Long,
    val createdBy: String,
    val online: Long,
    val broken: Boolean = false
)
class RoomCards(
    private val container: LinearLayout,
    private val onOpen: (String) -> Unit,
    private val onDelete: (String) -> Unit,
    private val canDelete: () -> Boolean = { false }
) {
    private class Holder(val b: ItemRoomBinding, var item: RoomListItem) {
        var anims: Array<Animator>? = null
    }
    private val holders = LinkedHashMap<String, Holder>()
    private val inflater = LayoutInflater.from(container.context)
    fun submit(list: List<RoomListItem>, cascade: Boolean) {
        val oldCodes = ArrayList(holders.keys)
        val newCodes = list.map { it.code }
        if (oldCodes == newCodes) {
            for (r in list) {
                val h = holders[r.code] ?: continue
                if (h.item != r) bind(h, r, h.item.online != r.online)
            }
            return
        }
        val old = HashMap(holders)
        holders.clear()
        container.removeAllViews()
        for ((i, r) in list.withIndex()) {
            var h: Holder? = old.remove(r.code)
            val isNew = h == null
            if (h == null) {
                h = Holder(ItemRoomBinding.inflate(inflater, container, false), r)
                setupTouch(h)
            } else {
                val v = h.b.root
                v.animate().cancel()
                v.alpha = 1f
                v.scaleX = 1f
                v.scaleY = 1f
                v.translationY = 0f
            }
            bind(h, r, false)
            holders[r.code] = h
            container.addView(h.b.root)
            if (isNew) animateIn(h.b.root, if (cascade) 80L * minOf(i, 8) else 0L)
        }
        for (h in old.values) stopLive(h)
    }
    fun stopAll() {
        for (h in holders.values) stopLive(h)
    }
    fun startAll() {
        for (h in holders.values) if (isLive(h.item)) startLive(h)
    }
    private fun isLive(r: RoomListItem) = r.online > 0 && !r.broken
    private fun animateIn(v: View, delay: Long) {
        val d = v.resources.displayMetrics.density
        v.alpha = 0f
        v.scaleX = 0.94f
        v.scaleY = 0.94f
        v.translationY = 28f * d
        v.animate()
            .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setStartDelay(delay)
            .setDuration(460)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
            .start()
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch(h: Holder) {
        h.b.root.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.scaleX = 0.97f
                    v.scaleY = 0.97f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(320)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            }
            false
        }
    }
    private fun bind(h: Holder, r: RoomListItem, bump: Boolean) {
        h.item = r
        val b = h.b
        val ctx = b.root.context
        b.txtCode.text = r.code
        b.txtVideo.text = when {
            r.broken -> ctx.getString(R.string.room_broken)
            r.videoName.isEmpty() -> ctx.getString(R.string.room_no_name)
            else -> r.videoName
        }
        val dur = if (r.broken) "" else Util.formatTime(r.durationMs)
        b.txtInfo.tag = r.code
        b.txtInfo.text = dur
        if (!r.broken && r.createdBy.isNotEmpty()) {
            if (Regex("^[A-Za-z0-9_-]{20,40}$").matches(r.createdBy)) {
                Profiles.get(r.createdBy) { p ->
                    if (b.txtInfo.tag == r.code && p.name.isNotEmpty()) {
                        b.txtInfo.text = dur + " · " + ctx.getString(R.string.room_by_fmt, p.name)
                    }
                }
            } else if (r.createdBy.length <= 20) {
                b.txtInfo.text = dur + " · " + ctx.getString(R.string.room_by_fmt, r.createdBy)
            }
        }
        val on = r.online > 0
        b.txtOnline.text = ctx.getString(R.string.room_online_fmt, r.online)
        b.txtOnline.setTextColor(if (on) 0xFF4CC2A1.toInt() else 0xFF959AA1.toInt())
        b.dotOnline.alpha = if (on) 1f else 0.35f
        val joinable = !r.broken
        b.btnJoin.visibility = if (joinable) View.VISIBLE else View.GONE
        b.root.setOnClickListener(if (joinable) View.OnClickListener { onOpen(r.code) } else null)
        b.root.isClickable = joinable
        b.btnDelete.visibility = if (canDelete()) View.VISIBLE else View.GONE
        b.btnDelete.setOnClickListener { if (canDelete()) onDelete(r.code) }
        stopLive(h)
        if (isLive(r)) startLive(h)
        if (bump) {
            b.txtOnline.animate().cancel()
            b.txtOnline.scaleX = 1.35f
            b.txtOnline.scaleY = 1.35f
            b.txtOnline.animate().scaleX(1f).scaleY(1f).setDuration(420)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
    }
    private fun startLive(h: Holder) {
        stopLive(h)
        val d = h.b.root.resources.displayMetrics.density
        val dot = ObjectAnimator.ofPropertyValuesHolder(
            h.b.dotOnline,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.7f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.7f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.45f)
        ).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val nudge = ObjectAnimator.ofFloat(h.b.txtJoin, View.TRANSLATION_X, 0f, 5f * d).apply {
            duration = 700
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
        }
        h.anims = arrayOf(dot, nudge)
        dot.start()
        nudge.start()
    }
    private fun stopLive(h: Holder) {
        val a = h.anims
        if (a != null) for (x in a) x.cancel()
        h.anims = null
        h.b.dotOnline.scaleX = 1f
        h.b.dotOnline.scaleY = 1f
        h.b.dotOnline.alpha = if (h.item.online > 0) 1f else 0.35f
        h.b.txtJoin.translationX = 0f
    }
}
