package com.melnikgames.rave

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Нижняя панель со стикерами пользователя (те же, что в комнатах). */
object DmStickers {
    private class VH(val iv: ImageView) : RecyclerView.ViewHolder(iv)

    fun show(a: Activity, uid: String, onPick: (String) -> Unit) {
        if (a.isFinishing || a.isDestroyed || uid.isEmpty()) return
        val d = a.resources.displayMetrics.density
        fun px(x: Int) = (x * d).toInt()
        val dlg = Dialog(a)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(NearlyDialog.BG_COLOR)
                cornerRadii = floatArrayOf(20 * d, 20 * d, 20 * d, 20 * d, 0f, 0f, 0f, 0f)
            }
            setPadding(px(12), px(16), px(12), px(12))
        }
        root.addView(TextView(a).apply {
            text = "Стикеры"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ContextCompat.getColor(a, R.color.nm_text))
            setPadding(px(6), 0, 0, px(10))
        })
        val empty = TextView(a).apply {
            text = "Стикеров пока нет. Добавь их в комнате: звёздочка под стикером или панель стикеров."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ContextCompat.getColor(a, R.color.nm_text_dim))
            setPadding(px(6), px(8), px(6), px(16))
            visibility = android.view.View.GONE
        }
        root.addView(empty)
        var items: List<Stickers.Item> = emptyList()
        val adapter = object : RecyclerView.Adapter<VH>() {
            override fun getItemCount() = items.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
                val iv = ImageView(a)
                iv.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(84))
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                iv.setPadding(px(6), px(6), px(6), px(6))
                return VH(iv)
            }

            override fun onBindViewHolder(h: VH, position: Int) {
                val item = items[position]
                val url = Stickers.posterOf(item.url)
                h.iv.setImageDrawable(null)
                h.iv.tag = url
                Stickers.load(url) { bmp -> if (bmp != null && h.iv.tag == url) h.iv.setImageBitmap(bmp) }
                h.iv.setOnClickListener {
                    dlg.dismiss()
                    onPick(item.url)
                }
            }
        }
        val rv = RecyclerView(a)
        rv.layoutManager = GridLayoutManager(a, 4)
        rv.adapter = adapter
        root.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(300)))
        val unlisten = Stickers.listen(uid) { list ->
            items = list
            empty.visibility = if (list.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            rv.visibility = if (list.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
            adapter.notifyDataSetChanged()
        }
        dlg.setOnDismissListener { unlisten() }
        dlg.setContentView(root)
        dlg.window?.let {
            it.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            it.setGravity(Gravity.BOTTOM)
        }
        dlg.show()
    }
}
