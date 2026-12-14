package com.melnikgames.rave

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.Selection
import android.text.Spannable
import android.text.method.PasswordTransformationMethod
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast

/**
 * Своё меню выделения текста: тёмная плашка, иконка сверху, подпись снизу.
 * TextView (выделяемые): Копировать, Выбрать все, Поделиться.
 * EditText: Вырезать, Копировать, Вставить, Выбрать все.
 * Поля пароля не трогаем.
 */
object SelectionMenu {
    private const val BG = 0xFF2E2E2E.toInt()
    private const val ICON_COPY = 0
    private const val ICON_ALL = 1
    private const val ICON_SHARE = 2
    private const val ICON_CUT = 3
    private const val ICON_PASTE = 4

    /** Для Activity: сканирует её окно сама. */
    fun attach(activity: Activity) {
        Handler(Looper.getMainLooper()).post {
            if (activity.isFinishing || activity.isDestroyed) return@post
            attachTo(activity.window.decorView)
        }
    }

    /** Для отдельных окон (диалоги): SelectionMenu.attachTo(dialog.window!!.decorView) */
    fun attachTo(root: View) {
        scan(root)
        root.viewTreeObserver.addOnGlobalLayoutListener { scan(root) }
    }

    private fun scan(v: View) {
        if (v is TextView && v.customSelectionActionModeCallback !is Cb) {
            val pass = v.transformationMethod is PasswordTransformationMethod
            if (!pass && (v is EditText || v.isTextSelectable)) {
                v.customSelectionActionModeCallback = Cb(v, v is EditText)
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) scan(v.getChildAt(i))
        }
    }

    private class Cb(private val tv: TextView, private val editable: Boolean) : ActionMode.Callback2() {
        private var popup: PopupWindow? = null
        private var actionMode: ActionMode? = null

        private fun d(v: Int) = (v * tv.resources.displayMetrics.density).toInt()

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            actionMode = mode
            menu.clear()
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.clear()
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean = false

        override fun onDestroyActionMode(mode: ActionMode) {
            popup?.dismiss()
            popup = null
            actionMode = null
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            val r = selRect()
            outRect.set(r)
            tv.post { place(r) }
        }

        private fun selRect(): Rect {
            val l = tv.layout ?: return Rect()
            val s = minOf(tv.selectionStart, tv.selectionEnd).coerceAtLeast(0)
            val e = maxOf(tv.selectionStart, tv.selectionEnd).coerceAtLeast(0)
            val l1 = l.getLineForOffset(s)
            val l2 = l.getLineForOffset(e)
            val left: Float
            val right: Float
            if (l1 == l2) {
                left = l.getPrimaryHorizontal(s)
                right = l.getPrimaryHorizontal(e)
            } else {
                left = 0f
                right = l.width.toFloat()
            }
            val ox = tv.totalPaddingLeft - tv.scrollX
            val oy = tv.totalPaddingTop - tv.scrollY
            return Rect(
                (left + ox).toInt(), l.getLineTop(l1) + oy,
                (right + ox).toInt(), l.getLineBottom(l2) + oy
            )
        }

        private fun place(r: Rect) {
            if (actionMode == null) return
            val vis = Rect()
            if (!tv.getGlobalVisibleRect(vis)) {
                popup?.dismiss()
                return
            }
            val pw = popup ?: build().also { popup = it }
            val content = pw.contentView
            content.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val w = content.measuredWidth
            val h = content.measuredHeight
            val loc = IntArray(2)
            tv.getLocationOnScreen(loc)
            val frame = Rect()
            tv.getWindowVisibleDisplayFrame(frame)
            val selTop = loc[1] + r.top
            val selBottom = loc[1] + r.bottom
            val cx = loc[0] + (r.left + r.right) / 2
            var y = selTop - h - d(10)
            if (y < frame.top + d(8)) y = selBottom + d(36)
            y = y.coerceAtMost(frame.bottom - h - d(8))
            val x = (cx - w / 2).coerceIn(frame.left + d(8), maxOf(frame.left + d(8), frame.right - w - d(8)))
            if (pw.isShowing) pw.update(x, y, -1, -1)
            else pw.showAtLocation(tv, Gravity.NO_GRAVITY, x, y)
        }

        private fun hasClip(): Boolean {
            val cm = tv.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            return cm.hasPrimaryClip()
        }

        private fun build(): PopupWindow {
            val ctx = tv.context
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(d(4), d(4), d(4), d(4))
                background = GradientDrawable().apply {
                    setColor(BG)
                    cornerRadius = d(22).toFloat()
                }
            }
            if (editable) {
                row.addView(button(ctx, ICON_CUT, "Вырезать") { cut() })
                row.addView(button(ctx, ICON_COPY, "Копировать") { copy() })
                if (hasClip()) row.addView(button(ctx, ICON_PASTE, "Вставить") { paste() })
                row.addView(button(ctx, ICON_ALL, "Выбрать все") { selectAll() })
            } else {
                row.addView(button(ctx, ICON_COPY, "Копировать") { copy() })
                row.addView(button(ctx, ICON_ALL, "Выбрать все") { selectAll() })
                row.addView(button(ctx, ICON_SHARE, "Поделиться") { share() })
            }
            return PopupWindow(
                row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false
            ).apply {
                isClippingEnabled = true
                elevation = d(8).toFloat()
            }
        }

        private fun button(ctx: Context, kind: Int, label: String, onClick: () -> Unit): View {
            val b = LinearLayout(ctx)
            b.orientation = LinearLayout.VERTICAL
            b.gravity = Gravity.CENTER_HORIZONTAL
            b.setPadding(d(8), d(8), d(8), d(8))
            b.addView(IconView(ctx, kind), LinearLayout.LayoutParams(d(24), d(24)))
            val t = TextView(ctx)
            t.text = label
            t.setTextColor(Color.WHITE)
            t.textSize = 11f
            t.maxLines = 1
            t.setPadding(0, d(4), 0, 0)
            b.addView(t)
            val a = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
            b.foreground = a.getDrawable(0)
            a.recycle()
            b.isClickable = true
            b.setOnClickListener { onClick() }
            return b
        }

        private fun selStart() = minOf(tv.selectionStart, tv.selectionEnd).coerceAtLeast(0)
        private fun selEnd() = maxOf(tv.selectionStart, tv.selectionEnd).coerceAtLeast(0)
        private fun selText(): String = tv.text.subSequence(selStart(), selEnd()).toString()

        private fun finishSelection() {
            (tv.text as? Spannable)?.let { Selection.setSelection(it, maxOf(tv.selectionEnd, 0)) }
            actionMode?.finish()
        }

        private fun putClip(t: String) {
            val cm = tv.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("text", t))
            if (Build.VERSION.SDK_INT < 33) {
                Toast.makeText(tv.context, "Скопировано", Toast.LENGTH_SHORT).show()
            }
        }

        private fun copy() {
            val t = selText()
            if (t.isNotEmpty()) putClip(t)
            finishSelection()
        }

        private fun cut() {
            val t = selText()
            if (t.isNotEmpty()) {
                putClip(t)
                (tv.text as? Editable)?.delete(selStart(), selEnd())
            }
            finishSelection()
        }

        private fun paste() {
            val cm = tv.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(tv.context) else null
            val ed = tv.text as? Editable
            if (text != null && ed != null) {
                val s = selStart()
                val e = selEnd()
                ed.replace(s, e, text)
                Selection.setSelection(ed, minOf(s + text.length, ed.length))
            }
            actionMode?.finish()
        }

        private fun selectAll() {
            (tv.text as? Spannable)?.let { Selection.setSelection(it, 0, it.length) }
            actionMode?.invalidateContentRect()
        }

        private fun share() {
            val t = selText()
            if (t.isNotEmpty()) {
                val i = Intent(Intent.ACTION_SEND)
                i.type = "text/plain"
                i.putExtra(Intent.EXTRA_TEXT, t)
                val c = Intent.createChooser(i, null)
                c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                tv.context.startActivity(c)
            }
            finishSelection()
        }
    }

    private class IconView(ctx: Context, private val kind: Int) : View(ctx) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = BG
        }

        override fun onDraw(c: Canvas) {
            val s = width / 24f
            c.scale(s, s)
            when (kind) {
                ICON_COPY -> {
                    c.drawRoundRect(RectF(9f, 3f, 21f, 15f), 2.5f, 2.5f, line)
                    val front = RectF(3f, 9f, 15f, 21f)
                    c.drawRoundRect(front, 2.5f, 2.5f, fill)
                    c.drawRoundRect(front, 2.5f, 2.5f, line)
                }
                ICON_ALL -> {
                    c.drawRoundRect(RectF(3f, 3f, 21f, 21f), 5f, 5f, line)
                    val p = Path()
                    p.moveTo(8f, 12.5f)
                    p.lineTo(11f, 15.5f)
                    p.lineTo(16f, 9f)
                    c.drawPath(p, line)
                }
                ICON_CUT -> {
                    c.drawCircle(6.5f, 18f, 2.8f, line)
                    c.drawCircle(17.5f, 18f, 2.8f, line)
                    c.drawLine(8.4f, 16f, 19f, 4f, line)
                    c.drawLine(15.6f, 16f, 5f, 4f, line)
                }
                ICON_PASTE -> {
                    c.drawRoundRect(RectF(5f, 4f, 19f, 21f), 2.5f, 2.5f, line)
                    val clip = RectF(8.5f, 2f, 15.5f, 6f)
                    c.drawRoundRect(clip, 1.5f, 1.5f, fill)
                    c.drawRoundRect(clip, 1.5f, 1.5f, line)
                    c.drawLine(12f, 10f, 12f, 17f, line)
                    c.drawLine(8.5f, 13.5f, 15.5f, 13.5f, line)
                }
                else -> {
                    c.drawCircle(18f, 5f, 2.8f, line)
                    c.drawCircle(6f, 12f, 2.8f, line)
                    c.drawCircle(18f, 19f, 2.8f, line)
                    c.drawLine(8.4f, 10.6f, 15.6f, 6.4f, line)
                    c.drawLine(8.4f, 13.4f, 15.6f, 17.6f, line)
                }
            }
        }
    }
}
