package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth

/** Описание профиля в отдельной панели. */
object AboutUi {
    private const val MAX = 160

    fun view(c: Context, align: Int): TextView {
        val d = c.resources.displayMetrics.density
        val tv = TextView(c)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        tv.setTextColor(ContextCompat.getColor(c, R.color.nm_text))
        tv.setLineSpacing(0f, 1.15f)
        tv.gravity = align
        val bg = GradientDrawable()
        bg.setColor(ContextCompat.getColor(c, R.color.nm_surface2))
        bg.cornerRadius = 16 * d
        tv.background = bg
        val p = (16 * d).toInt()
        tv.setPadding(p, (12 * d).toInt(), p, (14 * d).toInt())
        tv.visibility = View.GONE
        return tv
    }

    private fun fill(tv: TextView, text: String, empty: Boolean) {
        val s = SpannableString("О себе\n$text")
        val dim = ContextCompat.getColor(tv.context, R.color.nm_text_dim)
        s.setSpan(ForegroundColorSpan(dim), 0, 6, 0)
        s.setSpan(RelativeSizeSpan(0.85f), 0, 6, 0)
        if (empty) s.setSpan(ForegroundColorSpan(dim), 7, s.length, 0)
        tv.text = s
        tv.visibility = View.VISIBLE
    }

    fun show(tv: TextView, text: String) {
        if (text.isBlank()) tv.visibility = View.GONE else fill(tv, text.take(MAX), false)
    }

    /** Панель встаёт перед [anchor] (карточкой имени). */
    fun under(anchor: View): TextView {
        val parent = anchor.parent as ViewGroup
        val d = anchor.resources.displayMetrics.density
        val tv = view(anchor.context, android.view.Gravity.START)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = (16 * d).toInt()
        parent.addView(tv, parent.indexOfChild(anchor), lp)
        return tv
    }

    fun bindMine(a: Activity, anchor: View) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val ref = Fb.db.getReference("profiles").child(uid).child("about")
        val prefs = a.getSharedPreferences("about", Context.MODE_PRIVATE)
        val tv = under(anchor)
        var current = prefs.getString(uid, "") ?: ""
        var edited = false
        fun render() = fill(tv, if (current.isEmpty()) "Нажми, чтобы добавить" else current, current.isEmpty())
        fun keep(value: String) {
            current = value
            prefs.edit().putString(uid, value).apply()
            render()
        }
        render()
        ref.get().addOnSuccessListener { s ->
            if (!edited && !a.isDestroyed) keep((s.value as? String) ?: "")
        }
        tv.setOnClickListener {
            edit(a, current) { value ->
                edited = true
                val before = current
                keep(value)
                ref.setValue(value.ifEmpty { null }).addOnFailureListener {
                    if (!a.isDestroyed) {
                        keep(before)
                        android.widget.Toast.makeText(
                            a, "Не удалось сохранить описание", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                Profiles.invalidate(uid)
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
