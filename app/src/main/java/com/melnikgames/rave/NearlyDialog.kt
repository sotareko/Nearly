package com.melnikgames.rave
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
object NearlyDialog {
    val BG_COLOR = 0xFF16191C.toInt()
    class Action(val label: String, val onClick: (() -> Unit)? = null, val keepOpen: Boolean = false)
    fun dialogWidthPx(a: Activity): Int {
        val dm = a.resources.displayMetrics
        return minOf(dm.widthPixels * 0.84f, 560f * dm.density).toInt()
    }
    fun contentWidthPx(a: Activity): Int =
        dialogWidthPx(a) - (48 * a.resources.displayMetrics.density).toInt()
    private fun rippleRes(a: Activity, attr: Int): Int {
        val tv = TypedValue()
        a.theme.resolveAttribute(attr, tv, true)
        return tv.resourceId
    }
    fun show(
        a: Activity,
        title: String,
        body: CharSequence?,
        content: View?,
        actions: List<Action>
    ): Dialog {
        val d = a.resources.displayMetrics.density
        val dlg = Dialog(a)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(BG_COLOR)
        bg.cornerRadius = 20 * d
        root.background = bg
        root.setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (12 * d).toInt())
        val t = TextView(a)
        t.text = title
        t.setTextColor(0xFFECEAE4.toInt())
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        t.setTypeface(t.typeface, Typeface.BOLD)
        root.addView(
            t,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        if (!body.isNullOrEmpty()) {
            val bt = TextView(a)
            bt.text = body
            bt.setTextColor(ContextCompat.getColor(a, R.color.nm_text_dim))
            bt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = (16 * d).toInt()
            root.addView(bt, lp)
        }
        if (content != null) {
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = (12 * d).toInt()
            root.addView(content, lp)
        }
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        val btnBg = rippleRes(a, android.R.attr.selectableItemBackground)
        for (act in actions) {
            val b = TextView(a)
            b.text = act.label
            b.setTextColor(ContextCompat.getColor(a, R.color.nm_accent))
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            b.setTypeface(b.typeface, Typeface.BOLD)
            b.gravity = Gravity.CENTER
            b.minHeight = (48 * d).toInt()
            b.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            if (btnBg != 0) b.setBackgroundResource(btnBg)
            b.isClickable = true
            b.isFocusable = true
            b.setOnClickListener {
                if (!act.keepOpen) dlg.dismiss()
                act.onClick?.invoke()
            }
            row.addView(
                b,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val rlp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        rlp.topMargin = (16 * d).toInt()
        root.addView(row, rlp)
        dlg.setContentView(root)
        val w = dlg.window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(dialogWidthPx(a), ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
        }
        dlg.show()
        return dlg
    }
    fun list(
        a: Activity,
        title: String,
        body: CharSequence?,
        items: List<Pair<String, () -> Unit>>
    ): Dialog {
        val d = a.resources.displayMetrics.density
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        val itemBg = rippleRes(a, android.R.attr.selectableItemBackground)
        var dlg: Dialog? = null
        for (it in items) {
            val label = it.first
            val act = it.second
            val tv = TextView(a)
            tv.text = label
            tv.setTextColor(Color.WHITE)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            tv.gravity = Gravity.CENTER_VERTICAL
            tv.minHeight = (52 * d).toInt()
            tv.setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            if (itemBg != 0) tv.setBackgroundResource(itemBg)
            tv.isClickable = true
            tv.isFocusable = true
            tv.setOnClickListener {
                dlg?.dismiss()
                act()
            }
            box.addView(
                tv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val shown = show(a, title, body, box, listOf(Action("Отмена")))
        dlg = shown
        return shown
    }
}
