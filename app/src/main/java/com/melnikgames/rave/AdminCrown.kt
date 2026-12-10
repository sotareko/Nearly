package com.melnikgames.rave
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import java.util.WeakHashMap
import kotlin.math.hypot
object AdminCrown {
    private const val HANDCUFFS_UID = "GJvvHYwJ8rQXDiT5V0o1abDzDOB2"
    private const val HOLD_MS = 240L
    private const val TAP_DELAY_MS = 130L
    private val touches = WeakHashMap<TextView, BadgeTouch>()
    private val expect = WeakHashMap<TextView, String>()
    private val known = HashMap<String, Bitmap>()
    private fun isAdmin(uid: String?): Boolean =
        uid != null && BuildConfig.ADMIN_UID.isNotEmpty() && uid == BuildConfig.ADMIN_UID
    /** Корона или наручники (а значит, и право на свой статус). */
    fun hasBadge(uid: String?): Boolean = uid != null && (isAdmin(uid) || uid == HANDCUFFS_UID)
    fun hasStatus(uid: String): Boolean = known.containsKey(uid)
    /** Запомнить (или убрать при null) статус пользователя. */
    fun putStatus(uid: String, bmp: Bitmap?) {
        if (bmp != null) known[uid] = bmp else known.remove(uid)
        Profiles.invalidate(uid)
    }
    /** Значок у этого имени можно менять нажатием (только свой профиль). Звать до set(). */
    fun editable(tv: TextView, onTap: () -> Unit) {
        tv.setTag(R.id.status_tap, onTap)
    }
    @Suppress("UNCHECKED_CAST")
    private fun editor(tv: TextView): (() -> Unit)? = tv.getTag(R.id.status_tap) as? (() -> Unit)
    /** Монета слева в произвольном TextView (плитка статуса в карточке пользователя). */
    fun coin(tv: TextView, bmp: Bitmap, size: Int) = showCoin(tv, bmp, size, true)
    fun noCoin(tv: TextView) = clearBadge(tv)
    private fun clearBadge(tv: TextView) {
        touches.remove(tv)?.release()
        tv.setOnTouchListener(null)
        tv.setCompoundDrawablesRelative(null, null, null, null)
    }
    private fun fallback(tv: TextView, admin: Boolean, hasOwnBadge: Boolean) {
        when {
            hasOwnBadge -> showBadge(tv, admin)
            editor(tv) != null -> showEmpty(tv)
            else -> clearBadge(tv)
        }
    }
    /** Справа от имени: свой статус (у всех); если его нет, у владельцев короны / наручников они. */
    fun set(tv: TextView, name: String, uid: String?) {
        tv.text = name
        val admin = isAdmin(uid)
        val cuffs = !admin && uid != null && uid == HANDCUFFS_UID
        val own = admin || cuffs
        val id = uid
        if (id == null || id.isEmpty()) {
            expect.remove(tv)
            clearBadge(tv)
            return
        }
        expect[tv] = id
        val st = known[id]
        if (st != null) showStatus(tv, st) else fallback(tv, admin, own)
        Profiles.get(id) { p ->
            if (expect[tv] != id) return@get
            val s = p.status
            if (s != null) {
                known[id] = s
                showStatus(tv, s)
            } else if (p.statusUrl.isEmpty() && p.name.isNotEmpty()) {
                known.remove(id)
                val cur = tv.compoundDrawablesRelative[2] as? StatusDrawable
                if (cur != null && !cur.flat) fallback(tv, admin, own)
            }
        }
    }
    private fun badgeSize(tv: TextView, k: Float): Int = (tv.textSize * k).toInt().coerceAtLeast(1)
    private fun showStatus(tv: TextView, bmp: Bitmap) = showCoin(tv, bmp, badgeSize(tv, 1.25f), false)
    private fun showCoin(tv: TextView, bmp: Bitmap, size: Int, atStart: Boolean) {
        val cur = tv.compoundDrawablesRelative[if (atStart) 0 else 2] as? StatusDrawable
        if (cur != null && !cur.flat && cur.bmp === bmp && cur.sizePx == size) return
        val d = StatusDrawable(bmp, size)
        place(tv, d, StatusBadge(d), atStart)
    }
    private fun showEmpty(tv: TextView) {
        val size = badgeSize(tv, 1.25f)
        val cur = tv.compoundDrawablesRelative[2] as? StatusDrawable
        if (cur != null && cur.flat && cur.sizePx == size) return
        val d = StatusDrawable(smiley(tv.context, size), size, true)
        place(tv, d, StatusBadge(d), false)
    }
    private fun smiley(ctx: Context, size: Int): Bitmap {
        val s = size * 3
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val dr = ContextCompat.getDrawable(ctx, R.drawable.ic_status_empty)!!.mutate()
        dr.setBounds(-s / 10, -s / 10, s + s / 10, s + s / 10)
        dr.draw(Canvas(bmp))
        return bmp
    }
    private fun showBadge(tv: TextView, admin: Boolean) {
        val size = badgeSize(tv, 1.1f)
        val cur = tv.compoundDrawablesRelative[2]
        val same = if (admin) cur is CrownDrawable && cur.sizePx == size
        else cur is HandcuffsDrawable && cur.sizePx == size
        if (same && touches[tv]?.badge?.drawable === cur) return
        if (admin) {
            val d = CrownDrawable(size)
            place(tv, d, CrownBadge(d), false)
        } else {
            val d = HandcuffsDrawable(size)
            place(tv, d, CuffsBadge(d), false)
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun place(tv: TextView, d: Drawable, badge: Badge, atStart: Boolean) {
        touches.remove(tv)?.release()
        tv.setOnTouchListener(null)
        if (atStart) tv.setCompoundDrawablesRelative(d, null, null, null)
        else tv.setCompoundDrawablesRelative(null, null, d, null)
        tv.compoundDrawablePadding = (4 * tv.resources.displayMetrics.density).toInt()
        val t = BadgeTouch(tv, badge, atStart)
        touches[tv] = t
        tv.setOnTouchListener(t)
    }
    private interface Badge {
        val drawable: Drawable
        val canTurn: Boolean
        var hidden: Boolean
        var host: View?
        var onSettled: (() -> Unit)?
        fun pressIn(nx: Float, ny: Float)
        fun beginInteract()
        fun dragBy(dx: Float, dy: Float, dtMs: Long)
        fun endInteract()
        fun reset()
        fun newOverlay(): Drawable
    }
    private class StatusBadge(val d: StatusDrawable) : Badge {
        override val drawable: Drawable get() = d
        override val canTurn: Boolean get() = !d.flat
        override var hidden: Boolean
            get() = d.hidden
            set(v) { d.hidden = v }
        override var host: View?
            get() = d.host
            set(v) { d.host = v }
        override var onSettled: (() -> Unit)?
            get() = d.onSettled
            set(v) { d.onSettled = v }
        override fun pressIn(nx: Float, ny: Float) = d.pressIn(nx, ny)
        override fun beginInteract() = d.beginInteract()
        override fun dragBy(dx: Float, dy: Float, dtMs: Long) = d.dragBy(dx, dy, dtMs)
        override fun endInteract() = d.endInteract()
        override fun reset() = d.reset()
        override fun newOverlay(): Drawable = StatusOverlay(d)
    }
    private class CrownBadge(val d: CrownDrawable) : Badge {
        override val drawable: Drawable get() = d
        override val canTurn: Boolean get() = true
        override var hidden: Boolean
            get() = d.hidden
            set(v) { d.hidden = v }
        override var host: View?
            get() = d.host
            set(v) { d.host = v }
        override var onSettled: (() -> Unit)?
            get() = d.onSettled
            set(v) { d.onSettled = v }
        override fun pressIn(nx: Float, ny: Float) = d.pressIn()
        override fun beginInteract() = d.beginInteract()
        override fun dragBy(dx: Float, dy: Float, dtMs: Long) = d.dragBy(dx, dy, dtMs)
        override fun endInteract() = d.endInteract()
        override fun reset() = d.reset()
        override fun newOverlay(): Drawable = CrownOverlay(d)
    }
    private class CuffsBadge(val d: HandcuffsDrawable) : Badge {
        override val drawable: Drawable get() = d
        override val canTurn: Boolean get() = true
        override var hidden: Boolean
            get() = d.hidden
            set(v) { d.hidden = v }
        override var host: View?
            get() = d.host
            set(v) { d.host = v }
        override var onSettled: (() -> Unit)?
            get() = d.onSettled
            set(v) { d.onSettled = v }
        override fun pressIn(nx: Float, ny: Float) = d.pressIn()
        override fun beginInteract() = d.beginInteract()
        override fun dragBy(dx: Float, dy: Float, dtMs: Long) = d.dragBy(dx, dy, dtMs)
        override fun endInteract() = d.endInteract()
        override fun reset() = d.reset()
        override fun newOverlay(): Drawable = HandcuffsOverlay(d)
    }
    private class Saved(
        val v: View,
        val clipChildren: Boolean,
        val z: Float,
        val outline: ViewOutlineProvider?
    )
    private class BadgeTouch(val tv: TextView, val badge: Badge, val atStart: Boolean) : View.OnTouchListener {
        private var active = false
        private var turning = false
        private var downX = 0f
        private var downY = 0f
        private var downT = 0L
        private var lastX = 0f
        private var lastY = 0f
        private var lastT = 0L
        private val slop = ViewConfiguration.get(tv.context).scaledTouchSlop
        private val saved = ArrayList<Saved>()
        private var overlay: Drawable? = null
        private val hold = Runnable { turn() }
        private val detachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                if (active || overlay != null) abort()
            }
        }
        init {
            tv.addOnAttachStateChangeListener(detachListener)
        }
        private fun onRight(): Boolean = atStart == (tv.layoutDirection == View.LAYOUT_DIRECTION_RTL)
        private fun badgeLeft(): Int {
            val w = badge.drawable.bounds.width()
            return if (onRight()) tv.width - tv.paddingRight - w else tv.paddingLeft
        }
        private fun badgeTop(): Int {
            val h = badge.drawable.bounds.height()
            val cy = tv.paddingTop + (tv.height - tv.paddingTop - tv.paddingBottom) / 2f
            return (cy - h / 2f).toInt()
        }
        private fun hit(x: Float, y: Float): Boolean {
            val w = badge.drawable.bounds.width()
            val h = badge.drawable.bounds.height()
            val slopPx = 6 * tv.resources.displayMetrics.density
            val cy = tv.paddingTop + (tv.height - tv.paddingTop - tv.paddingBottom) / 2f
            if (Math.abs(y - cy) > h / 2f + slopPx) return false
            return if (onRight()) x >= tv.width - tv.paddingRight - w - slopPx
            else x <= tv.paddingLeft + w + slopPx
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (active || overlay != null) abort()
                    if (!hit(ev.x, ev.y)) return false
                    downX = ev.x
                    downY = ev.y
                    downT = ev.eventTime
                    lastX = ev.x
                    lastY = ev.y
                    lastT = ev.eventTime
                    startActive(ev.x, ev.y)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!active) return false
                    if (!turning && hypot(ev.x - downX, ev.y - downY) > slop) turn()
                    if (turning) badge.dragBy(ev.x - lastX, ev.y - lastY, ev.eventTime - lastT)
                    lastX = ev.x
                    lastY = ev.y
                    lastT = ev.eventTime
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!active) return false
                    val moved = hypot(ev.x - downX, ev.y - downY)
                    val action = editor(tv)
                    val tap = if (action != null) !turning && moved <= slop * 2
                    else ev.eventTime - downT < 250L && moved <= slop
                    finish()
                    if (tap) {
                        // пауза, чтобы было видно, как значок отпружинил
                        if (action != null) tv.postDelayed({ action() }, TAP_DELAY_MS)
                        else clickThrough()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (!active) return false
                    finish()
                    return true
                }
            }
            return active
        }
        private fun startActive(x: Float, y: Float) {
            active = true
            turning = false
            tv.parent?.requestDisallowInterceptTouchEvent(true)
            tv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            prepare()
            badge.host = tv
            badge.onSettled = { cleanup() }
            val ov = badge.newOverlay()
            val w = badge.drawable.bounds.width()
            val h = badge.drawable.bounds.height()
            val l = badgeLeft()
            val t = badgeTop()
            ov.setBounds(l, t, l + w, t + h)
            tv.overlay.add(ov)
            overlay = ov
            badge.hidden = true
            if (editor(tv) != null) {
                // свой значок: сначала вдавливается, крутить начинаем, если удержали или потянули
                val nx = ((x - (l + w / 2f)) / (w / 2f)).coerceIn(-1f, 1f)
                val ny = ((y - (t + h / 2f)) / (h / 2f)).coerceIn(-1f, 1f)
                badge.pressIn(nx, ny)
                if (badge.canTurn) tv.postDelayed(hold, HOLD_MS)
            } else {
                turning = true
                badge.beginInteract()
            }
            tv.invalidate()
        }
        private fun turn() {
            if (!active || turning || !badge.canTurn) return
            tv.removeCallbacks(hold)
            turning = true
            badge.beginInteract()
            tv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        private fun finish() {
            tv.removeCallbacks(hold)
            active = false
            badge.endInteract()
        }
        private fun clickThrough() {
            var p: Any? = tv
            while (p is View) {
                if (p.isClickable) {
                    p.performClick()
                    return
                }
                p = p.parent
            }
        }
        private fun abort() {
            tv.removeCallbacks(hold)
            if (active || overlay != null) badge.reset()
            active = false
            cleanup()
        }
        fun release() {
            tv.removeOnAttachStateChangeListener(detachListener)
            abort()
            badge.host = null
            badge.onSettled = null
        }
        private fun cleanup() {
            overlay?.let { tv.overlay.remove(it) }
            overlay = null
            badge.hidden = false
            restore()
            tv.invalidate()
        }
        private fun prepare() {
            if (saved.isNotEmpty()) return
            val zUp = 24f * tv.resources.displayMetrics.density
            remember(tv, true, zUp)
            var stopZ = false
            var p = tv.parent
            while (p is ViewGroup) {
                if (p is RecyclerView || p is ScrollView || p is NestedScrollView) stopZ = true
                remember(p, !stopZ, zUp)
                p = p.parent
            }
        }
        private fun remember(v: View, raise: Boolean, zUp: Float) {
            saved.add(
                Saved(
                    v,
                    if (v is ViewGroup) v.clipChildren else true,
                    v.translationZ,
                    v.outlineProvider
                )
            )
            if (v is ViewGroup) v.clipChildren = false
            if (raise) {
                v.translationZ = zUp
                if (!v.clipToOutline) v.outlineProvider = null // без тени
            }
        }
        private fun restore() {
            if (saved.isEmpty()) return
            for (s in saved) {
                val v = s.v
                if (v is ViewGroup) v.clipChildren = s.clipChildren
                v.translationZ = s.z
                v.outlineProvider = s.outline
            }
            saved.clear()
        }
    }
}
