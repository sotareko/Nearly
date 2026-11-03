package com.melnikgames.rave
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.TranslateAnimation
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextSwitcher
import android.widget.TextView
class RollText(
    context: Context,
    private val sizeSp: Float,
    private var color: Int
) : LinearLayout(context) {
    private var cur = ""
    private var sig = ""
    var text: String
        get() = cur
        set(v) = render(v)
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
    }
    fun setTextColor(c: Int) {
        if (c == color) return
        color = c
        tint(this, c)
    }
    private fun tint(v: View, c: Int) {
        if (v is TextView) v.setTextColor(c)
        else if (v is ViewGroup) for (i in 0 until v.childCount) tint(v.getChildAt(i), c)
    }
    private fun slide(fromY: Float, toY: Float, fromA: Float, toA: Float): Animation =
        AnimationSet(true).apply {
            addAnimation(
                TranslateAnimation(
                    Animation.RELATIVE_TO_SELF, 0f, Animation.RELATIVE_TO_SELF, 0f,
                    Animation.RELATIVE_TO_SELF, fromY, Animation.RELATIVE_TO_SELF, toY
                )
            )
            addAnimation(AlphaAnimation(fromA, toA))
            duration = 260L
            interpolator = DecelerateInterpolator()
        }
    private fun styled(tv: TextView): TextView = tv.apply {
        textSize = sizeSp
        setTextColor(color)
        setTypeface(typeface, Typeface.BOLD)
    }
    private fun newDigit(ch: String): TextSwitcher {
        val sw = TextSwitcher(context)
        sw.setFactory {
            styled(TextView(context)).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            }
        }
        sw.inAnimation = slide(-1f, 0f, 0f, 1f)
        sw.outAnimation = slide(0f, 1f, 1f, 0f)
        sw.setCurrentText(ch)
        sw.tag = ch
        return sw
    }
    private fun newGroup(digits: String): LinearLayout {
        val g = LinearLayout(context)
        g.orientation = HORIZONTAL
        for (ch in digits) {
            g.addView(newDigit(ch.toString()), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        return g
    }
    private fun split(v: String): List<Pair<Boolean, String>> {
        val res = ArrayList<Pair<Boolean, String>>()
        var i = 0
        while (i < v.length) {
            val d = v[i].isDigit()
            var j = i
            while (j < v.length && v[j].isDigit() == d) j++
            res.add(Pair(d, v.substring(i, j)))
            i = j
        }
        return res
    }
    private fun render(v: String) {
        if (v == cur) return
        val runs = split(v)
        val s = runs.joinToString("") { if (it.first) "D" else "T" }
        if (s != sig) {
            removeAllViews()
            for ((d, str) in runs) {
                if (d) addView(newGroup(str), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                else addView(
                    styled(TextView(context)).apply { text = str },
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                )
            }
            sig = s
            cur = v
            return
        }
        for (i in runs.indices) {
            val (d, str) = runs[i]
            val child = getChildAt(i)
            if (!d) {
                val tv = child as TextView
                if (tv.text.toString() != str) tv.text = str
                continue
            }
            val g = child as LinearLayout
            val diff = str.length - g.childCount
            if (diff > 0) {
                for (k in 0 until diff) {
                    g.addView(newDigit(str[k].toString()), k,
                        LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                }
            } else if (diff < 0) {
                g.removeViews(0, -diff)
            }
            for (j in str.indices) {
                if (diff > 0 && j < diff) continue
                val sw = g.getChildAt(j) as TextSwitcher
                val ch = str[j].toString()
                if (sw.tag != ch) {
                    sw.setText(ch)
                    sw.tag = ch
                }
            }
        }
        cur = v
    }
}
