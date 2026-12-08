package com.melnikgames.rave

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Окно выбора реакции в тёмном стиле приложения. Собирается из обычных View без разметки и без
 * Material-диалога, поэтому открывается сразу. Внизу раздел «Мои реакции» со своими картинками.
 */
object ReactionPicker {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private const val COLUMNS = 7
    private val RED = 0xFFFF5252.toInt()

    private class CappedScroll(a: Activity, val maxH: Int) : ScrollView(a) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(
                widthMeasureSpec,
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
            )
        }
    }

    private fun cellParams(cell: Int): GridLayout.LayoutParams {
        val lp = GridLayout.LayoutParams(
            GridLayout.spec(GridLayout.UNDEFINED, 1f),
            GridLayout.spec(GridLayout.UNDEFINED, 1f)
        )
        lp.width = 0
        lp.height = cell
        return lp
    }

    private fun shape(a: Activity, fill: Int, stroke: Int, radiusDp: Float): GradientDrawable {
        val d = a.resources.displayMetrics.density
        val g = GradientDrawable()
        g.setColor(fill)
        g.cornerRadius = radiusDp * d
        g.setStroke((1 * d).toInt().coerceAtLeast(1), stroke)
        return g
    }

    private fun pill(a: Activity, label: String, color: Int): TextView {
        val d = a.resources.displayMetrics.density
        val surface2 = ContextCompat.getColor(a, R.color.nm_surface2)
        val stroke = ContextCompat.getColor(a, R.color.nm_stroke)
        val t = TextView(a)
        t.text = label
        t.setTextColor(color)
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        t.setTypeface(t.typeface, Typeface.BOLD)
        t.gravity = Gravity.CENTER
        t.minHeight = (44 * d).toInt()
        t.maxLines = 1
        t.setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
        t.background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            shape(a, surface2, stroke, 14f),
            shape(a, surface2, stroke, 14f)
        )
        t.isClickable = true
        t.isFocusable = true
        return t
    }

    fun show(a: Activity, emojis: List<String>, onReact: (String) -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        val d = a.resources.displayMetrics.density
        fun dp(x: Int): Int = (x * d).toInt()
        val textColor = ContextCompat.getColor(a, R.color.nm_text)
        val dim = ContextCompat.getColor(a, R.color.nm_text_dim)
        val accent = ContextCompat.getColor(a, R.color.nm_accent)
        val accentSoft = ContextCompat.getColor(a, R.color.nm_accent_soft)
        val strokeColor = ContextCompat.getColor(a, R.color.nm_stroke)
        val cell = dp(44)
        val tvAttr = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tvAttr, true)
        val bgRes = tvAttr.resourceId

        val dlg = Dialog(a)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(NearlyDialog.BG_COLOR)
        bg.cornerRadius = 20 * d
        root.background = bg
        root.setPadding(dp(16), dp(22), dp(16), dp(10))

        val title = TextView(a)
        title.text = a.getString(R.string.reactions_title)
        title.setTextColor(0xFFECEAE4.toInt())
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.setPadding(dp(8), 0, dp(8), 0)
        root.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))

        val body = LinearLayout(a)
        body.orientation = LinearLayout.VERTICAL

        // обычные реакции
        val grid = GridLayout(a)
        grid.columnCount = COLUMNS
        for (e in emojis) {
            val tv = TextView(a)
            tv.text = e
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f)
            tv.gravity = Gravity.CENTER
            if (bgRes != 0) tv.setBackgroundResource(bgRes)
            tv.isClickable = true
            tv.isFocusable = true
            tv.setOnClickListener {
                dlg.dismiss()
                onReact(e)
            }
            grid.addView(tv, cellParams(cell))
        }
        val glp = LinearLayout.LayoutParams(MATCH, WRAP)
        glp.topMargin = dp(10)
        body.addView(grid, glp)

        // раздел «Мои реакции»
        val line = View(a)
        line.setBackgroundColor(strokeColor)
        val llp = LinearLayout.LayoutParams(MATCH, dp(1))
        llp.topMargin = dp(12)
        llp.leftMargin = dp(8)
        llp.rightMargin = dp(8)
        body.addView(line, llp)

        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val headTitle = TextView(a)
        headTitle.text = "Мои реакции"
        headTitle.setTextColor(textColor)
        headTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        headTitle.setTypeface(headTitle.typeface, Typeface.BOLD)
        head.addView(headTitle, LinearLayout.LayoutParams(0, WRAP, 1f))
        val countTv = TextView(a)
        countTv.setTextColor(dim)
        countTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        head.addView(countTv, LinearLayout.LayoutParams(WRAP, WRAP))
        val hlp = LinearLayout.LayoutParams(MATCH, WRAP)
        hlp.topMargin = dp(12)
        hlp.leftMargin = dp(8)
        hlp.rightMargin = dp(8)
        body.addView(head, hlp)

        val emptyTv = TextView(a)
        emptyTv.text = "Пока пусто. Добавь картинку из галереи, она станет реакцией."
        emptyTv.setTextColor(dim)
        emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        val elp = LinearLayout.LayoutParams(MATCH, WRAP)
        elp.topMargin = dp(8)
        elp.leftMargin = dp(8)
        elp.rightMargin = dp(8)
        elp.bottomMargin = dp(6)
        body.addView(emptyTv, elp)

        val customGrid = GridLayout(a)
        customGrid.columnCount = COLUMNS
        val clp0 = LinearLayout.LayoutParams(MATCH, WRAP)
        clp0.topMargin = dp(6)
        body.addView(customGrid, clp0)

        val hint = TextView(a)
        hint.text = "Нажми, чтобы отправить. Удерживай, чтобы выбрать."
        hint.setTextColor(dim)
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        val hintLp = LinearLayout.LayoutParams(MATCH, WRAP)
        hintLp.topMargin = dp(6)
        hintLp.leftMargin = dp(8)
        hintLp.rightMargin = dp(8)
        body.addView(hint, hintLp)

        val scroll = CappedScroll(a, (a.resources.displayMetrics.heightPixels * 0.5f).toInt())
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(body)
        val slp = LinearLayout.LayoutParams(MATCH, WRAP)
        slp.topMargin = dp(4)
        root.addView(scroll, slp)

        // кнопки
        val addBtn = pill(a, "Добавить новую", accent)
        val delBtn = pill(a, "Удалить выбранную", dim)
        val btnRow = LinearLayout(a)
        btnRow.orientation = LinearLayout.HORIZONTAL
        val b1 = LinearLayout.LayoutParams(0, WRAP, 1f)
        b1.rightMargin = dp(4)
        val b2 = LinearLayout.LayoutParams(0, WRAP, 1f)
        b2.leftMargin = dp(4)
        btnRow.addView(addBtn, b1)
        btnRow.addView(delBtn, b2)
        val brLp = LinearLayout.LayoutParams(MATCH, WRAP)
        brLp.topMargin = dp(12)
        brLp.leftMargin = dp(8)
        brLp.rightMargin = dp(8)
        root.addView(btnRow, brLp)

        val cancel = TextView(a)
        cancel.text = a.getString(R.string.cancel)
        cancel.setTextColor(accent)
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        cancel.setTypeface(cancel.typeface, Typeface.BOLD)
        cancel.gravity = Gravity.CENTER
        cancel.minHeight = dp(48)
        cancel.setPadding(dp(14), 0, dp(14), 0)
        val rippleAttr = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackground, rippleAttr, true)
        if (rippleAttr.resourceId != 0) cancel.setBackgroundResource(rippleAttr.resourceId)
        cancel.isClickable = true
        cancel.isFocusable = true
        cancel.setOnClickListener { dlg.dismiss() }
        val crow = LinearLayout(a)
        crow.orientation = LinearLayout.HORIZONTAL
        crow.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        crow.addView(cancel, LinearLayout.LayoutParams(WRAP, WRAP))
        val crLp = LinearLayout.LayoutParams(MATCH, WRAP)
        crLp.topMargin = dp(4)
        root.addView(crow, crLp)

        // список своих: нажатие отправляет, удержание выбирает, кнопка удаляет выбранную
        var selected: String? = null
        var uploading = false
        val cells = LinkedHashMap<String, FrameLayout>()

        fun toast(msg: String) {
            if (!a.isFinishing && !a.isDestroyed) Toast.makeText(a, msg, Toast.LENGTH_SHORT).show()
        }

        fun paintSelection() {
            for ((k, v) in cells) {
                if (k == selected) {
                    v.background = shape(a, accentSoft, accent, 12f)
                } else if (bgRes != 0) {
                    v.setBackgroundResource(bgRes)
                } else {
                    v.background = null
                }
            }
            delBtn.setTextColor(if (selected != null) RED else dim)
        }

        fun renderCustom() {
            customGrid.removeAllViews()
            cells.clear()
            val list = CustomReactions.list(a)
            val sel = selected
            if (sel != null && !list.contains(sel)) selected = null
            countTv.text = list.size.toString() + " / " + CustomReactions.MAX
            emptyTv.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            customGrid.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
            hint.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
            for (key in list) {
                val box = FrameLayout(a)
                val iv = ImageView(a)
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                iv.setPadding(dp(5), dp(5), dp(5), dp(5))
                box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
                CustomReactions.load(key) { bmp ->
                    if (bmp != null) iv.setImageBitmap(bmp)
                }
                box.isClickable = true
                box.isFocusable = true
                box.setOnClickListener {
                    if (selected != null) {
                        selected = if (selected == key) null else key
                        paintSelection()
                    } else {
                        dlg.dismiss()
                        onReact(key)
                    }
                }
                box.setOnLongClickListener {
                    selected = if (selected == key) null else key
                    paintSelection()
                    true
                }
                cells[key] = box
                customGrid.addView(box, cellParams(cell))
            }
            paintSelection()
        }

        delBtn.setOnClickListener {
            val s = selected
            if (s == null) {
                toast("Удерживай реакцию, чтобы выбрать её")
            } else {
                CustomReactions.remove(a, s)
                selected = null
                renderCustom()
            }
        }

        // выбор картинки: из комнаты при этом выходить нельзя, поэтому, как у фото в чате, ставим pickingPhoto
        val wa = a as? WatchActivity
        fun beginPick() {
            if (wa == null) return
            wa.wMedia.pickingPhoto = true
            wa.handler.removeCallbacks(wa.wMedia.pickTimeoutRunnable)
            wa.handler.postDelayed(wa.wMedia.pickTimeoutRunnable, WatchActivity.PHOTO_PICK_TIMEOUT_MS)
        }
        fun endPick() {
            if (wa == null) return
            wa.wMedia.pickingPhoto = false
            wa.handler.removeCallbacks(wa.wMedia.pickTimeoutRunnable)
        }
        fun startUpload(uri: Uri) {
            uploading = true
            addBtn.text = "Загрузка…"
            addBtn.alpha = 0.6f
            CustomReactions.addFrom(a, uri) { key, err ->
                uploading = false
                addBtn.text = "Добавить новую"
                addBtn.alpha = 1f
                if (key == null) {
                    toast("Не получилось добавить: " + (err ?: "ошибка"))
                } else if (dlg.isShowing) {
                    renderCustom()
                }
            }
        }
        fun pickImage() {
            val reg = (a as? ComponentActivity)?.activityResultRegistry
            if (reg == null) {
                toast("Выбор картинки недоступен")
                return
            }
            val holder = arrayOfNulls<ActivityResultLauncher<String>>(1)
            val launcher = reg.register(
                "react_pick_" + System.nanoTime(),
                ActivityResultContracts.GetContent()
            ) { uri ->
                holder[0]?.unregister()
                endPick()
                if (uri != null) startUpload(uri)
            }
            holder[0] = launcher
            beginPick()
            try {
                launcher.launch("image/*")
            } catch (e: Exception) {
                holder[0]?.unregister()
                endPick()
                toast("Не удалось открыть галерею")
            }
        }
        addBtn.setOnClickListener {
            if (uploading) return@setOnClickListener
            if (CustomReactions.list(a).size >= CustomReactions.MAX) {
                toast("Можно не больше " + CustomReactions.MAX + " реакций")
            } else {
                pickImage()
            }
        }

        renderCustom()

        dlg.setContentView(root)
        dlg.setCanceledOnTouchOutside(true)
        val w = dlg.window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(NearlyDialog.dialogWidthPx(a), ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
        }
        dlg.show()
    }
}
