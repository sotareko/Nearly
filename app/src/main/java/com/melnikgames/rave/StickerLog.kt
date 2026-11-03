package com.melnikgames.rave
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
object StickerLog {
    private const val MAX_ENTRIES = 200
    private val entries = ArrayList<String>()
    private var lastKey = ""
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    @Synchronized
    fun add(stage: String, msg: String, t: Throwable? = null) {
        val key = stage + "|" + msg + "|" + (if (t != null) t.javaClass.name else "")
        if (key == lastKey) return
        lastKey = key
        val sb = StringBuilder()
        sb.append(fmt.format(Date())).append(" [").append(stage).append("] ").append(msg)
        if (t != null) {
            sb.append("\n    ").append(t.javaClass.name).append(": ").append(t.message ?: "")
            val st = t.stackTrace
            for (i in 0 until minOf(5, st.size)) {
                sb.append("\n      at ").append(st[i].toString())
            }
            val cause = t.cause
            if (cause != null) {
                sb.append("\n    причина: ").append(cause.javaClass.name)
                    .append(": ").append(cause.message ?: "")
            }
        }
        entries.add(sb.toString())
        while (entries.size > MAX_ENTRIES) entries.removeAt(0)
    }
    @Synchronized
    fun clear() {
        entries.clear()
        lastKey = ""
    }
    fun currentIme(ctx: Context): String {
        return try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?: "?"
        } catch (e: Exception) {
            "недоступно"
        }
    }
    @Synchronized
    fun text(ctx: Context): String {
        val sb = StringBuilder()
        sb.append("Nearly: лог стикеров\n")
        sb.append("Устройство: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        sb.append("Android ").append(Build.VERSION.RELEASE)
            .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Клавиатура: ").append(currentIme(ctx)).append('\n')
        sb.append("Записей: ").append(entries.size).append("\n------\n")
        if (entries.isEmpty()) {
            sb.append("(пока пусто: клавиатура ещё не присылала стикеров)")
        } else {
            for (e in entries) sb.append(e).append('\n')
        }
        return sb.toString()
    }
    fun fail(activity: Activity, reason: String, t: Throwable?) {
        add("fail", reason, t)
        show(activity)
    }
    fun show(activity: Activity) {
        if (activity.isFinishing) return
        val builder = AlertDialog.Builder(activity)
        val ctx = builder.context
        val pad = (16 * ctx.resources.displayMetrics.density).toInt()
        val content = text(activity)
        val tv = TextView(ctx)
        tv.text = content
        tv.setTextIsSelectable(true)
        tv.typeface = Typeface.MONOSPACE
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        tv.setPadding(pad, pad, pad, pad)
        val scroll = ScrollView(ctx)
        scroll.addView(tv)
        builder.setTitle("Лог стикеров")
            .setView(scroll)
            .setPositiveButton("Закрыть", null)
            .setNeutralButton("Копировать") { _, _ ->
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("sticker log", content))
                Toast.makeText(activity, "Лог скопирован", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Очистить") { _, _ -> clear() }
            .show()
    }
}
