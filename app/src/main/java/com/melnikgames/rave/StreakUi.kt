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
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import java.lang.ref.WeakReference
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.Window
import android.view.WindowManager
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
object StreakUi {
    private const val TAG = "streak_overlay"
    private const val STREAKS_KEY = "streaks_json"
    private const val CARD_TICK_MS = 30_000L
    private val HOT = 0xFFEC4899.toInt()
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
    private var detailDlg: Dialog? = null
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
            fire(a, 52, anyAlive, false, FlameView.rankOf(top)).apply {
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
            loading -> "Загружаем..."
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
    private fun onSurface(c: Context): Int = ContextCompat.getColor(c, R.color.nm_text)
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
        NearlyBuilder(a)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Понятно") { _, _ -> onOk?.invoke() }
            .show()
    }
    private fun startTicker(d: Dialog, block: () -> Unit) {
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
            setTextColor(if (fill) 0xFFF5F3FF.toInt() else main)
            setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8))
            background = GradientDrawable().apply {
                cornerRadius = a.dp(14).toFloat()
                setColor(if (fill) HOT else ColorUtils.setAlphaComponent(main, 30))
            }
            isClickable = true
            setOnClickListener { onClick() }
        }
    private fun clr(c: Context, id: Int): Int = ContextCompat.getColor(c, id)
    private fun rippleBg(): Drawable =
        RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, ColorDrawable(0xFFFFFFFF.toInt()))
    private fun hairline(c: Context): View =
        View(c).apply { setBackgroundColor(clr(c, R.color.nm_stroke)) }
    private fun rnd(c: Context, dp: Int, color: Int) = GradientDrawable().apply {
        cornerRadius = c.dp(dp).toFloat()
        setColor(color)
    }
    private fun lpx(
        c: Context, w: Int = MATCH, h: Int = WRAP,
        top: Int = 0, left: Int = 0, right: Int = 0, wt: Float = 0f
    ) = LinearLayout.LayoutParams(w, h, wt).also {
        it.topMargin = c.dp(top)
        it.leftMargin = c.dp(left)
        it.rightMargin = c.dp(right)
    }
    private fun line1(a: Activity, text: String, size: Float, color: Int, bold: Boolean = false) =
        label(a, text, size, color, bold).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
    private fun tapRow(a: Activity, l: Int, t: Int, r: Int, b: Int, onClick: () -> Unit) =
        LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(l), a.dp(t), a.dp(r), a.dp(b))
            background = rippleBg()
            isClickable = true
            setOnClickListener { onClick() }
        }
    private fun sheet(a: Activity, header: View, content: View, footer: View?): Dialog {
        val dlg = Dialog(a)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                val r = a.dp(26).toFloat()
                setCornerRadii(floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f))
                setColor(clr(a, R.color.nm_surface))
            }
        }
        val maxH = (a.resources.displayMetrics.heightPixels * 0.66f).toInt()
        val sc = object : ScrollView(a) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(
                    widthMeasureSpec,
                    View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
                )
            }
        }
        sc.isVerticalScrollBarEnabled = false
        sc.overScrollMode = View.OVER_SCROLL_NEVER
        sc.addView(content)
        root.addView(header, lpx(a))
        root.addView(sc, lpx(a))
        if (footer != null) root.addView(footer, lpx(a))
        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(MATCH, WRAP)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
        }
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                root.translationY = root.height.toFloat()
                root.animate()
                    .translationY(0f)
                    .setDuration(280L)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
                return true
            }
        })
        dlg.show()
        return dlg
    }
    private fun sheetHeader(a: Activity, title: String, right: String, onRight: () -> Unit): View =
        LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(22), a.dp(18), a.dp(10), a.dp(4))
            addView(
                line1(a, title, 26f, clr(a, R.color.nm_text), true).apply { letterSpacing = -0.02f },
                lpx(a, 0, wt = 1f)
            )
            addView(
                label(a, right, 14f, clr(a, R.color.nm_text_dim)).apply {
                    gravity = Gravity.CENTER
                    setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
                    background = rippleBg()
                    isClickable = true
                    setOnClickListener { onRight() }
                },
                lpx(a, WRAP)
            )
        }
    private fun primaryButton(a: Activity, text: String, onClick: () -> Unit): TextView =
        TextView(a).apply {
            this.text = text
            textSize = 16f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(clr(a, R.color.nm_on_accent))
            background = RippleDrawable(
                ColorStateList.valueOf(0x33000000),
                GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(clr(a, R.color.nm_accent), clr(a, R.color.nm_pink))
                ).apply { cornerRadius = a.dp(16).toFloat() },
                null
            )
            isClickable = true
            setOnClickListener { onClick() }
        }
    private fun textBtn(
        a: Activity, text: String, color: Int, bold: Boolean, padH: Int, onClick: () -> Unit
    ): TextView =
        TextView(a).apply {
            this.text = text
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(a.dp(padH), a.dp(11), a.dp(padH), a.dp(11))
            background = rippleBg()
            isClickable = true
            setOnClickListener { onClick() }
        }
    private fun streakRow(
        a: Activity, s: StreakStore.Streak, t: Long,
        subs: ArrayList<Pair<TextView, StreakStore.Streak>>, onClick: () -> Unit
    ): View {
        val alive = s.alive(t)
        val txt = clr(a, R.color.nm_text)
        val dim = clr(a, R.color.nm_text_dim)
        val row = tapRow(a, 22, 14, 22, 14, onClick)
        row.addView(
            TextView(a).apply {
                text = s.current(t).toString()
                textSize = 38f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (alive) txt else dim)
                includeFontPadding = false
                letterSpacing = -0.03f
                minWidth = a.dp(64)
            },
            lpx(a, WRAP)
        )
        val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        info.addView(line1(a, s.name.ifEmpty { "Без имени" }, 16f, txt, true))
        val sub = label(a, statusShort(s, t), 12f, dim)
        subs.add(Pair(sub, s))
        info.addView(sub, lpx(a, top = 2))
        row.addView(info, lpx(a, 0, left = 8, right = 8, wt = 1f))
        row.addView(
            fire(a, 34, alive, false, FlameView.rankOf(s.current(t))),
            lpx(a, a.dp(34), a.dp(34))
        )
        return row
    }
    private fun pendingRow(a: Activity, name: String, onClick: () -> Unit): View {
        val txt = clr(a, R.color.nm_text)
        val dim = clr(a, R.color.nm_text_dim)
        val row = tapRow(a, 22, 14, 22, 14, onClick).apply { alpha = 0.75f }
        row.addView(
            label(a, "…", 30f, dim, true).apply { minWidth = a.dp(64) },
            lpx(a, WRAP)
        )
        val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        info.addView(line1(a, name.ifEmpty { "Без имени" }, 16f, txt, true))
        info.addView(label(a, "Ждём ответа · тап, чтобы отменить", 12f, dim), lpx(a, top = 2))
        row.addView(info, lpx(a, 0, left = 8, wt = 1f))
        return row
    }
    private fun requestRow(a: Activity, name: String, onYes: () -> Unit, onNo: () -> Unit): View {
        val txt = clr(a, R.color.nm_text)
        val dim = clr(a, R.color.nm_text_dim)
        val acc = clr(a, R.color.nm_accent)
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(a.dp(22), a.dp(14), a.dp(22), a.dp(10))
        }
        row.addView(View(a).apply { setBackgroundColor(acc) }, lpx(a, a.dp(3), MATCH, right = 14))
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        body.addView(
            label(a, (if (name.isEmpty()) "Друг" else name) + " зовёт в общий огонёк", 16f, txt, true)
        )
        body.addView(
            label(a, "Один на двоих: растёт, когда смотрите вместе.", 12f, dim),
            lpx(a, top = 2)
        )
        val btns = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(textBtn(a, "Принять", acc, true, 0, onYes), lpx(a, WRAP))
        btns.addView(textBtn(a, "Отклонить", dim, false, 14, onNo), lpx(a, WRAP, left = 14))
        body.addView(btns, lpx(a, WRAP, top = 4))
        row.addView(body, lpx(a, 0, wt = 1f))
        return row
    }
    private fun showList(h: Holder) {
        val a = h.activity
        if (a.isFinishing) return
        val t = StreakStore.today()
        val list = StreakStore.all(sp(a))
        val inc = StreakStore.incoming()
        val out = StreakStore.pending()
        val dim = clr(a, R.color.nm_text_dim)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, a.dp(4), 0, a.dp(8))
        }
        var dlg: Dialog? = null
        val subs = ArrayList<Pair<TextView, StreakStore.Streak>>()
        fun add(v: View) {
            if (col.childCount > 0) col.addView(hairline(a), lpx(a, h = 1, left = 22, right = 22))
            col.addView(v, lpx(a))
        }
        if (list.isEmpty() && inc.isEmpty() && out.isEmpty()) {
            col.addView(label(a,
                "Пока пусто. Отправь запрос другу, с которым смотрите вместе: " +
                    "когда он согласится, появится один общий огонёк. " +
                    "Серия растёт, пока вы смотрите хотя бы раз в день.", 14f, dim).apply {
                setPadding(a.dp(22), a.dp(8), a.dp(22), a.dp(8))
                setLineSpacing(0f, 1.15f)
            })
        } else {
            for ((uid, name) in inc) {
                add(requestRow(a, name, {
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
                }))
            }
            for (s in list) {
                add(streakRow(a, s, t, subs) {
                    dlg?.dismiss()
                    showDetail(h, s.uid)
                })
            }
            for ((uid, name) in out) {
                add(pendingRow(a, name) {
                    NearlyBuilder(a)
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
                })
            }
        }
        val header = sheetHeader(a, "Наши огоньки", "Закрыть") { dlg?.dismiss() }
        val footer = FrameLayout(a).apply {
            setPadding(a.dp(20), a.dp(10), a.dp(20), a.dp(20))
            addView(
                primaryButton(a, "Добавить друга") {
                    dlg?.dismiss()
                    pickFriend(h)
                },
                FrameLayout.LayoutParams(MATCH, a.dp(52))
            )
        }
        val shown = sheet(a, header, col, footer)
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
        NearlyBuilder(a)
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
    private fun thinBar(c: Context, frac: Float, track: Int, fill: Int): View =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 1f
            background = rnd(c, 2, track)
            val f = frac.coerceIn(0f, 1f)
            if (f > 0f) addView(View(c).apply { background = rnd(c, 2, fill) }, lpx(c, 0, MATCH, wt = f))
        }
    private fun strip(a: Activity, s: StreakStore.Streak, t: Long, on: Int, off: Int): View =
        LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            for (j in 13 downTo 0) {
                addView(
                    View(a).apply { background = rnd(a, 4, if (s.ranDay(t - j)) on else off) },
                    lpx(a, 0, a.dp(26), left = if (j == 13) 0 else 4, wt = 1f)
                )
            }
        }
    private fun statRow(a: Activity, k: String, v: String, dim: Int, txt: Int): View =
        LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, a.dp(12), 0, a.dp(12))
            addView(label(a, k, 14f, dim), lpx(a, 0, wt = 1f))
            addView(line1(a, v, 14f, txt, true))
        }
    private fun preview(
        a: Activity, s: StreakStore.Streak, t: Long, days: Int, txt: Int, dim: Int, acc: Int
    ): View {
        val alive = s.alive(t)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val flame = fire(a, 72, true, false, 1)
        box.addView(flame, lpx(a, a.dp(72), a.dp(72), top = 4))
        val lbl = RollText(a, 15f, txt)
        val dt = label(a, "", 12f, dim).apply { gravity = Gravity.CENTER }
        box.addView(lbl, lpx(a, top = 4))
        box.addView(dt, lpx(a, top = 2))
        val sb = SeekBar(a).apply {
            max = 89
            progressTintList = ColorStateList.valueOf(acc)
            thumbTintList = ColorStateList.valueOf(acc)
        }
        box.addView(sb, lpx(a, top = 6))
        val chips = ArrayList<Pair<Int, TextView>>()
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
            for ((m, tv) in chips) tv.setTextColor(if (m == d) acc else dim)
        }
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in intArrayOf(1, 3, 6, 10, 15, 22, 30, 40, 50, 60, 75, 90)) {
            val tv = TextView(a).apply {
                text = m.toString()
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(dim)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, a.dp(8), 0, a.dp(8))
                background = rippleBg()
                isClickable = true
                setOnClickListener { sb.progress = m - 1 }
            }
            chips.add(Pair(m, tv))
            row.addView(tv, lpx(a, 0, wt = 1f))
        }
        box.addView(row, lpx(a, top = 2))
        box.addView(label(a, "Даты — если смотреть вместе каждый день", 11f, dim).apply {
            gravity = Gravity.CENTER
        }, lpx(a, top = 4))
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
    private fun showDetail(h: Holder, uid: String) {
        val a = h.activity
        if (a.isFinishing) return
        val s = StreakStore.all(sp(a)).firstOrNull { it.uid == uid } ?: return
        val t = StreakStore.today()
        val days = s.current(t)
        val txt = clr(a, R.color.nm_text)
        val dim = clr(a, R.color.nm_text_dim)
        val acc = clr(a, R.color.nm_accent)
        fun lp(top: Int, hh: Int = WRAP) = lpx(a, h = hh, top = top, left = 22, right = 22)
        var dlg: Dialog? = null
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, a.dp(6))
        }
        val hero = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val big = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        big.addView(TextView(a).apply {
            text = days.toString()
            textSize = 72f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txt)
            includeFontPadding = false
            letterSpacing = -0.04f
            maxLines = 1
        })
        big.addView(
            label(a, StreakStore.rankName(days), 15f,
                FlameView.rankColor(FlameView.rankOf(days)), true),
            lpx(a, WRAP, top = 6)
        )
        big.addView(label(a, "Общий огонёк на двоих", 12f, dim), lpx(a, WRAP, top = 2))
        hero.addView(big, lpx(a, 0, wt = 1f))
        hero.addView(
            fire(a, 96, days > 0, false, FlameView.rankOf(days)),
            lpx(a, a.dp(96), a.dp(96))
        )
        col.addView(hero, lp(8))
        val cdTitle = label(a, "", 12f, dim)
        val cd = RollText(a, 28f, txt).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
        col.addView(cdTitle, lp(22))
        col.addView(cd, lp(2))
        fillCountdown(cdTitle, cd, s, txt, dim)
        val next = StreakStore.nextMilestone(days)
        val prev = StreakStore.prevMilestone(days)
        val rankRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        rankRow.addView(
            label(a, if (next == null) "Высший ранг достигнут"
            else "До ранга «" + StreakStore.rankName(next) + "»", 12f, dim),
            lpx(a, 0, wt = 1f)
        )
        if (next != null) {
            rankRow.addView(label(a, "ещё " + StreakStore.daysLabel(next - days), 12f, txt, true))
        }
        col.addView(rankRow, lp(22))
        val frac = if (next == null) 1f else (days - prev).toFloat() / (next - prev).toFloat()
        col.addView(thinBar(a, frac, ColorUtils.setAlphaComponent(txt, 40), acc), lp(8, a.dp(4)))
        col.addView(label(a, "Последние 14 дней", 12f, dim), lp(24))
        col.addView(strip(a, s, t, acc, ColorUtils.setAlphaComponent(txt, 36)), lp(8))
        val cap = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        cap.addView(label(a, "14 дней назад", 11f, dim), lpx(a, 0, wt = 1f))
        cap.addView(label(a, "сегодня", 11f, dim))
        col.addView(cap, lp(6))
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
        val rows = listOf(
            Pair("Начало серии", startText),
            Pair("Последнее продление", lastText.replaceFirstChar { it.uppercase() }),
            Pair("Рекорд", StreakStore.daysLabel(s.best)),
            Pair("Всего дней вместе", maxOf(s.total, s.best).toString())
        )
        val stats = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        for ((i, r) in rows.withIndex()) {
            if (i > 0) stats.addView(hairline(a), lpx(a, h = 1))
            stats.addView(statRow(a, r.first, r.second, dim, txt), lpx(a))
        }
        col.addView(hairline(a), lp(20, 1))
        col.addView(stats, lp(0))
        col.addView(hairline(a), lp(0, 1))
        col.addView(label(a, hint, 13f, dim).apply { setLineSpacing(0f, 1.15f) }, lp(14))
        val pv = preview(a, s, t, days, txt, dim, acc).apply { visibility = View.GONE }
        val pvState = label(a, "Показать", 13f, acc, true)
        val pvRow = tapRow(a, 0, 12, 0, 12) {
            val open = pv.visibility != View.VISIBLE
            pv.visibility = if (open) View.VISIBLE else View.GONE
            pvState.text = if (open) "Скрыть" else "Показать"
        }
        pvRow.addView(label(a, "Каким станет огонёк", 14f, txt), lpx(a, 0, wt = 1f))
        pvRow.addView(pvState)
        col.addView(pvRow, lp(8))
        col.addView(pv, lp(0))
        if (isAdminUser()) {
            col.addView(
                textBtn(a, "Восстановить огонёк у обоих", acc, true, 0) { restoreDialog(h, s) }.apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                },
                lp(8)
            )
        }
        val header = sheetHeader(a, if (s.name.isEmpty()) "Серия" else s.name, "К списку") {
            dlg?.dismiss()
            showList(h)
        }
        val footer = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(14))
        }
        footer.addView(
            textBtn(a, "Удалить", clr(a, R.color.nm_danger), false, 14) {
                dlg?.dismiss()
                confirmDelete(h, s)
            },
            lpx(a, WRAP)
        )
        footer.addView(View(a), lpx(a, 0, 1, wt = 1f))
        footer.addView(textBtn(a, "Закрыть", txt, true, 14) { dlg?.dismiss() }, lpx(a, WRAP))
        val shown = sheet(a, header, col, footer)
        dlg = shown
        detailDlg = shown
        startTicker(shown) {
            val cur = StreakStore.all(sp(a)).firstOrNull { it.uid == uid } ?: s
            fillCountdown(cdTitle, cd, cur, txt, dim)
        }
    }
    private fun confirmDelete(h: Holder, s: StreakStore.Streak) {
        val a = h.activity
        if (a.isFinishing) return
        NearlyBuilder(a)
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
            setTextColor(0xFFECEAE4.toInt())
            setHintTextColor(0xFF959AA1.toInt())
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            background = GradientDrawable().apply {
                cornerRadius = a.dp(14).toFloat()
                setColor(0xFF1E2226.toInt())
                setStroke(a.dp(1), 0xFF272C31.toInt())
            }
        }
        val box = FrameLayout(a).apply {
            setPadding(a.dp(22), a.dp(8), a.dp(22), 0)
            addView(input, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        NearlyBuilder(a)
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
