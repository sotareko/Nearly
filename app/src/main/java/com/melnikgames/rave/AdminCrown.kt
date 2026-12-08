package com.melnikgames.rave
import android.annotation.SuppressLint
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import java.util.WeakHashMap
import kotlin.math.hypot
object AdminCrown {
    private const val HANDCUFFS_UID = "GJvvHYwJ8rQXDiT5V0o1abDzDOB2"
    private val touches = WeakHashMap<TextView, BadgeTouch>()
    private val expect = WeakHashMap<TextView, String>()
    private val known = HashMap<String, android.graphics.Bitmap>()
    private fun isAdmin(uid: String?): Boolean =
        uid != null && BuildConfig.ADMIN_UID.isNotEmpty() && uid == BuildConfig.ADMIN_UID
    /** Корона или наручники (а значит, и право на свой статус). */
    fun hasBadge(uid: String?): Boolean = uid != null && (isAdmin(uid) || uid == HANDCUFFS_UID)
    /** Запомнить (или убрать при null) статус пользователя. */
    fun putStatus(uid: String, bmp: android.graphics.Bitmap?) {
        if (bmp != null) known[uid] = bmp else known.remove(uid)
        Profiles.invalidate(uid)
    }
    private fun clearBadge(tv: TextView) {
        touches.remove(tv)?.release()
        tv.setOnTouchListener(null)
        tv.setCompoundDrawablesRelative(null, null, null, null)
    }
    private fun fallback(tv: TextView, admin: Boolean, hasOwnBadge: Boolean) {
        if (hasOwnBadge) showBadge(tv, admin) else clearBadge(tv)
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
                if (tv.compoundDrawablesRelative[2] is StatusDrawable) fallback(tv, admin, own)
            }
        }
    }
    private fun showStatus(tv: TextView, bmp: android.graphics.Bitmap) {
        val size = (tv.textSize * 1.25f).toInt().coerceAtLeast(1)
        val cur = tv.compoundDrawablesRelative[2] as? StatusDrawable
        if (cur != null && cur.bmp === bmp && cur.sizePx == size) return
        touches.remove(tv)?.release()
        tv.setOnTouchListener(null)
        tv.setCompoundDrawablesRelative(null, null, StatusDrawable(bmp, size), null)
        tv.compoundDrawablePadding = (4 * tv.resources.displayMetrics.density).toInt()
    }
    private fun showBadge(tv: TextView, admin: Boolean) {
        val size = (tv.textSize * 1.1f).toInt().coerceAtLeast(1)
        val cur = tv.compoundDrawablesRelative[2]
        val drawable: Drawable
        if (admin) {
            val c = cur as? CrownDrawable
            drawable = if (c != null && c.sizePx == size) c
            else CrownDrawable(size).also { tv.setCompoundDrawablesRelative(null, null, it, null) }
        } else {
            val c = cur as? HandcuffsDrawable
            drawable = if (c != null && c.sizePx == size) c
            else HandcuffsDrawable(size).also { tv.setCompoundDrawablesRelative(null, null, it, null) }
        }
        tv.compoundDrawablePadding = (4 * tv.resources.displayMetrics.density).toInt()
        val old = touches[tv]
        if (old == null || old.badge.drawable !== drawable) {
            old?.release()
            val badge: Badge = if (drawable is CrownDrawable) CrownBadge(drawable)
            else CuffsBadge(drawable as HandcuffsDrawable)
            val t = BadgeTouch(tv, badge)
            touches[tv] = t
            tv.setOnTouchListener(t)
        }
    }
    private interface Badge {
        val drawable: Drawable
        var hidden: Boolean
        var host: View?
        var onSettled: (() -> Unit)?
        fun beginInteract()
        fun dragBy(dx: Float, dy: Float, dtMs: Long)
        fun endInteract()
        fun reset()
        fun newOverlay(): Drawable
    }
    private class CrownBadge(val d: CrownDrawable) : Badge {
        override val drawable: Drawable get() = d
        override var hidden: Boolean
            get() = d.hidden
            set(v) { d.hidden = v }
        override var host: View?
            get() = d.host
            set(v) { d.host = v }
        override var onSettled: (() -> Unit)?
            get() = d.onSettled
            set(v) { d.onSettled = v }
        override fun beginInteract() = d.beginInteract()
        override fun dragBy(dx: Float, dy: Float, dtMs: Long) = d.dragBy(dx, dy, dtMs)
        override fun endInteract() = d.endInteract()
        override fun reset() = d.reset()
        override fun newOverlay(): Drawable = CrownOverlay(d)
    }
    private class CuffsBadge(val d: HandcuffsDrawable) : Badge {
        override val drawable: Drawable get() = d
        override var hidden: Boolean
            get() = d.hidden
            set(v) { d.hidden = v }
        override var host: View?
            get() = d.host
            set(v) { d.host = v }
        override var onSettled: (() -> Unit)?
            get() = d.onSettled
            set(v) { d.onSettled = v }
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
    private class BadgeTouch(val tv: TextView, val badge: Badge) : View.OnTouchListener {
        private var active = false
        private var downX = 0f
        private var downY = 0f
        private var downT = 0L
        private var lastX = 0f
        private var lastY = 0f
        private var lastT = 0L
        private val slop = ViewConfiguration.get(tv.context).scaledTouchSlop
        private val saved = ArrayList<Saved>()
        private var overlay: Drawable? = null
        private val detachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                if (active || overlay != null) abort()
            }
        }
        init {
            tv.addOnAttachStateChangeListener(detachListener)
        }
        private fun badgeLeft(): Int {
            val w = badge.drawable.bounds.width()
            return if (tv.layoutDirection == View.LAYOUT_DIRECTION_RTL) tv.paddingLeft
            else tv.width - tv.paddingRight - w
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
            return if (tv.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                x <= tv.paddingLeft + w + slopPx
            } else {
                x >= tv.width - tv.paddingRight - w - slopPx
            }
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
                    startActive()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!active) return false
                    badge.dragBy(ev.x - lastX, ev.y - lastY, ev.eventTime - lastT)
                    lastX = ev.x
                    lastY = ev.y
                    lastT = ev.eventTime
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!active) return false
                    val tap = ev.eventTime - downT < 250L &&
                        hypot(ev.x - downX, ev.y - downY) <= slop
                    finish()
                    if (tap) clickThrough()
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
        private fun startActive() {
            active = true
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
            badge.beginInteract()
            tv.invalidate()
        }
        private fun finish() {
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
            if (active || overlay != null) badge.reset()
            active = false
            cleanup()
        }
        fun release() {
            tv.removeOnAttachStateChangeListener(detachListener)
            if (active || overlay != null) badge.reset()
            active = false
            cleanup()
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
