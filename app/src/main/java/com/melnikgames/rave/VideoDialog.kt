package com.melnikgames.rave

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.io.File

/** Удержали видео в списке. Облачное можно удалить с устройства, своё только убрать из списка. */
object VideoDialog {
    fun show(a: Activity, v: VideoInfo, remove: () -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        val d = a.resources.displayMetrics.density
        fun px(x: Int) = (x * d).toInt()
        fun color(id: Int) = ContextCompat.getColor(a, id)
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        fun text(s: String, sp: Float, c: Int) = TextView(a).apply {
            this.text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(c)
        }

        val dlg = Dialog(a)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(NearlyDialog.BG_COLOR)
                cornerRadius = 20 * d
            }
            setPadding(0, px(20), 0, px(8))
        }

        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(20), 0, px(20), 0)
        }
        val thumb = ImageView(a).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(color(R.color.nm_surface2))
                cornerRadius = 10 * d
            }
            clipToOutline = true
        }
        Thumbs.load(a, v.uri, thumb)
        head.addView(thumb, LinearLayout.LayoutParams(px(96), px(56)))
        val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        info.addView(text(v.name, 15f, color(R.color.nm_text)).apply {
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        info.addView(text(Util.formatTime(v.durationMs) + " · " + Util.formatSize(v.size), 13f, color(R.color.nm_text_dim)))
        head.addView(info, LinearLayout.LayoutParams(0, wrap, 1f).also { it.leftMargin = px(14) })
        root.addView(head, LinearLayout.LayoutParams(match, wrap))

        val note = if (v.cloud) "Скачано из облака. После удаления придётся качать заново."
        else "Это твой файл: из списка уберётся, на телефоне останется."
        root.addView(text(note, 13f, color(R.color.nm_text_dim)).apply {
            setPadding(px(20), px(14), px(20), px(14))
        })
        root.addView(View(a).apply { setBackgroundColor(color(R.color.nm_stroke)) }, LinearLayout.LayoutParams(match, 1))

        val ripple = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        fun action(label: String, right: String, c: Int, onClick: () -> Unit) {
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = px(52)
                setPadding(px(20), 0, px(20), 0)
                setBackgroundResource(ripple.resourceId)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dlg.dismiss()
                    onClick()
                }
            }
            row.addView(text(label, 16f, c), LinearLayout.LayoutParams(0, wrap, 1f))
            if (right.isNotEmpty()) row.addView(text(right, 13f, color(R.color.nm_text_dim)))
            root.addView(row, LinearLayout.LayoutParams(match, wrap))
        }

        if (v.cloud) {
            val file = Uri.parse(v.uri).path?.let { File(it) }
            val size = Util.formatSize(if (file != null && file.exists()) file.length() else v.size)
            action("Удалить с устройства", size, color(R.color.nm_danger)) {
                remove()
                Toast.makeText(a, "Удалено с телефона", Toast.LENGTH_SHORT).show()
            }
        } else {
            action("Убрать из списка", "", color(R.color.nm_danger), remove)
        }
        action("Отмена", "", color(R.color.nm_text)) {}

        dlg.setContentView(root)
        dlg.window?.let {
            it.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            it.setLayout(NearlyDialog.dialogWidthPx(a), wrap)
            it.setGravity(Gravity.CENTER)
        }
        dlg.show()
    }
}
