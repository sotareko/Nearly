package com.melnikgames.rave

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.SystemClock
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Окно прогресса: шкала, проценты, МБ/ГБ и скорость. Все вызовы — из главного потока. */
class TransferDialog(
    private val act: Activity,
    title: String,
    onCancel: () -> Unit
) {
    private val dlg: AlertDialog
    private val bar: ProgressBar
    private val txtPercent: TextView
    private val txtSize: TextView
    private var lastUi = 0L
    private var spdT = SystemClock.elapsedRealtime()
    private var spdB = 0L
    private var speed = 0.0

    init {
        val builder = MaterialAlertDialogBuilder(act)
        val ctx = builder.context
        val d = ctx.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val ta = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        val primary = ta.getColorStateList(0)
        ta.recycle()
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(8), px(24), px(4))
        }
        txtPercent = TextView(ctx).apply {
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            text = "0%"
            if (primary != null) setTextColor(primary)
        }
        bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            isIndeterminate = false
            progressTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.purple_light))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(12) }
        }
        txtSize = TextView(ctx).apply {
            textSize = 14f
            alpha = 0.8f
            text = "Подготовка…"
            if (primary != null) setTextColor(primary)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(10) }
        }
        col.addView(txtPercent)
        col.addView(bar)
        col.addView(txtSize)
        dlg = builder
            .setTitle(title)
            .setView(col)
            .setCancelable(false)
            .setNegativeButton("Отмена") { _, _ -> onCancel() }
            .create()
    }

    fun show() {
        try {
            act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            dlg.show()
        } catch (e: Exception) {
        }
    }

    fun update(done: Long, total: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastUi < 80 && !(total > 0 && done >= total)) return
        lastUi = now
        if (now - spdT >= 1000) {
            val inst = (done - spdB) * 1000.0 / (now - spdT)
            speed = if (speed <= 0.0) inst else speed * 0.6 + inst * 0.4
            spdT = now
            spdB = done
        }
        val spd = if (speed > 0.0) " · " + Util.formatSize(speed.toLong()) + "/с" else ""
        if (total > 0) {
            val frac = (done.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
            txtPercent.text = (frac * 100).toInt().toString() + "%"
            bar.isIndeterminate = false
            bar.progress = (frac * 1000).toInt()
            txtSize.text = Util.formatSize(done) + " / " + Util.formatSize(total) + spd
        } else {
            txtPercent.text = Util.formatSize(done)
            bar.isIndeterminate = true
            txtSize.text = "Размер неизвестен" + spd
        }
    }

    /** Новый этап (сжатие / загрузка очередного качества): меняем заголовок и сбрасываем шкалу. */
    fun stage(title: String) {
        try {
            dlg.setTitle(title)
        } catch (e: Exception) {
        }
        txtPercent.text = "0%"
        bar.isIndeterminate = false
        bar.progress = 0
        txtSize.text = "Подготовка…"
        spdT = SystemClock.elapsedRealtime()
        spdB = 0L
        speed = 0.0
    }

    /** Проценты этапа без байтов (сжатие). */
    fun stagePercent(pct: Int) {
        val p = pct.coerceIn(0, 100)
        txtPercent.text = p.toString() + "%"
        bar.isIndeterminate = false
        bar.progress = p * 10
        txtSize.text = "Сжатие видео на телефоне"
    }

    fun dismiss() {
        try {
            act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (dlg.isShowing) dlg.dismiss()
        } catch (e: Exception) {
        }
    }
}
