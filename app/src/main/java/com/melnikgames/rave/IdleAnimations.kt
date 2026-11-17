package com.melnikgames.rave

import android.animation.ObjectAnimator
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.melnikgames.rave.databinding.ActivityMainBinding

object IdleAnimations {
    fun start(b: ActivityMainBinding): List<ObjectAnimator> {
        val out = ArrayList<ObjectAnimator>()
        unclip(b.tutorialCard)
        b.cardStatTime.findViewById<View>(R.id.clockMinHand)?.let { spin(it, 6000, out) }
        b.cardStatTime.findViewById<View>(R.id.clockHourHand)?.let { spin(it, 72000, out) }
        if (!Store(b.root.context).tutorialSeen()) pulse(b.tutorialCard, 1f, 1.06f, 1200, out)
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

    private fun spin(v: View, ms: Long, out: MutableList<ObjectAnimator>) {
        val a = ObjectAnimator.ofFloat(v, "rotation", 0f, 360f)
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.RESTART
        a.interpolator = LinearInterpolator()
        a.start()
        out.add(a)
    }

    private fun pulse(v: View, from: Float, to: Float, ms: Long, out: MutableList<ObjectAnimator>) {
        val a = ObjectAnimator.ofPropertyValuesHolder(
            v,
            android.animation.PropertyValuesHolder.ofFloat("scaleX", from, to),
            android.animation.PropertyValuesHolder.ofFloat("scaleY", from, to)
        )
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        out.add(a)
    }
}
