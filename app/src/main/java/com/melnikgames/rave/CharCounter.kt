package com.melnikgames.rave

import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.textfield.TextInputLayout

object CharCounter {
    private const val WARN_COLOR = 0xFFFF6B6B.toInt()

    private fun label(left: Int): String = "Осталось символов: $left"

    private fun watch(edit: EditText, onChange: () -> Unit) {
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = onChange()
        })
        onChange()
    }

    // Для полей в TextInputLayout: счётчик показывается под полем.
    fun attach(layout: TextInputLayout, edit: EditText, max: Int) {
        watch(edit) {
            val left = (max - (edit.text?.length ?: 0)).coerceAtLeast(0)
            layout.isHelperTextEnabled = true
            layout.helperText = label(left)
        }
    }

    // Для обычных полей: счётчик показывается в переданном TextView.
    fun attach(edit: EditText, max: Int, tv: TextView, hideWhenEmpty: Boolean) {
        val base = tv.currentTextColor
        watch(edit) {
            val len = edit.text?.length ?: 0
            val left = (max - len).coerceAtLeast(0)
            tv.text = label(left)
            tv.setTextColor(if (left <= max / 10) WARN_COLOR else base)
            tv.visibility = if (hideWhenEmpty && len == 0) View.GONE else View.VISIBLE
        }
    }

    // Чат: добавляет строку счётчика над полем ввода.
    fun attachChat(edit: EditText, max: Int) {
        val row = edit.parent as? android.view.ViewGroup ?: return
        val col = row.parent as? LinearLayout ?: return
        if (col.orientation != LinearLayout.VERTICAL) return
        val d = edit.resources.displayMetrics.density
        val tv = TextView(edit.context).apply {
            textSize = 12f
            gravity = Gravity.END
            setTextColor(edit.currentHintTextColor)
            visibility = View.GONE
            setPadding((18 * d).toInt(), 0, (18 * d).toInt(), 0)
        }
        col.addView(tv, col.indexOfChild(row))
        attach(edit, max, tv, true)
    }
}
