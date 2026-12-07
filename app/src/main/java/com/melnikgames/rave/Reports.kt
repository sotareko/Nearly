package com.melnikgames.rave

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ServerValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Reports {
    private val REASONS = arrayOf(
        "Спам или реклама",
        "Оскорбления, травля",
        "Угрозы",
        "Неприемлемый контент (18+)",
        "Мошенничество",
        "Другое"
    )
    private const val COMMENT_MAX = 200
    private const val TEXT_MAX = 300
    private const val SHOW_MAX = 100
    private const val BADGE_EVERY_MS = 60_000L
    private val WARN = 0xFFFFB74D.toInt()
    private val RED = 0xFFFF5252.toInt()
    private val ACCENT = 0xFF4CC2A1.toInt()
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private var lastBadge = 0L

    private class Item(
        val id: String,
        val by: String,
        val byName: String,
        val target: String,
        val targetName: String,
        val room: String,
        val msg: String,
        val kind: String,
        val text: String,
        val url: String,
        val reason: String,
        val comment: String,
        val ts: Long
    )

    private fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(a: Context, s: String, long: Boolean = false) {
        Toast.makeText(a, s, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    private fun isAdmin(): Boolean {
        val u = try {
            FirebaseAuth.getInstance().currentUser?.uid
        } catch (e: Exception) {
            null
        }
        return BuildConfig.ADMIN_UID.isNotEmpty() && u != null && u == BuildConfig.ADMIN_UID
    }

    private fun onSurface(c: Context): Int = androidx.core.content.ContextCompat.getColor(c, R.color.nm_text)

    private fun label(c: Context, s: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(c).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun nm(name: String, uid: String): String = if (name.isNotEmpty()) name else uid

    // ---------------------------------------------------------------
    // Жалоба от пользователя
    // ---------------------------------------------------------------
    fun report(a: Activity, roomId: String, m: ChatMessage) {
        if (a.isFinishing) return
        val me = try {
            FirebaseAuth.getInstance().currentUser?.uid
        } catch (e: Exception) {
            null
        }
        if (me == null || m.id.isEmpty() || m.uid.isEmpty() || m.uid == me) return
        val main = onSurface(a)
        val soft = ColorUtils.setAlphaComponent(main, 170)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(22), a.dp(4), a.dp(22), a.dp(4))
        }
        val group = RadioGroup(a).apply { orientation = RadioGroup.VERTICAL }
        for (r in REASONS) {
            group.addView(RadioButton(a).apply {
                id = View.generateViewId()
                text = r
                textSize = 15f
                setTextColor(main)
                buttonTintList = android.content.res.ColorStateList.valueOf(ACCENT)
            }, RadioGroup.LayoutParams(MATCH, WRAP))
        }
        col.addView(group, LinearLayout.LayoutParams(MATCH, WRAP))
        val input = EditText(a).apply {
            hint = "Комментарий (необязательно)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            maxLines = 4
            filters = arrayOf(InputFilter.LengthFilter(COMMENT_MAX))
            gravity = Gravity.TOP or Gravity.START
            setTextColor(main)
            setHintTextColor(soft)
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            background = GradientDrawable().apply {
                cornerRadius = a.dp(14).toFloat()
                setColor(0xFF1E2226.toInt())
                setStroke(a.dp(1), 0xFF272C31.toInt())
            }
        }
        col.addView(input, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(8) })
        val counter = TextView(a).apply {
            textSize = 12f
            gravity = Gravity.END
            setTextColor(soft)
        }
        col.addView(counter, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(4) })
        CharCounter.attach(input, COMMENT_MAX, counter, false)
        val who = if (m.name.isNotEmpty()) m.name else "пользователя"
        NearlyBuilder(a)
            .setTitle("Пожаловаться")
            .setMessage("Сообщение от $who. Выбери причину жалобы:")
            .setView(ScrollView(a).apply { addView(col) })
            .setPositiveKeepOpen("Отправить") { d, _ ->
                val checked = group.checkedRadioButtonId
                if (checked == -1) {
                    toast(a, "Выбери причину")
                } else {
                    val reason = group.findViewById<RadioButton>(checked).text.toString()
                    send(a, roomId, m, reason, input.text.toString().trim())
                    d.dismiss()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun send(a: Activity, roomId: String, m: ChatMessage, reason: String, comment: String) {
        Fb.withUid({ me ->
            val kind = when {
                m.photoBase64 != null || m.photoUrl != null -> "photo"
                m.stickerBase64 != null || m.stickerUrl != null -> "sticker"
                else -> "text"
            }
            val v = HashMap<String, Any?>()
            v["by"] = me
            v["byName"] = Store(a).userName.take(60)
            v["target"] = m.uid
            v["targetName"] = m.name.take(60)
            v["room"] = roomId
            v["msg"] = m.id
            v["kind"] = kind
            v["text"] = m.text.take(TEXT_MAX)
            v["url"] = m.photoUrl ?: m.stickerUrl ?: ""
            v["reason"] = reason
            v["comment"] = comment.take(COMMENT_MAX)
            v["ts"] = ServerValue.TIMESTAMP
            Fb.db.getReference("reports").child(me + "_" + m.id).setValue(v)
                .addOnSuccessListener { toast(a, "Жалоба отправлена. Спасибо!") }
                .addOnFailureListener {
                    toast(a, "Не удалось отправить жалобу (возможно, ты уже жаловался на это сообщение)", true)
                }
        }, { _ -> })
    }

    // ---------------------------------------------------------------
    // Админ: бейдж и список
    // ---------------------------------------------------------------
    fun refreshBadge(tv: TextView, force: Boolean = false) {
        if (!isAdmin()) {
            tv.visibility = View.GONE
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastBadge < BADGE_EVERY_MS) return
        lastBadge = now
        if (tv.background == null) {
            tv.background = GradientDrawable().apply {
                cornerRadius = tv.context.dp(9).toFloat()
                setColor(RED)
            }
        }
        Fb.db.getReference("reports").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> }) { snap ->
                val n = snap.childrenCount.toInt()
                tv.text = if (n > 99) "99+" else n.toString()
                tv.visibility = if (n > 0) View.VISIBLE else View.GONE
            }
        )
    }

    private fun load(done: (List<Item>?, String?) -> Unit) {
        Fb.db.getReference("reports").addListenerForSingleValueEvent(
            valueListener(onError = { e -> done(null, e.message ?: "ошибка") }) { snap ->
                val list = ArrayList<Item>()
                for (c in snap.children) {
                    val k = c.key ?: continue
                    list.add(
                        Item(
                            k, c.str("by"), c.str("byName"), c.str("target"), c.str("targetName"),
                            c.str("room"), c.str("msg"), c.str("kind"), c.str("text"), c.str("url"),
                            c.str("reason"), c.str("comment"), c.lng("ts")
                        )
                    )
                }
                list.sortByDescending { it.ts }
                done(list, null)
            }
        )
    }

    fun showAdmin(a: Activity, onChanged: () -> Unit) {
        if (a.isFinishing || !isAdmin()) return
        val main = onSurface(a)
        val soft = ColorUtils.setAlphaComponent(main, 170)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(4))
        }
        val dlg = NearlyBuilder(a)
            .setTitle("Жалобы")
            .setView(ScrollView(a).apply { addView(box) })
            .setNegativeButton("Закрыть", null)
            .show()
        val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
        fun reload() {
            box.removeAllViews()
            box.addView(label(a, "Загрузка…", 14f, soft))
            load { list, err ->
                if (!dlg.isShowing) return@load
                box.removeAllViews()
                if (list == null) {
                    box.addView(label(a, "Нет доступа к жалобам: " + (err ?: "") +
                            "\nПроверь правила базы (узел reports).", 13f, RED))
                    return@load
                }
                if (list.isEmpty()) {
                    box.addView(label(a, "Активных жалоб нет", 14f, soft))
                    return@load
                }
                for (r in list.take(SHOW_MAX)) {
                    val row = LinearLayout(a).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
                        background = GradientDrawable().apply {
                            cornerRadius = a.dp(14).toFloat()
                            setColor(ColorUtils.setAlphaComponent(WARN, 28))
                            setStroke(a.dp(1), ColorUtils.setAlphaComponent(WARN, 110))
                        }
                        isClickable = true
                        setOnClickListener { actions(a, r) { reload(); onChanged() } }
                    }
                    val gap = LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(2) }
                    row.addView(label(a, "⚠ " + r.reason, 14f, main, true))
                    row.addView(label(a, "На: " + nm(r.targetName, r.target) +
                            " · от: " + nm(r.byName, r.by), 12f, soft), gap)
                    val kindText = when (r.kind) {
                        "photo" -> "[фото] "
                        "sticker" -> "[стикер] "
                        else -> ""
                    }
                    if (kindText.isNotEmpty() || r.text.isNotEmpty()) {
                        row.addView(label(a, "«" + kindText + r.text + "»", 13f, main).apply {
                            maxLines = 3
                            ellipsize = TextUtils.TruncateAt.END
                        }, gap)
                    }
                    if (r.comment.isNotEmpty()) {
                        row.addView(label(a, "💬 " + r.comment, 12f, soft), gap)
                    }
                    val whenText = if (r.ts > 0L) fmt.format(Date(r.ts)) else "—"
                    row.addView(label(a, whenText + " · комната " + r.room, 11f, soft), gap)
                    box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).also {
                        it.bottomMargin = a.dp(8)
                    })
                }
                if (list.size > SHOW_MAX) {
                    box.addView(label(a, "Показаны новые $SHOW_MAX из ${list.size}", 12f, soft))
                }
            }
        }
        reload()
    }

    private fun actions(a: Activity, r: Item, done: () -> Unit) {
        if (a.isFinishing) return
        val items = arrayOf(
            "📋 Скопировать ID нарушителя",
            "🗑 Удалить сообщение из комнаты",
            "✅ Закрыть жалобу"
        )
        NearlyBuilder(a)
            .setTitle(nm(r.targetName, r.target))
            .setItems(items) { _, i ->
                when (i) {
                    0 -> {
                        val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("uid", r.target))
                        toast(a, "ID скопирован")
                    }
                    1 -> NearlyBuilder(a)
                        .setTitle("Удалить сообщение?")
                        .setMessage("Сообщение будет удалено из комнаты ${r.room}, жалоба закроется.")
                        .setPositiveButton("Удалить") { _, _ -> deleteMessage(a, r, done) }
                        .setNegativeButton("Отмена", null)
                        .show()
                    2 -> close(a, r, done)
                }
            }
            .setNegativeButton("Назад", null)
            .show()
    }

    private fun close(a: Activity, r: Item, done: () -> Unit) {
        Fb.db.getReference("reports").child(r.id).removeValue()
            .addOnSuccessListener { toast(a, "Жалоба закрыта"); done() }
            .addOnFailureListener { toast(a, "Нет прав: проверь правила базы", true) }
    }

    private fun deleteMessage(a: Activity, r: Item, done: () -> Unit) {
        val ref = try {
            Fb.room(r.room).child("messages").child(r.msg)
        } catch (e: Exception) {
            toast(a, "Некорректный код комнаты")
            return
        }
        ref.removeValue()
            .addOnSuccessListener {
                Fb.db.getReference("reports").child(r.id).removeValue()
                toast(a, "Сообщение удалено")
                done()
            }
            .addOnFailureListener { toast(a, "Нет прав удалить сообщение: проверь правила базы", true) }
    }
}
