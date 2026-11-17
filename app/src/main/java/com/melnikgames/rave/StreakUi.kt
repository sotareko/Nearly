package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.lang.ref.WeakReference
object StreakUi {
    private const val TAG = "streak_overlay"
    private const val STREAKS_KEY = "streaks_json"
    private const val CARD_TICK_MS = 30_000L
    private val HOT = 0xFF9F6BFF.toInt()
    private val WARN = 0xFFFF5252.toInt()
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private class Holder(
        val activity: Activity,
        val partners: () -> List<Triple<String, String, Long>>,
        val onChanged: () -> Unit,
        val card: FrameLayout,
        val root: FrameLayout,
        val flameBox: FrameLayout,
        val big: TextView,
        val caption: TextView
    )
    private var ref: WeakReference<Holder>? = null
    private var detailDlg: androidx.appcompat.app.AlertDialog? = null
    private var watchedPrefs: SharedPreferences? = null
    private var watcher: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private fun sp(c: Context) = c.getSharedPreferences("rave_prefs", Context.MODE_PRIVATE)
    private fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    fun install(
        activity: Activity,
        card: FrameLayout,
        partners: () -> List<Triple<String, String, Long>>,
        onChanged: () -> Unit
    ) {
        card.findViewWithTag<View>(TAG)?.let { card.removeView(it) }
        for (i in 0 until card.childCount) card.getChildAt(i).visibility = View.INVISIBLE
        val root = FrameLayout(activity).apply { tag = TAG }
        val big = TextView(activity).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val caption = TextView(activity).apply {
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val flameBox = FrameLayout(activity)
        root.addView(flameBox, FrameLayout.LayoutParams(activity.dp(52), activity.dp(52)).also {
            it.gravity = Gravity.TOP or Gravity.END
            it.topMargin = activity.dp(8)
            it.rightMargin = activity.dp(10)
        })
        root.addView(big, FrameLayout.LayoutParams(WRAP, WRAP).also {
            it.gravity = Gravity.TOP or Gravity.START
            it.leftMargin = activity.dp(14)
            it.topMargin = activity.dp(12)
        })
        root.addView(caption, FrameLayout.LayoutParams(MATCH, WRAP).also {
            it.gravity = Gravity.BOTTOM or Gravity.START
            it.leftMargin = activity.dp(14)
            it.rightMargin = activity.dp(14)
            it.bottomMargin = activity.dp(12)
        })
        card.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        val h = Holder(activity, partners, onChanged, card, root, flameBox, big, caption)
        ref = WeakReference(h)
        card.isClickable = true
        StreakCardStyle.stroke(card)
        card.setOnClickListener { showList(h) }
        card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutFlame(h) }
        val tick = object : Runnable {
            override fun run() {
                if (!root.isAttachedToWindow) return
                update()
                root.postDelayed(this, CARD_TICK_MS)
            }
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.removeCallbacks(tick)
                v.postDelayed(tick, CARD_TICK_MS)
            }
            override fun onViewDetachedFromWindow(v: View) {
                v.removeCallbacks(tick)
            }
        })
        root.postDelayed(tick, CARD_TICK_MS)
        watch(activity)
        StreakStore.onChange = { update() }
        StreakStore.start(activity.applicationContext)
        update()
    }
    private fun layoutFlame(h: Holder) {
        val ch = h.card.height
        val cw = h.card.width
        if (ch <= 0 || cw <= 0) return
        val s = minOf((ch * 0.62f).toInt(), (cw * 0.42f).toInt())
        val lp = h.flameBox.layoutParams as FrameLayout.LayoutParams
        if (lp.width != s || lp.height != s) {
            lp.width = s
            lp.height = s
            h.flameBox.layoutParams = lp
        }
    }
    private fun watch(activity: Activity) {
        val old = watcher
        val oldPrefs = watchedPrefs
        if (old != null && oldPrefs != null) oldPrefs.unregisterOnSharedPreferenceChangeListener(old)
        val prefs = sp(activity)
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == STREAKS_KEY) update()
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        watchedPrefs = prefs
        watcher = l
    }
    fun update() {
        val h = ref?.get() ?: return
        val a = h.activity
        val list = StreakStore.all(sp(a))
        val inc = StreakStore.incoming()
        val out = StreakStore.pending()
        val t = StreakStore.today()
        val empty = list.isEmpty()
        val top = list.maxOfOrNull { it.current(t) } ?: 0
        val anyAlive = list.any { it.alive(t) }
        val loading = !StreakStore.isLoaded()
        h.flameBox.removeAllViews()
        h.flameBox.addView(
            fire(a, 52, anyAlive, true, FlameView.rankOf(top)).apply {
                layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
            }
        )
        layoutFlame(h)
        StreakCardStyle.apply(h.root, anyAlive)
        h.big.visibility = if (empty || loading) View.GONE else View.VISIBLE
        h.big.text = top.toString()
        val urgent = list.filter { it.alive(t) && it.lastDay < t }
        val bigCap = loading || empty || inc.isNotEmpty()
        h.caption.textSize = if (bigCap) 15f else 12f
        h.caption.setTypeface(null, if (bigCap) Typeface.BOLD else Typeface.NORMAL)
        h.caption.text = when {
            loading -> "🔥 Загружаем..."
            inc.isNotEmpty() -> "Запрос огонька · " + inc[0].second.ifEmpty { "друг" }
            urgent.isNotEmpty() ->
                "Погаснет через " + StreakStore.leftText(urgent.minOf { StreakStore.leftMs(it) }, false)
            empty && out.isNotEmpty() -> "Ждём ответа друга"
            empty -> "Добавить друга"
            list.size == 1 -> "Стрик · " + list[0].name
            else -> "Стрики · " + list.size
        }
    }
    private fun fire(
        c: Context, sizeDp: Int, active: Boolean, light: Boolean = false, rank: Int = 0
    ): FlameView =
        FlameView(c).apply {
            layoutParams = LinearLayout.LayoutParams(c.dp(sizeDp), c.dp(sizeDp)).also {
                it.rightMargin = c.dp(4)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            this.light = light
            this.rank = rank
            this.active = active
        }
    private fun onSurface(c: Context): Int =
        MaterialColors.getColor(c, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF.toInt())
    private fun label(c: Context, s: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(c).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun statusShort(s: StreakStore.Streak, t: Long): String = when {
        s.lastDay == 0L -> "Ещё не начата — посмотрите видео вместе"
        !s.alive(t) -> "Угасла · рекорд " + StreakStore.daysLabel(s.best)
        s.lastDay == t -> "Продлена · до затухания " + StreakStore.leftText(StreakStore.leftMs(s), false)
        else -> "Продли сегодня · " + StreakStore.leftText(StreakStore.leftMs(s), true)
    }
    private fun alert(a: Activity, title: String, msg: String, onOk: (() -> Unit)? = null) {
        if (a.isFinishing) return
        MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Понятно") { _, _ -> onOk?.invoke() }
            .show()
    }
    private fun startTicker(d: androidx.appcompat.app.AlertDialog, block: () -> Unit) {
        val hd = Handler(Looper.getMainLooper())
        val r = object : Runnable {
            override fun run() {
                if (!d.isShowing) return
                block()
                hd.postDelayed(this, 1000L)
            }
        }
        d.setOnDismissListener { hd.removeCallbacks(r) }
        hd.postDelayed(r, 1000L)
    }
    private fun pill(a: Activity, text: String, fill: Boolean, main: Int, onClick: () -> Unit): TextView =
        TextView(a).apply {
            this.text = text
            textSize = 13f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (fill) 0xFFFFFFFF.toInt() else main)
            setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8))
            background = GradientDrawable().apply {
                cornerRadius = a.dp(14).toFloat()
                setColor(if (fill) HOT else ColorUtils.setAlphaComponent(main, 30))
            }
            isClickable = true
            setOnClickListener { onClick() }
        }
    private fun requestRow(
        a: Activity, name: String, main: Int, soft: Int, onYes: () -> Unit, onNo: () -> Unit
    ): View {
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
            background = GradientDrawable().apply {
                cornerRadius = a.dp(16).toFloat()
                setColor(ColorUtils.setAlphaComponent(HOT, 34))
                setStroke(a.dp(1), ColorUtils.setAlphaComponent(HOT, 120))
            }
        }
        box.addView(label(a, (if (name.isEmpty()) "Друг" else name) + " предлагает общий огонёк",
            14f, main, true))
        box.addView(label(a, "Один огонёк на двоих: растёт, когда вы смотрите вместе.", 12f, soft),
            LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(2) })
        val btns = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        btns.addView(pill(a, "Отклонить", false, main, onNo))
        btns.addView(pill(a, "Принять", true, main, onYes),
            LinearLayout.LayoutParams(WRAP, WRAP).also { it.leftMargin = a.dp(8) })
        box.addView(btns, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(8) })
        return box
    }
    private fun showList(h: Holder) {
        val a = h.activity
        if (a.isFinishing) return
        val t = StreakStore.today()
        val list = StreakStore.all(sp(a))
        val inc = StreakStore.incoming()
        val out = StreakStore.pending()
        val main = onSurface(a)
        val soft = ColorUtils.setAlphaComponent(main, 170)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(4))
        }
        var dlg: androidx.appcompat.app.AlertDialog? = null
        val subs = ArrayList<Pair<TextView, StreakStore.Streak>>()
        if (list.isEmpty() && inc.isEmpty() && out.isEmpty()) {
            col.addView(label(a,
                "Пока нет огоньков. Отправь запрос другу, с которым смотрите вместе: " +
                "когда он согласится, у вас появится один общий огонёк. " +
                "Серия растёт, пока вы смотрите хотя бы раз в день.", 14f, soft))
        } else {
            for ((uid, name) in inc) {
                col.addView(requestRow(a, name, main, soft, {
                    dlg?.dismiss()
                    val last = h.partners().firstOrNull { it.first == uid }?.third ?: 0L
                    StreakStore.accept(sp(a), uid, name, last)
                    update()
                    h.onChanged()
                    alert(a, "Стрик",
                        "Общий огонёк" + (if (name.isEmpty()) "" else " с " + name) + " создан.") {
                        showList(h)
                    }
                }, {
                    dlg?.dismiss()
                    StreakStore.remove(sp(a), uid)
                    update()
                    showList(h)
                }), LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = a.dp(8) })
            }
            val tv = TypedValue()
            a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            for (s in list) {
                val row = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
                    background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), GradientDrawable().apply { cornerRadius = a.dp(18).toFloat(); setColor(0x26A78BFA); setStroke(a.dp(1), 0x33A78BFA) }, null)
                    isClickable = true
                    setOnClickListener {
                        dlg?.dismiss()
                        showDetail(h, s.uid)
                    }
                }
                row.addView(fire(a, 40, s.alive(t), false, FlameView.rankOf(s.current(t))))
                val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                info.addView(label(a, s.name.ifEmpty { "Без имени" }, 16f, main, true))
                val sub = label(a, statusShort(s, t), 12f, soft)
                subs.add(Pair(sub, s))
                info.addView(sub)
                row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).also { it.leftMargin = a.dp(8) })
                row.addView(label(a, s.current(t).toString(), 24f, main, true))
                col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = a.dp(8) })
            }
            for ((uid, name) in out) {
                val row = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
                    background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), GradientDrawable().apply { cornerRadius = a.dp(18).toFloat(); setColor(0x26A78BFA); setStroke(a.dp(1), 0x33A78BFA) }, null)
                    isClickable = true
                    alpha = 0.8f
                    setOnClickListener {
                        MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)
                            .setTitle("Отменить запрос?")
                            .setMessage("Запрос" + (if (name.isEmpty()) "" else " для " + name) +
                                    " будет отозван.")
                            .setPositiveButton("Отменить запрос") { _, _ ->
                                StreakStore.remove(sp(a), uid)
                                update()
                                dlg?.dismiss()
                                showList(h)
                            }
                            .setNegativeButton("Оставить", null)
                            .show()
                    }
                }
                row.addView(fire(a, 40, false, false, 0))
                val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                info.addView(label(a, name.ifEmpty { "Без имени" }, 16f, main, true))
                info.addView(label(a, "Ждём ответа · тап, чтобы отменить", 12f, soft))
                row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).also { it.leftMargin = a.dp(8) })
                col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = a.dp(8) })
            }
        }
        val sv = ScrollView(a).apply { addView(col) }
        val shown = MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)
            .setTitle("Наши огоньки")
            .setView(sv)
            .setPositiveButton("Добавить друга") { _, _ -> pickFriend(h) }
            .setNegativeButton("Закрыть", null)
            .show()
        dlg = shown
        if (subs.isNotEmpty()) {
            startTicker(shown) {
                val now = StreakStore.today()
                for ((view, st) in subs) view.text = statusShort(st, now)
            }
        }
    }
    private fun pickFriend(h: Holder) {
        val a = h.activity
        if (a.isFinishing) return
        val have = StreakStore.known()
        val all = h.partners().filter { it.first.isNotEmpty() }.sortedByDescending { it.third }
        if (all.isEmpty()) {
            alert(a, "Стрик",
                "Сначала посмотри видео вместе с кем-нибудь — после этого можно будет предложить общий огонёк.") {
                showList(h)
            }
            return
        }
        val avail = all.filter { it.first !in have }
        if (avail.isEmpty()) {
            alert(a, "Стрик", "Со всеми друзьями уже есть огонёк или отправлен запрос.") { showList(h) }
            return
        }
        val names = avail.map { if (it.second.isEmpty()) "Без имени" else it.second }.toTypedArray()
        MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)
            .setTitle("Кому отправить запрос?")
            .setItems(names) { _, i ->
                val p = avail[i]
                StreakStore.add(sp(a), p.first, p.second, p.third)
                update()
                h.onChanged()
                alert(a, "Запрос отправлен",
                    (if (p.second.isEmpty()) "Друг" else p.second) +
                            " увидит запрос на карточке «Стрик». Общий огонёк появится, когда он согласится.") {
                    showList(h)
                }
            }
            .setNegativeButton("Назад") { _, _ -> showList(h) }
            .show()
    }
    private fun fillCountdown(title: TextView, cd: RollText, s: StreakStore.Streak, main: Int, soft: Int) {
        val t = StreakStore.today()
        if (!s.alive(t)) {
            title.text = if (s.lastDay == 0L) "Серия не начата" else "Серия угасла"
            title.setTextColor(soft)
            cd.visibility = View.GONE
            return
        }
        cd.visibility = View.VISIBLE
        val need = s.lastDay < t
        title.text = if (need) "Продли сегодня! До затухания" else "До затухания"
        title.setTextColor(if (need) WARN else soft)
        cd.setTextColor(if (need) WARN else main)
        cd.text = StreakStore.leftText(StreakStore.leftMs(s), true)
    }
    private fun progressBar(c: Context, frac: Float, track: Int): View {
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 1f
            background = GradientDrawable().apply {
                cornerRadius = c.dp(4).toFloat()
                setColor(track)
            }
        }
        val f = frac.coerceIn(0f, 1f)
        if (f > 0f) {
            bar.addView(View(c).apply {
                background = GradientDrawable().apply {
                    cornerRadius = c.dp(4).toFloat()
                    setColor(HOT)
                }
            }, LinearLayout.LayoutParams(0, MATCH, f))
        }
        return bar
    }
    private fun dots(a: Activity, s: StreakStore.Streak, t: Long, main: Int): View {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        for (j in 13 downTo 0) {
            val on = s.ranDay(t - j)
            val d = View(a).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (on) HOT else ColorUtils.setAlphaComponent(main, 50))
                    if (j == 0) setStroke(a.dp(2), main)
                }
            }
            row.addView(d, LinearLayout.LayoutParams(a.dp(12), a.dp(12)).also {
                it.setMargins(a.dp(2), 0, a.dp(2), 0)
            })
        }
        return row
    }
    private fun preview(
        a: Activity, s: StreakStore.Streak, t: Long, days: Int, main: Int, soft: Int
    ): View {
        val alive = s.alive(t)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(12))
            background = GradientDrawable().apply {
                cornerRadius = a.dp(16).toFloat()
                setColor(ColorUtils.setAlphaComponent(main, 20))
                setStroke(a.dp(1), ColorUtils.setAlphaComponent(main, 60))
            }
        }
        box.addView(label(a, "Каким станет огонёк", 12f, soft).apply { gravity = Gravity.CENTER })
        val flame = fire(a, 72, true, false, 1)
        box.addView(flame, LinearLayout.LayoutParams(a.dp(72), a.dp(72)).also { it.topMargin = a.dp(6) })
        val lbl = RollText(a, 15f, main)
        val dt = label(a, "", 12f, soft).apply { gravity = Gravity.CENTER }
        box.addView(lbl, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(4) })
        box.addView(dt, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(2) })
        val sb = SeekBar(a).apply {
            max = 89
            progressTintList = ColorStateList.valueOf(HOT)
            thumbTintList = ColorStateList.valueOf(HOT)
        }
        box.addView(sb, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(6) })
        fun show(d: Int) {
            val r = FlameView.rankOf(d)
            flame.rank = r
            flame.active = true
            lbl.text = "День $d · " + StreakStore.rankName(d)
            lbl.setTextColor(FlameView.rankColor(r))
            val base = if (alive) s.lastDay + (d - days) else t + (d - 1)
            val diff = base - t
            val rel = when {
                diff == 0L -> "сегодня"
                diff == 1L -> "завтра"
                diff > 1L -> "через " + StreakStore.daysLabel(diff.toInt())
                diff == -1L -> "вчера"
                else -> StreakStore.daysLabel((-diff).toInt()) + " назад"
            }
            dt.text = StreakStore.dateText(base) + " · " + rel
        }
        val chips = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in intArrayOf(1, 3, 6, 10, 15, 22, 30, 40, 50, 60, 75, 90)) {
            val c = TextView(a).apply {
                text = m.toString()
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(main)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, a.dp(6), 0, a.dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = a.dp(10).toFloat()
                    setColor(ColorUtils.setAlphaComponent(main, 30))
                }
                isClickable = true
                setOnClickListener { sb.progress = m - 1 }
            }
            chips.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f).also {
                it.setMargins(a.dp(2), 0, a.dp(2), 0)
            })
        }
        box.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(6) })
        box.addView(label(a, "Даты — если смотреть вместе каждый день", 11f, soft).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(6) })
        val start = (days + 1).coerceIn(1, 90)
        sb.progress = start - 1
        show(start)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, p: Int, fromUser: Boolean) {
                show(p + 1)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        return box
    }
    private fun glassCell(a: Activity, caption: String, value: String, main: Int, soft: Int): View {
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    ColorUtils.setAlphaComponent(main, 46),
                    ColorUtils.setAlphaComponent(main, 16)
                )
            ).apply {
                cornerRadius = a.dp(16).toFloat()
                setStroke(a.dp(1), ColorUtils.setAlphaComponent(main, 70))
            }
        }
        box.addView(label(a, caption, 11f, soft).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        box.addView(label(a, value, 15f, main, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(3) })
        return box
    }
    private fun glassRow(a: Activity, l: View, r: View): View {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
        }
        row.addView(l, LinearLayout.LayoutParams(0, MATCH, 1f).also { it.rightMargin = a.dp(4) })
        row.addView(r, LinearLayout.LayoutParams(0, MATCH, 1f).also { it.leftMargin = a.dp(4) })
        return row
    }
    private fun showDetail(h: Holder, uid: String) {
        val a = h.activity
        if (a.isFinishing) return
        val s = StreakStore.all(sp(a)).firstOrNull { it.uid == uid } ?: return
        val t = StreakStore.today()
        val days = s.current(t)
        val main = onSurface(a)
        val soft = ColorUtils.setAlphaComponent(main, 170)
        val track = ColorUtils.setAlphaComponent(main, 40)
        val full = LinearLayout.LayoutParams(MATCH, WRAP)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(22), a.dp(8), a.dp(22), a.dp(4))
        }
        val top = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        top.addView(fire(a, 88, days > 0, false, FlameView.rankOf(days)))
        top.addView(label(a, days.toString(), 56f, main, true).apply {
            setPadding(a.dp(8), 0, 0, 0)
        })
        col.addView(top, full)
        col.addView(label(a, StreakStore.daysLabel(days), 13f, soft).apply {
            gravity = Gravity.CENTER
        }, full)
        col.addView(label(a, StreakStore.rankName(days), 15f,
            FlameView.rankColor(FlameView.rankOf(days)), true).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(2) })
        col.addView(label(a, "Общий огонёк на двоих", 11f, soft).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(2) })
        val cdTitle = label(a, "", 12f, soft).apply { gravity = Gravity.CENTER }
        val cd = RollText(a, 22f, main)
        col.addView(cdTitle, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(14) })
        col.addView(cd, full)
        fillCountdown(cdTitle, cd, s, main, soft)
        val next = StreakStore.nextMilestone(days)
        val prev = StreakStore.prevMilestone(days)
        val nextText = if (next == null) "Высший ранг достигнут"
        else "До ранга «" + StreakStore.rankName(next) + "»: ещё " + StreakStore.daysLabel(next - days)
        col.addView(label(a, nextText, 12f, soft),
            LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(16) })
        val frac = if (next == null) 1f else (days - prev).toFloat() / (next - prev).toFloat()
        col.addView(progressBar(a, frac, track), LinearLayout.LayoutParams(MATCH, a.dp(8)).also {
            it.topMargin = a.dp(6)
        })
        col.addView(label(a, "Последние 14 дней", 12f, soft),
            LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(16) })
        col.addView(dots(a, s, t, main),
            LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(6) })
        col.addView(preview(a, s, t, days, main, soft),
            LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(16) })
        val lastText = when {
            s.lastDay <= 0L -> "—"
            s.lastDay == t -> "сегодня"
            s.lastDay == t - 1 -> "вчера"
            else -> StreakStore.dateText(s.lastDay)
        }
        val hint = when {
            s.lastDay == 0L -> "Посмотрите видео вместе, чтобы зажечь огонь."
            !s.alive(t) -> "Новый совместный просмотр зажжёт огонь заново."
            s.lastDay == t -> "Сегодня уже засчитано. Следующее продление — завтра."
            else -> "Посмотрите видео вместе до конца дня, иначе огонь погаснет."
        }
        val startText = if (days > 0) StreakStore.dateText(s.startDay) else "—"
        val cells = listOf(
            glassCell(a, "Начало серии", startText, main, soft),
            glassCell(a, "Последнее продление", lastText.replaceFirstChar { it.uppercase() }, main, soft),
            glassCell(a, "Рекорд", StreakStore.daysLabel(s.best), main, soft),
            glassCell(a, "Всего дней вместе", maxOf(s.total, s.best).toString(), main, soft)
        )
        for (r in 0..1) {
            col.addView(glassRow(a, cells[r * 2], cells[r * 2 + 1]),
                LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(if (r == 0) 16 else 8) })
        }
        col.addView(label(a, hint, 13f, soft).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(14) })
        if (isAdminUser()) {
            col.addView(
                pill(a, "🛠 Восстановить огонёк у обоих", true, main) { restoreDialog(h, s) },
                LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(14) }
            )
        }
        val title = if (s.name.isEmpty()) "Серия" else "Серия с " + s.name
        val shown = MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)
            .setTitle(title)
            .setView(ScrollView(a).apply { addView(col) })
            .setPositiveButton("К списку") { _, _ -> showList(h) }
            .setNegativeButton("Закрыть", null)
            .setNeutralButton("Удалить") { _, _ -> confirmDelete(h, s) }
            .show()
        detailDlg = shown
        startTicker(shown) {
            val cur = StreakStore.all(sp(a)).firstOrNull { it.uid == uid } ?: s
            fillCountdown(cdTitle, cd, cur, main, soft)
        }
    }
    private fun confirmDelete(h: Holder, s: StreakStore.Streak) {
        val a = h.activity
        if (a.isFinishing) return
        MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)
            .setTitle("Удалить огонёк?")
            .setMessage("Общая серия " + (if (s.name.isEmpty()) "" else "с " + s.name + " ") +
                    "будет удалена у обоих вместе с рекордом.")
            .setPositiveButton("Удалить") { _, _ ->
                StreakStore.remove(sp(a), s.uid)
                update()
                h.onChanged()
                showList(h)
            }
            .setNegativeButton("Отмена") { _, _ -> showDetail(h, s.uid) }
            .show()
    }

    private fun isAdminUser(): Boolean {
        val u = try {
            com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        } catch (e: Exception) {
            null
        }
        return BuildConfig.ADMIN_UID.isNotEmpty() && u != null && u == BuildConfig.ADMIN_UID
    }

    private fun restoreDialog(h: Holder, s: StreakStore.Streak) {
        val a = h.activity
        if (a.isFinishing || !isAdminUser()) return
        val t = StreakStore.today()
        val def = maxOf(s.best, s.current(t), 1).coerceAtMost(999)
        val input = android.widget.EditText(a).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(def.toString())
            setSelection(text.length)
        }
        val box = FrameLayout(a).apply {
            setPadding(a.dp(22), a.dp(8), a.dp(22), 0)
            addView(input, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)
            .setTitle("Восстановить огонёк")
            .setMessage(
                "Длина серии (дней). Огонёк общий, поэтому восстановится сразу у обоих. " +
                        "Если он погас — оживёт до конца сегодняшнего дня. Рекорд сейчас: " +
                        StreakStore.daysLabel(s.best) + "."
            )
            .setView(box)
            .setPositiveButton("Восстановить") { _, _ ->
                val n = input.text.toString().trim().toIntOrNull() ?: 0
                if (n < 1 || n > 999) {
                    android.widget.Toast.makeText(a, "Введи число от 1 до 999", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    StreakStore.restore(s.uid, n) { err ->
                        a.runOnUiThread {
                            if (a.isFinishing) return@runOnUiThread
                            if (err == null) {
                                android.widget.Toast.makeText(a, "Огонёк восстановлен у обоих", android.widget.Toast.LENGTH_SHORT).show()
                                detailDlg?.dismiss()
                                update()
                                h.onChanged()
                                showDetail(h, s.uid)
                            } else {
                                android.widget.Toast.makeText(a, err, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

}
