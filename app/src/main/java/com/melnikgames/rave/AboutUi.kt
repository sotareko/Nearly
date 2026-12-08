package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth

/** Описание профиля: обычный текст без карточек и украшений. */
object AboutUi {
    private const val MAX = 160

    fun view(c: Context, align: Int): TextView {
        val tv = TextView(c)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        tv.setTextColor(ContextCompat.getColor(c, R.color.nm_text))
        tv.setLineSpacing(0f, 1.15f)
        tv.gravity = align
        tv.visibility = View.GONE
        return tv
    }

    fun show(tv: TextView, text: String) {
        tv.text = text.take(MAX)
        tv.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    fun under(name: TextView): TextView {
        val parent = name.parent as ViewGroup
        val d = name.resources.displayMetrics.density
        val tv = view(name.context, Gravity.CENTER_HORIZONTAL)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = (8 * d).toInt()
        lp.leftMargin = (16 * d).toInt()
        lp.rightMargin = (16 * d).toInt()
        parent.addView(tv, parent.indexOfChild(name) + 1, lp)
        return tv
    }

    fun bindMine(a: Activity, name: TextView) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val ref = Fb.db.getReference("profiles").child(uid).child("about")
        val tv = under(name)
        var current = ""
        fun render() {
            tv.text = if (current.isEmpty()) "Добавить описание" else current
            tv.setTextColor(
                ContextCompat.getColor(a, if (current.isEmpty()) R.color.nm_text_dim else R.color.nm_text)
            )
            tv.visibility = View.VISIBLE
        }
        ref.get().addOnCompleteListener { t ->
            if (a.isDestroyed) return@addOnCompleteListener
            if (t.isSuccessful) current = (t.result?.value as? String) ?: ""
            render()
            tv.setOnClickListener {
                edit(a, current) { value ->
                    ref.setValue(value.ifEmpty { null }).addOnCompleteListener { r ->
                        if (!a.isDestroyed) {
                            if (r.isSuccessful) {
                                current = value
                                Profiles.invalidate(uid)
                                render()
                            } else {
                                android.widget.Toast.makeText(
                                    a, "Не удалось сохранить описание", android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun edit(a: Activity, old: String, save: (String) -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        val et = EditText(a)
        et.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(MAX))
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        et.maxLines = 5
        et.setText(old)
        et.setSelection(et.text.length)
        et.hint = "О себе"
        et.setTextColor(ContextCompat.getColor(a, R.color.nm_text))
        et.setHintTextColor(ContextCompat.getColor(a, R.color.nm_text_dim))
        var dlg: android.app.Dialog? = null
        dlg = NearlyDialog.show(
            a, "Описание", null, et,
            listOf(
                NearlyDialog.Action("Отмена"),
                NearlyDialog.Action("Сохранить", true) {
                    val value = et.text.toString().trim().replace(Regex("\n{3,}"), "\n\n")
                    val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.hideSoftInputFromWindow(et.windowToken, 0)
                    dlg?.dismiss()
                    if (value != old) save(value)
                }
            )
        )
        dlg?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        et.requestFocus()
    }
}
