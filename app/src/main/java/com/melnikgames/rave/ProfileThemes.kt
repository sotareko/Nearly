package com.melnikgames.rave

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

/**
 * Переключатели тем в профиле. После переключения экран пересоздаётся:
 * эффекты темы включаются или убираются целиком. Главный экран обновляется сам.
 */
internal object ProfileThemes {
    fun bind(act: Activity, bar: LinearLayout) {
        bar.removeAllViews()
        bar.visibility = View.VISIBLE
        addRow(act, bar, "❄️ Новый год", NewYearTheme.isOn(act), 0xFF38BDF8.toInt(), true) { on ->
            if (on) HalloweenTheme.setOn(act, false)
            NewYearTheme.setOn(act, on)
            act.recreate()
        }
        addRow(act, bar, "🎃 Хеллоуин", HalloweenTheme.isOn(act), 0xFFFF8F00.toInt(), false) { on ->
            if (on) HalloweenTheme.clearNewYear(act)
            HalloweenTheme.setOn(act, on)
            act.recreate()
        }
    }

    private fun addRow(
        act: Activity,
        bar: LinearLayout,
        label: String,
        initial: Boolean,
        trackOn: Int,
        first: Boolean,
        onChange: (Boolean) -> Unit
    ) {
        val d = act.resources.displayMetrics.density
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        fun tint(on: Int, off: Int) = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off)
        )
        val sw = SwitchCompat(act)
        sw.isChecked = initial
        sw.thumbTintList = tint(Color.WHITE, 0xFFB9AEDC.toInt())
        sw.trackTintList = tint(trackOn, 0x33FFFFFF)
        val tv = TextView(act)
        tv.text = label
        tv.setTextColor(ContextCompat.getColor(act, R.color.nm_text))
        tv.textSize = 13f
        tv.maxLines = 1
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = ContextCompat.getDrawable(act, R.drawable.nm_pill_dark)
        row.setPadding((12f * d).toInt(), (8f * d).toInt(), (6f * d).toInt(), (8f * d).toInt())
        row.addView(tv, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginEnd = (6f * d).toInt() })
        row.addView(sw, LinearLayout.LayoutParams(wrap, wrap))
        row.setOnClickListener { sw.toggle() }
        bar.addView(
            row,
            LinearLayout.LayoutParams(0, wrap, 1f).apply { if (!first) marginStart = (8f * d).toInt() }
        )
        sw.setOnCheckedChangeListener { _, on -> onChange(on) }
    }
}
