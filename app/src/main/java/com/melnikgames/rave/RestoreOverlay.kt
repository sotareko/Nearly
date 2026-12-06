package com.melnikgames.rave

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

class RestoreOverlay(ctx: Context) : FrameLayout(ctx) {
    private val d = resources.displayMetrics.density
    private val bgColor = 0xFF0F1113.toInt()
    private val surface = 0xFF16191C.toInt()
    private val textColor = 0xFFECEAE4.toInt()
    private val dimColor = 0xFF959AA1.toInt()
    private val accent = 0xFF4CC2A1.toInt()
    private val markers = ArrayList<ImageView>()
    private val labels = ArrayList<TextView>()
    private val done = BooleanArray(3)
    private val names = arrayOf("Видео", "Позиция", "Чат")
    private fun dp(v: Int): Int = (v * d).toInt()
    init {
        isClickable = true
        isFocusable = true
        setBackgroundColor(bgColor)
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        addView(
            col,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        val spin = ProgressBar(ctx)
        spin.isIndeterminate = true
        spin.indeterminateTintList = ColorStateList.valueOf(accent)
        col.addView(spin, LinearLayout.LayoutParams(dp(36), dp(36)))
        val title = TextView(ctx)
        title.text = "Возвращаем в комнату"
        title.setTextColor(textColor)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.gravity = Gravity.CENTER
        val tlp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        tlp.topMargin = dp(20)
        col.addView(title, tlp)
        val card = LinearLayout(ctx)
        card.orientation = LinearLayout.VERTICAL
        val cardBg = GradientDrawable()
        cardBg.setColor(surface)
        cardBg.cornerRadius = 20f * d
        card.background = cardBg
        card.setPadding(dp(20), dp(10), dp(24), dp(10))
        val clp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        clp.topMargin = dp(24)
        col.addView(card, clp)
        for (i in 0..2) {
            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.minimumHeight = dp(38)
            val m = ImageView(ctx)
            m.scaleType = ImageView.ScaleType.CENTER_INSIDE
            row.addView(m, LinearLayout.LayoutParams(dp(20), dp(20)))
            val tv = TextView(ctx)
            tv.text = names[i]
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginStart = dp(12)
            row.addView(tv, lp)
            card.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            markers.add(m)
            labels.add(tv)
            styleRow(i, false)
        }
    }
    fun setStep(i: Int, ok: Boolean) {
        if (i < 0 || i > 2 || done[i] == ok) return
        done[i] = ok
        styleRow(i, true)
    }
    private fun styleRow(i: Int, animate: Boolean) {
        val ok = done[i]
        val m = markers[i]
        if (ok) {
            m.setImageResource(R.drawable.ic_check)
            m.setColorFilter(accent, PorterDuff.Mode.SRC_IN)
        } else {
            val dot = GradientDrawable()
            dot.shape = GradientDrawable.OVAL
            dot.setColor(0x66959AA1)
            dot.setSize(dp(6), dp(6))
            m.setImageDrawable(dot)
            m.clearColorFilter()
        }
        labels[i].setTextColor(if (ok) textColor else dimColor)
        if (animate && ok) {
            m.animate().cancel()
            m.alpha = 0f
            m.animate().alpha(1f).setDuration(180L).start()
        }
    }
    fun dismiss(onEnd: () -> Unit) {
        for (i in 0..2) setStep(i, true)
        animate().cancel()
        animate().setStartDelay(200L).alpha(0f).setDuration(220L)
            .withEndAction { onEnd() }
            .start()
    }
    override fun onDetachedFromWindow() {
        animate().cancel()
        super.onDetachedFromWindow()
    }
}
