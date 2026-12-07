package com.melnikgames.rave

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Замена MaterialAlertDialogBuilder в тёмном стиле приложения (как окна обоев и цвета пузырей в комнате).
 * Те же названия методов, поэтому в старом коде меняется только имя класса.
 */
class NearlyBuilder(private val a: Activity) {
    private var title = ""
    private var message: CharSequence? = null
    private var content: View? = null
    private var items: Array<String>? = null
    private var itemClick: DialogInterface.OnClickListener? = null
    private var cancelable = true

    private class Btn(val label: String, val l: DialogInterface.OnClickListener?, val keep: Boolean)

    private class CappedScroll(a: Activity, val maxH: Int) : ScrollView(a) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(
                widthMeasureSpec,
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
            )
        }
    }

    private var pos: Btn? = null
    private var neg: Btn? = null
    private var neu: Btn? = null

    fun setTitle(t: CharSequence): NearlyBuilder {
        title = t.toString()
        return this
    }

    fun setMessage(m: CharSequence): NearlyBuilder {
        message = m
        return this
    }

    fun setView(v: View): NearlyBuilder {
        content = v
        return this
    }

    fun setItems(arr: Array<String>, l: DialogInterface.OnClickListener): NearlyBuilder {
        items = arr
        itemClick = l
        return this
    }

    fun setCancelable(c: Boolean): NearlyBuilder {
        cancelable = c
        return this
    }

    fun setPositiveButton(label: CharSequence, l: DialogInterface.OnClickListener?): NearlyBuilder {
        pos = Btn(label.toString(), l, false)
        return this
    }

    fun setNegativeButton(label: CharSequence, l: DialogInterface.OnClickListener?): NearlyBuilder {
        neg = Btn(label.toString(), l, false)
        return this
    }

    fun setNeutralButton(label: CharSequence, l: DialogInterface.OnClickListener?): NearlyBuilder {
        neu = Btn(label.toString(), l, false)
        return this
    }

    /** Кнопка, после которой окно не закрывается само (проверка ввода). */
    fun setPositiveKeepOpen(label: CharSequence, l: DialogInterface.OnClickListener): NearlyBuilder {
        pos = Btn(label.toString(), l, true)
        return this
    }

    fun show(): Dialog {
        val d = a.resources.displayMetrics.density
        val ref = arrayOfNulls<Dialog>(1)
        var body: View? = null
        val its = items
        if (its != null) {
            val box = LinearLayout(a)
            box.orientation = LinearLayout.VERTICAL
            val tv0 = TypedValue()
            a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv0, true)
            for ((i, label) in its.withIndex()) {
                val tv = TextView(a)
                tv.text = label
                tv.setTextColor(ContextCompat.getColor(a, R.color.nm_text))
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                tv.gravity = Gravity.CENTER_VERTICAL
                tv.minHeight = (52 * d).toInt()
                tv.setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
                if (tv0.resourceId != 0) tv.setBackgroundResource(tv0.resourceId)
                tv.isClickable = true
                tv.isFocusable = true
                tv.setOnClickListener {
                    ref[0]?.dismiss()
                    itemClick?.onClick(ref[0], i)
                }
                box.addView(
                    tv,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
            }
            val sc = CappedScroll(a, (a.resources.displayMetrics.heightPixels * 0.5f).toInt())
            sc.isVerticalScrollBarEnabled = false
            sc.addView(box)
            body = sc
        } else {
            val raw = content
            if (raw != null) {
                var inner: View = raw
                if (raw is ScrollView && raw.childCount == 1) {
                    inner = raw.getChildAt(0)
                    raw.removeView(inner)
                }
                inner.setPadding(0, inner.paddingTop, 0, inner.paddingBottom)
                val sc = CappedScroll(a, (a.resources.displayMetrics.heightPixels * 0.55f).toInt())
                sc.isVerticalScrollBarEnabled = false
                sc.addView(inner)
                body = sc
            }
        }
        val actions = ArrayList<NearlyDialog.Action>()
        for (bt in listOf(neu, neg, pos)) {
            if (bt == null) continue
            val l = bt.l
            actions.add(
                NearlyDialog.Action(bt.label, { l?.onClick(ref[0], DialogInterface.BUTTON_POSITIVE) }, bt.keep)
            )
        }
        if (actions.isEmpty()) actions.add(NearlyDialog.Action("Закрыть"))
        val dlg = NearlyDialog.show(a, title, message, body, actions)
        ref[0] = dlg
        dlg.setCancelable(cancelable)
        return dlg
    }
}
