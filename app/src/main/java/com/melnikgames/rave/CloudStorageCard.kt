package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale

/** Всё, что скачано из облака: лежит в папках cloud (см. JoinActivity.cloudDest). */
object CloudFiles {
    fun all(ctx: Context): List<File> {
        val roots = ArrayList<File?>()
        roots.addAll(ctx.externalMediaDirs)
        roots.add(ctx.getExternalFilesDir(null))
        roots.add(ctx.filesDir)
        return roots.filterNotNull()
            .map { File(it, "cloud") }
            .distinct()
            .flatMap { dir -> dir.listFiles()?.filter { it.isFile } ?: emptyList() }
    }

    fun deleteAll(ctx: Context) {
        for (f in all(ctx)) f.delete()
        val store = Store(ctx)
        for (v in store.recents()) {
            val path = Uri.parse(v.uri).path ?: continue
            if (v.cloud && !File(path).exists()) store.removeRecent(v.hash)
        }
    }
}

/** Блок в своём профиле: сколько занято, какая это доля памяти телефона и кнопка «удалить всё». */
class CloudStorageCard(context: Context) : LinearLayout(context) {
    companion object {
        fun install(below: View) {
            val parent = below.parent as? ViewGroup ?: return
            val d = below.resources.displayMetrics.density
            val card = CloudStorageCard(below.context)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = (16 * d).toInt()
            parent.addView(card, parent.indexOfChild(below), lp)
        }
    }

    private val d = resources.displayMetrics.density
    private val sizeText = text(32f, R.color.nm_text)
    private val subText = text(13f, R.color.nm_text_dim)
    private val bar = FrameLayout(context)
    private val fill = View(context)
    private val button = text(15f, R.color.nm_danger)
    private var share = 0f

    private fun px(x: Int) = (x * d).toInt()
    private fun color(id: Int) = ContextCompat.getColor(context, id)
    private fun text(sp: Float, colorId: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color(colorId))
    }
    private fun round(c: Int, r: Int) = GradientDrawable().apply {
        setColor(c)
        cornerRadius = r * d
    }

    init {
        orientation = VERTICAL
        background = round(color(R.color.nm_surface), 16)
        setPadding(px(18), px(16), px(18), px(6))
        addView(text(14f, R.color.nm_text_dim).apply { this.text = "Скачано из облака" })
        sizeText.setTypeface(sizeText.typeface, Typeface.BOLD)
        addView(sizeText)
        addView(subText)
        bar.background = round(color(R.color.nm_surface2), 3)
        fill.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(color(R.color.nm_accent), color(R.color.nm_pink))
        ).apply { cornerRadius = 3 * d }
        bar.addView(fill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(bar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(6)).also { it.topMargin = px(12) })
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bar.post { drawShare() } }
        button.text = "Удалить все скачанные видео"
        button.setPadding(0, px(14), 0, px(14))
        val ripple = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        button.setBackgroundResource(ripple.resourceId)
        button.setOnClickListener { confirm() }
        addView(button, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        refresh()
    }

    private fun drawShare() {
        // самое маленькое непустое значение всё равно видно полоской
        val w = if (share <= 0f) 0 else maxOf(px(6), (bar.width * share).toInt())
        val lp = fill.layoutParams
        if (lp.width != w) {
            lp.width = w
            fill.layoutParams = lp
        }
    }

    private fun refresh() {
        val files = CloudFiles.all(context)
        var used = 0L
        for (f in files) used += f.length()
        val total = StatFs(Environment.getDataDirectory().path).totalBytes
        share = if (total > 0L) (used.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
        val pct = share * 100f
        val pctText = if (pct < 0.1f) "меньше 0.1%" else String.format(Locale.US, "%.1f%%", pct)
        if (used > 0L) {
            sizeText.text = Util.formatSize(used)
            subText.text = pctText + " памяти телефона · видео: " + files.size
        } else {
            sizeText.text = "0 МБ"
            subText.text = "Пока ничего не скачано"
        }
        bar.visibility = if (used > 0L) View.VISIBLE else View.GONE
        button.visibility = if (used > 0L) View.VISIBLE else View.GONE
        drawShare()
        setPadding(px(18), px(16), px(18), if (used > 0L) px(6) else px(16))
    }

    private fun confirm() {
        val a = context as? Activity ?: return
        if (DownloadService.running) {
            Toast.makeText(a, "Сначала дождись окончания скачивания", Toast.LENGTH_SHORT).show()
            return
        }
        NearlyDialog.show(
            a, "Удалить все видео?",
            "Освободится " + sizeText.text + ". Чтобы посмотреть их снова, придётся качать заново.",
            null,
            listOf(
                NearlyDialog.Action("Отмена"),
                NearlyDialog.Action("Удалить") {
                    CloudFiles.deleteAll(a.applicationContext)
                    refresh()
                }
            )
        )
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) refresh()
    }
}
