package com.melnikgames.rave

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Тёмный диалог профиля по нажатию на аватарку у сообщения в комнате:
 * баннер, аватарка, имя (со статусом / короной / наручниками), «в сети» или «был в сети»,
 * «Вместе просмотрено» и статус.
 * Показывается поверх комнаты, из комнаты не выходит.
 */
object UserCard {
    private var current: Dialog? = null
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun tile(a: Activity, label: String): Pair<LinearLayout, TextView> {
        val d = a.resources.displayMetrics.density
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        val bg = GradientDrawable()
        bg.setColor(ContextCompat.getColor(a, R.color.nm_surface2))
        bg.cornerRadius = 14 * d
        bg.setStroke((1 * d).toInt().coerceAtLeast(1), ContextCompat.getColor(a, R.color.nm_stroke))
        box.background = bg
        val l = TextView(a)
        l.text = label
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        l.setTextColor(ContextCompat.getColor(a, R.color.nm_text_dim))
        box.addView(l, LinearLayout.LayoutParams(MATCH, WRAP))
        val v = TextView(a)
        v.text = "…"
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        v.setTypeface(v.typeface, Typeface.BOLD)
        v.setTextColor(ContextCompat.getColor(a, R.color.nm_text))
        v.gravity = Gravity.CENTER_VERTICAL
        v.minHeight = (28 * d).toInt()
        v.maxLines = 1
        v.ellipsize = TextUtils.TruncateAt.END
        val vlp = LinearLayout.LayoutParams(MATCH, WRAP)
        vlp.topMargin = (4 * d).toInt()
        box.addView(v, vlp)
        return Pair(box, v)
    }

    /** «только что», «5 мин назад», «сегодня в 10:12», «вчера в 21:30», «7 дек., 09:46». */
    private fun lastSeenText(ms: Long): String {
        val diff = System.currentTimeMillis() - ms
        if (diff < 60_000L) return "только что"
        if (diff < 3_600_000L) return (diff / 60_000L).toString() + " мин назад"
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val today0 = cal.timeInMillis
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
        return when {
            ms >= today0 -> "сегодня в " + time
            ms >= today0 - 86_400_000L -> "вчера в " + time
            else -> SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ms))
        }
    }

    fun show(a: Activity, uid: String, name: String) {
        if (a.isFinishing || a.isDestroyed || uid.isEmpty()) return
        if (current?.isShowing == true) return
        val d = a.resources.displayMetrics.density
        val textColor = ContextCompat.getColor(a, R.color.nm_text)
        val dimColor = ContextCompat.getColor(a, R.color.nm_text_dim)
        val accent = ContextCompat.getColor(a, R.color.nm_accent)
        val surface2 = ContextCompat.getColor(a, R.color.nm_surface2)
        val width = NearlyDialog.dialogWidthPx(a)
        val bannerH = width / 3
        val avSize = (88 * d).toInt()
        val radius = 20 * d

        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(NearlyDialog.BG_COLOR)
        bg.cornerRadius = radius
        root.background = bg
        root.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        root.clipToOutline = true

        // Баннер и аватарка, налезающая на его нижний край
        val header = FrameLayout(a)
        val banner = ImageView(a)
        banner.scaleType = ImageView.ScaleType.CENTER_CROP
        banner.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(surface2, 0xFF1F3A34.toInt())
        )
        header.addView(banner, FrameLayout.LayoutParams(MATCH, bannerH))
        val avatar = ImageView(a)
        avatar.scaleType = ImageView.ScaleType.CENTER_CROP
        val ring = (4 * d).toInt()
        avatar.setPadding(ring, ring, ring, ring)
        val ringBg = GradientDrawable()
        ringBg.shape = GradientDrawable.OVAL
        ringBg.setColor(NearlyDialog.BG_COLOR)
        avatar.background = ringBg
        avatar.setImageDrawable(Avatars.initials(a, name, uid))
        val alp = FrameLayout.LayoutParams(avSize, avSize)
        alp.leftMargin = (20 * d).toInt()
        alp.topMargin = bannerH - avSize / 2
        header.addView(avatar, alp)
        root.addView(header, LinearLayout.LayoutParams(MATCH, bannerH + avSize / 2))

        // Имя (рядом статус / корона / наручники, как везде в приложении)
        val nameTv = TextView(a)
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        nameTv.setTypeface(nameTv.typeface, Typeface.BOLD)
        nameTv.setTextColor(textColor)
        nameTv.maxLines = 1
        nameTv.ellipsize = TextUtils.TruncateAt.END
        AdminCrown.set(nameTv, if (name.isEmpty()) "Гость" else name, uid)
        val nlp = LinearLayout.LayoutParams(MATCH, WRAP)
        nlp.leftMargin = (24 * d).toInt()
        nlp.rightMargin = (24 * d).toInt()
        nlp.topMargin = (8 * d).toInt()
        root.addView(nameTv, nlp)

        // В сети / был в сети
        val presTv = TextView(a)
        presTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        presTv.setTextColor(dimColor)
        presTv.text = "…"
        presTv.gravity = Gravity.CENTER_VERTICAL
        presTv.maxLines = 1
        presTv.ellipsize = TextUtils.TruncateAt.END
        val plp = LinearLayout.LayoutParams(MATCH, WRAP)
        plp.leftMargin = (24 * d).toInt()
        plp.rightMargin = (24 * d).toInt()
        plp.topMargin = (2 * d).toInt()
        root.addView(presTv, plp)
        val aboutTv = AboutUi.view(a, Gravity.START)
        val ablp = LinearLayout.LayoutParams(MATCH, WRAP)
        ablp.leftMargin = (20 * d).toInt()
        ablp.rightMargin = (20 * d).toInt()
        ablp.topMargin = (12 * d).toInt()
        root.addView(aboutTv, ablp)

        // Часы просмотров и статус
        val timeTile = tile(a, "Вместе просмотрено")
        val statusTile = tile(a, "Статус")
        val timeTv = timeTile.second
        val statusTv = statusTile.second
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        val l1 = LinearLayout.LayoutParams(0, WRAP, 1.4f)
        l1.rightMargin = (4 * d).toInt()
        val l2 = LinearLayout.LayoutParams(0, WRAP, 1f)
        l2.leftMargin = (4 * d).toInt()
        row.addView(timeTile.first, l1)
        row.addView(statusTile.first, l2)
        val rlp = LinearLayout.LayoutParams(MATCH, WRAP)
        rlp.leftMargin = (20 * d).toInt()
        rlp.rightMargin = (20 * d).toInt()
        rlp.topMargin = (16 * d).toInt()
        root.addView(row, rlp)

        // Кнопка «Закрыть» как в других тёмных диалогах
        val close = TextView(a)
        close.text = "Закрыть"
        close.setTextColor(accent)
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        close.setTypeface(close.typeface, Typeface.BOLD)
        close.gravity = Gravity.CENTER
        close.minHeight = (48 * d).toInt()
        close.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
        val tv0 = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv0, true)
        if (tv0.resourceId != 0) close.setBackgroundResource(tv0.resourceId)
        close.isClickable = true
        close.isFocusable = true
        val crow = LinearLayout(a)
        crow.orientation = LinearLayout.HORIZONTAL
        crow.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        crow.addView(close, LinearLayout.LayoutParams(WRAP, WRAP))
        val clp = LinearLayout.LayoutParams(MATCH, WRAP)
        clp.topMargin = (8 * d).toInt()
        clp.rightMargin = (12 * d).toInt()
        clp.bottomMargin = (8 * d).toInt()
        root.addView(crow, clp)

        val dlg = Dialog(a)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.setContentView(root)
        dlg.setCanceledOnTouchOutside(true)
        val w = dlg.window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
        }
        close.setOnClickListener { dlg.dismiss() }

        // «В сети» = сейчас в комнате (roomOnline/{uid}); иначе «был в сети» по последней активности профиля
        var online = false
        var lastMs = 0L
        val dotSize = (8 * d).toInt()
        fun renderPresence() {
            if (!dlg.isShowing) return
            val dot = GradientDrawable()
            dot.shape = GradientDrawable.OVAL
            dot.setSize(dotSize, dotSize)
            dot.setBounds(0, 0, dotSize, dotSize)
            if (online) {
                dot.setColor(accent)
                presTv.setTextColor(accent)
                presTv.text = "В сети"
            } else {
                dot.setColor(dimColor)
                presTv.setTextColor(dimColor)
                presTv.text = if (lastMs > 0L) "Был в сети " + lastSeenText(lastMs) else "Не в сети"
            }
            presTv.setCompoundDrawablesRelative(dot, null, null, null)
            presTv.compoundDrawablePadding = (8 * d).toInt()
        }
        val presRef = FirebaseDatabase.getInstance().getReference("roomOnline").child(uid)
        val presListener = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                online = s.exists()
                renderPresence()
            }

            override fun onCancelled(error: DatabaseError) {
                renderPresence()
            }
        }
        dlg.setOnDismissListener {
            try {
                presRef.removeEventListener(presListener)
            } catch (e: Exception) {
            }
            if (current === dlg) current = null
        }

        val statusSize = (28 * d).toInt()
        fun fill(p: Profiles.Profile) {
            if (!dlg.isShowing) return
            if (p.name.isNotEmpty()) AdminCrown.set(nameTv, p.name, uid)
            val av = p.avatar
            if (av != null) avatar.setImageDrawable(Avatars.circle(a, av))
            val bn = p.banner
            if (bn != null) banner.setImageBitmap(bn)
            val known = p.name.isNotEmpty() || p.totalMs > 0L
            timeTv.text = if (known) Util.formatDuration(p.totalMs) else "—"
            val st = p.status
            if (st != null) {
                statusTv.text = ""
                statusTv.setCompoundDrawablesRelative(StatusDrawable(st, statusSize), null, null, null)
            } else {
                statusTv.setCompoundDrawablesRelative(null, null, null, null)
                statusTv.text = when {
                    p.statusUrl.isNotEmpty() -> "…"
                    known -> "Нет"
                    else -> "—"
                }
            }
            AboutUi.show(aboutTv, p.about)
            lastMs = p.lastMs
            renderPresence()
        }
        fun load(attempt: Int) {
            Profiles.get(uid) { p ->
                if (!dlg.isShowing) return@get
                fill(p)
                if (!p.complete && attempt < 4) {
                    avatar.postDelayed({
                        if (dlg.isShowing) load(attempt + 1)
                    }, Profiles.RETRY_MS + 1000L)
                }
            }
        }

        current = dlg
        dlg.show()
        try {
            presRef.addValueEventListener(presListener)
        } catch (e: Exception) {
            renderPresence()
        }
        Profiles.invalidate(uid)
        load(0)
    }
}
