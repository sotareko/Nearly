package com.melnikgames.rave
import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.melnikgames.rave.databinding.ActivityMainBinding
object IdleAnimations {
    private const val MORPH_EVERY_MS = 4000L
    private const val MORPH_MS = 1100L
    fun start(b: ActivityMainBinding): List<ObjectAnimator> {
        val out = ArrayList<ObjectAnimator>()
        listOf(b.imgAvatar, b.tutorialIcon, b.tutorialCard).forEach { unclip(it) }
        bigCard(b.cardCreate as ViewGroup, out, rotateIcon = true, phase = 0L)
        bigCard(b.cardJoin as ViewGroup, out, rotateIcon = false, phase = 900L)
        statCard(b.cardStatTime as ViewGroup, out, clock = true)
        statCard(b.cardStatFriends as ViewGroup, out, clock = false)
        pulse(b.imgAvatar, 1f, 1.05f, 2600, 300L, out)
        loop(b.tutorialIcon, "rotation", -14f, 14f, 1700, 0L, out)
        pulse(b.tutorialIcon, 1f, 1.15f, 1100, 0L, out)
        if (!Store(b.root.context).tutorialSeen()) pulse(b.tutorialCard, 1f, 1.04f, 1100, 0L, out)
        return out
    }
    private fun unclip(v: View?) {
        var p: View? = v
        while (p != null) {
            (p as? ViewGroup)?.let {
                it.clipChildren = false
                it.clipToPadding = false
            }
            p = p.parent as? View
        }
    }

    private fun bigCard(card: ViewGroup, out: MutableList<ObjectAnimator>, rotateIcon: Boolean, phase: Long) {
        val inner = card.getChildAt(0) as? FrameLayout ?: return
        val deco = inner.getChildAt(0)
        val content = inner.getChildAt(1) as? LinearLayout
        val tile = content?.getChildAt(0) as? FrameLayout
        val icon = tile?.getChildAt(0)
        val d = card.resources.displayMetrics.density
        inner.clipChildren = false
        inner.clipToPadding = false
        content?.clipChildren = false
        content?.clipToPadding = false
        tile?.clipChildren = false
        tile?.clipToPadding = false
        if (deco != null) {
            loop(deco, "translationX", 0f, -10f * d, 5200, phase, out)
            loop(deco, "translationY", 0f, 8f * d, 6100, phase, out)
            pulse(deco, 1f, 1.1f, 5600, phase, out)
            morph(deco, phase, out)
        }
        if (tile != null) pulse(tile, 1f, 1.07f, 2200, phase, out)
        if (icon != null) {
            if (rotateIcon) {
                loop(icon, "rotation", -12f, 12f, 2400, phase, out)
            } else {
                loop(icon, "translationY", 0f, -3.5f * d, 1300, phase, out)
            }
        }
        addShine(inner, phase, out)
    }
    private fun morph(deco: View, phase: Long, out: MutableList<ObjectAnimator>) {
        val drawable = MorphDeco(0x1AFFFFFF)
        deco.background = drawable
        val hold = MORPH_EVERY_MS
        val m = MORPH_MS
        val total = (2 * (hold + m)).toFloat()
        val ease = PathInterpolator(0.4f, 0f, 0.2f, 1f)
        val k0 = Keyframe.ofFloat(0f, 0f)
        val k1 = Keyframe.ofFloat(hold / total, 0f)
        val k2 = Keyframe.ofFloat((hold + m) / total, 1f).apply { interpolator = ease }
        val k3 = Keyframe.ofFloat((2 * hold + m) / total, 1f)
        val k4 = Keyframe.ofFloat(1f, 0f).apply { interpolator = ease }
        val a = ObjectAnimator.ofPropertyValuesHolder(
            drawable,
            PropertyValuesHolder.ofKeyframe(MorphDeco.PROGRESS, k0, k1, k2, k3, k4)
        )
        a.duration = total.toLong()
        a.interpolator = LinearInterpolator()
        a.repeatCount = ObjectAnimator.INFINITE
        a.startDelay = phase
        a.start()
        out.add(a)
    }
    private fun addShine(inner: FrameLayout, phase: Long, out: MutableList<ObjectAnimator>) {
        val d = inner.resources.displayMetrics.density
        val shineW = (90 * d).toInt()
        val shineH = if (inner.height > 0) inner.height else (184 * d).toInt()
        val shine = View(inner.context)
        shine.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF)
        )
        shine.layoutParams = FrameLayout.LayoutParams(shineW, shineH)
        shine.rotation = 18f
        shine.scaleY = 2.2f
        shine.translationX = -400f * d
        shine.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        inner.addView(shine)
        val w = if (inner.width > 0) inner.width.toFloat() else inner.resources.displayMetrics.widthPixels / 2f
        val pad = 200f * d
        val k0 = Keyframe.ofFloat(0f, -pad)
        val k1 = Keyframe.ofFloat(0.32f, w + pad).apply { interpolator = AccelerateDecelerateInterpolator() }
        val k2 = Keyframe.ofFloat(1f, w + pad)
        val a = ObjectAnimator.ofPropertyValuesHolder(shine, PropertyValuesHolder.ofKeyframe("translationX", k0, k1, k2))
        a.duration = 5000
        a.interpolator = LinearInterpolator()
        a.repeatCount = ObjectAnimator.INFINITE
        a.startDelay = 1200L + phase
        a.start()
        out.add(a)
    }
    private fun statCard(card: ViewGroup, out: MutableList<ObjectAnimator>, clock: Boolean) {
        if (clock) {
            card.findViewById<View>(R.id.clockMinHand)?.let { spin(it, 3000, out) }
            card.findViewById<View>(R.id.clockHourHand)?.let { spin(it, 36000, out) }
            return
        }
        val ll = card.getChildAt(0) as? LinearLayout ?: return
        val icon = ll.getChildAt(0) ?: return
        pulse(icon, 1f, 1.18f, 1500, 400L, out)
    }
    private fun spin(v: View, ms: Long, out: MutableList<ObjectAnimator>) {
        val a = ObjectAnimator.ofFloat(v, "rotation", 0f, 360f)
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.RESTART
        a.interpolator = LinearInterpolator()
        a.start()
        out.add(a)
    }
    private fun loop(
        v: View, prop: String, from: Float, to: Float, ms: Long, delay: Long,
        out: MutableList<ObjectAnimator>
    ) {
        val a = ObjectAnimator.ofFloat(v, prop, from, to)
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        if (from == -to && delay == 0L) {
            a.start()
            a.currentPlayTime = ms / 2
        } else {
            a.startDelay = delay
            a.start()
        }
        out.add(a)
    }
    private fun pulse(
        v: View, from: Float, to: Float, ms: Long, delay: Long,
        out: MutableList<ObjectAnimator>
    ) {
        val a = ObjectAnimator.ofPropertyValuesHolder(
            v,
            PropertyValuesHolder.ofFloat("scaleX", from, to),
            PropertyValuesHolder.ofFloat("scaleY", from, to)
        )
        a.duration = ms
        a.startDelay = delay
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        out.add(a)
    }
}
