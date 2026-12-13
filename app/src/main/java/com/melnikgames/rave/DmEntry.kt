package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/** С кем уже переписывались (только на этом телефоне). */
object DmRecents {
    private fun prefs(c: Context) = c.getSharedPreferences("nearly_dm", Context.MODE_PRIVATE)

    fun load(c: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            val arr = JSONArray(prefs(c).getString("recent", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Pair(o.optString("uid"), o.optString("name")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun add(c: Context, uid: String, name: String) {
        val arr = JSONArray()
        arr.put(JSONObject().put("uid", uid).put("name", name))
        for (p in load(c)) {
            if (p.first != uid && arr.length() < 20) arr.put(JSONObject().put("uid", p.first).put("name", p.second))
        }
        prefs(c).edit().putString("recent", arr.toString()).apply()
    }
}

object DmEntry {
    fun open(a: Activity) {
        val list = DmRecents.load(a)
        if (list.isEmpty()) {
            NearlyDialog.show(
                a, "Личные сообщения",
                "Пока пусто. В комнате нажми на сообщение человека и выбери «Написать лично».",
                null, listOf(NearlyDialog.Action("Ок"))
            )
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (p in list) {
            val name = if (p.second.isEmpty()) "Гость" else p.second
            items.add(Pair(name, { a.startActivity(DmActivity.intent(a, p.first, name)) }))
        }
        NearlyDialog.list(a, "Личные сообщения", null, items)
    }

    /** Кнопка «Написать лично» в чужом профиле. */
    fun installPeer(anchor: View, uid: String, name: () -> String) {
        val parent = anchor.parent as? ViewGroup ?: return
        val ctx = anchor.context
        val d = anchor.resources.displayMetrics.density
        val btn = TextView(ctx).apply {
            text = "Написать лично"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            setBackgroundResource(R.drawable.nm_btn_grad)
            setOnClickListener { ctx.startActivity(DmActivity.intent(ctx, uid, name().ifEmpty { "Гость" })) }
        }
        val lp = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt())
        lp.topMargin = (16 * d).toInt()
        parent.addView(btn, parent.indexOfChild(anchor), lp)
    }
    fun install(below: View) {
        val parent = below.parent as? ViewGroup ?: return
        val ctx = below.context
        val d = below.resources.displayMetrics.density
        val row = TextView(ctx).apply {
            text = "Личные сообщения"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ContextCompat.getColor(ctx, R.color.nm_text))
            setPadding((18 * d).toInt(), (16 * d).toInt(), (18 * d).toInt(), (16 * d).toInt())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(ctx, R.color.nm_surface))
                cornerRadius = 16 * d
            }
            setOnClickListener { (ctx as? Activity)?.let { open(it) } }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = (16 * d).toInt()
        parent.addView(row, parent.indexOfChild(below), lp)
    }
}
