#!/bin/sh
# Общие огоньки (один на двоих, с запросом другу) + предпросмотр огонька по дням.
# Запуск из корня проекта:  sh duo_streaks.sh
set -e

ROOT="${1:-$(pwd)}"
SRC="$ROOT/app/src/main/java/com/melnikgames/rave"
RES="$ROOT/app/src/main/res/values/strings_tutorial.xml"

if [ ! -f "$SRC/StreakStore.kt" ] || [ ! -f "$SRC/StreakUi.kt" ]; then
  echo "Не найден проект. Запустите из корня проекта или передайте путь: sh duo_streaks.sh /путь/к/проекту"
  exit 1
fi

echo "Пишу StreakStore.kt ..."
cat > "$SRC/StreakStore.kt" <<'KT_EOF'
package com.melnikgames.rave

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Общие огоньки: ОДИН огонёк на двоих.
 *
 * Firebase Realtime Database:
 *   duoReq/{кому}/{от кого}   = {name, ts}              запрос на создание огонька
 *   duoIdx/{мой uid}/{друг}   = {name}                  мой список (ожидающие и активные)
 *   duoPairs/{пара}           = {a, b, days, start, last, best, total}   общий огонёк
 * пара = два uid по алфавиту через "_".
 * Огонёк активен, когда существует duoPairs/{пара}; пока друг не принял запрос — «ожидает».
 * «День» = epochDay по локальной дате (через UTC-календарь, без java.time).
 */
object StreakStore {

    private const val LEGACY_KEY = "streaks_json"

    val MILESTONES = intArrayOf(3, 6, 10, 15, 22, 30)

    data class Streak(
        val uid: String,
        val name: String,
        val days: Int,
        val startDay: Long,
        val lastDay: Long,
        val best: Int,
        val total: Int = 0
    ) {
        /** Серия жива, пока с последнего дня прошло не больше 1 дня. */
        fun alive(today: Long): Boolean = lastDay > 0L && today - lastDay <= 1L
        fun current(today: Long): Int = if (alive(today)) days else 0

        /** Был ли засчитан день в последней серии (серия идёт без пропусков). */
        fun ranDay(day: Long): Boolean = startDay > 0L && day in startDay..lastDay
    }

    fun epochDay(ms: Long): Long {
        val local = Calendar.getInstance().apply { timeInMillis = ms }
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                local.get(Calendar.YEAR),
                local.get(Calendar.MONTH),
                local.get(Calendar.DAY_OF_MONTH)
            )
        }
        return utc.timeInMillis / 86_400_000L
    }

    fun today(): Long = epochDay(System.currentTimeMillis())

    fun dateText(day: Long): String {
        if (day <= 0L) return "—"
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = day * 86_400_000L
        }
        return String.format(
            Locale.getDefault(), "%02d.%02d.%04d",
            c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.YEAR)
        )
    }

    /** «1 день», «3 дня», «7 дней». */
    fun daysLabel(days: Int): String = when {
        days % 10 == 1 && days % 100 != 11 -> "$days день"
        days % 10 in 2..4 && days % 100 !in 12..14 -> "$days дня"
        else -> "$days дней"
    }

    // ---------------------------------------------------------- затухание

    /** Момент (мс), когда серия погаснет: локальная полночь начала дня last+2. */
    fun fadeAt(lastDay: Long): Long {
        if (lastDay <= 0L) return 0L
        val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = lastDay * 86_400_000L
        }
        val c = Calendar.getInstance().apply {
            clear()
            set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
            add(Calendar.DAY_OF_MONTH, 2)
        }
        return c.timeInMillis
    }

    /** Сколько миллисекунд осталось до затухания. */
    fun leftMs(s: Streak): Long =
        (fadeAt(s.lastDay) - System.currentTimeMillis()).coerceAtLeast(0L)

    /** «1 д 5 ч 12 мин», «3 ч 07 мин 25 с», «меньше минуты». */
    fun leftText(ms: Long, seconds: Boolean): String {
        val total = ms / 1000L
        val d = total / 86_400L
        val h = (total % 86_400L) / 3_600L
        val m = (total % 3_600L) / 60L
        val sec = total % 60L
        if (!seconds && total < 60L) return "меньше минуты"
        val sb = StringBuilder()
        if (d > 0L) sb.append(d).append(" д ")
        if (d > 0L || h > 0L) sb.append(h).append(" ч ")
        sb.append(m).append(" мин")
        if (seconds && d == 0L) sb.append(" ").append(sec).append(" с")
        return sb.toString()
    }

    // ---------------------------------------------------------- ранги

    fun rankName(days: Int): String = when {
        days >= 30 -> "Легенда"
        days >= 22 -> "Вулкан"
        days >= 15 -> "Пожар"
        days >= 10 -> "Костёр"
        days >= 6 -> "Пламя"
        days >= 3 -> "Огонёк"
        days >= 1 -> "Искра"
        else -> "Не горит"
    }

    fun nextMilestone(days: Int): Int? = MILESTONES.firstOrNull { it > days }

    fun prevMilestone(days: Int): Int = MILESTONES.lastOrNull { it <= days } ?: 0

    // ---------------------------------------------------------- Firebase

    private val lock = Any()

    /** friendUid -> общий активный огонёк. */
    private val pairs = LinkedHashMap<String, Streak>()

    /** friendUid -> имя (мой список: и ожидающие, и активные). */
    private val friends = LinkedHashMap<String, String>()

    /** fromUid -> имя: входящие запросы. */
    private val incoming = LinkedHashMap<String, String>()

    private val pairRefs = HashMap<String, Pair<DatabaseReference, ValueEventListener>>()

    private var idxLoaded = false
    private var curUid: String? = null
    private var idxRef: DatabaseReference? = null
    private var idxListener: ValueEventListener? = null
    private var reqRef: DatabaseReference? = null
    private var reqListener: ValueEventListener? = null
    private var authListener: FirebaseAuth.AuthStateListener? = null

    /** Вызывается (в основном потоке), когда что-то изменилось. */
    var onChange: (() -> Unit)? = null

    fun pairId(a: String, b: String): String = if (a < b) a + "_" + b else b + "_" + a

    private fun pairRef(pid: String): DatabaseReference =
        Fb.db.getReference("duoPairs").child(pid)

    fun start(ctx: Context) {
        if (authListener != null) return
        val app = ctx.applicationContext
        val l = FirebaseAuth.AuthStateListener { a ->
            val u = a.currentUser?.uid
            if (u == null) detach() else attach(u, app)
        }
        authListener = l
        FirebaseAuth.getInstance().addAuthStateListener(l)
    }

    private fun attach(uid: String, app: Context) {
        if (uid == curUid && idxListener != null) return
        detach()
        curUid = uid

        // старые локальные огоньки больше не используются
        try {
            app.getSharedPreferences("rave_prefs", Context.MODE_PRIVATE)
                .edit().remove(LEGACY_KEY).apply()
        } catch (e: Exception) {
        }

        val ir = Fb.db.getReference("duoIdx").child(uid)
        val il = valueListener(onError = { _ -> }) { snap -> onIdx(uid, snap) }
        idxRef = ir
        idxListener = il
        ir.addValueEventListener(il)

        val rr = Fb.db.getReference("duoReq").child(uid)
        val rl = valueListener(onError = { _ -> }) { snap ->
            synchronized(lock) {
                incoming.clear()
                for (c in snap.children) {
                    val k = c.key ?: continue
                    incoming[k] = c.str("name")
                }
            }
            onChange?.invoke()
        }
        reqRef = rr
        reqListener = rl
        rr.addValueEventListener(rl)
    }

    private fun detach() {
        val ir = idxRef
        val il = idxListener
        if (ir != null && il != null) ir.removeEventListener(il)
        val rr = reqRef
        val rl = reqListener
        if (rr != null && rl != null) rr.removeEventListener(rl)
        for ((_, v) in pairRefs) v.first.removeEventListener(v.second)
        pairRefs.clear()
        idxRef = null
        idxListener = null
        reqRef = null
        reqListener = null
        curUid = null
        synchronized(lock) {
            pairs.clear()
            friends.clear()
            incoming.clear()
        }
        idxLoaded = false
        onChange?.invoke()
    }

    private fun onIdx(me: String, snap: DataSnapshot) {
        val seen = HashSet<String>()
        synchronized(lock) {
            friends.clear()
            for (c in snap.children) {
                val k = c.key ?: continue
                friends[k] = c.str("name")
                seen.add(k)
            }
            val gone = pairs.keys.filter { it !in seen }
            for (g in gone) pairs.remove(g)
            for (k in seen) {
                val p = pairs[k]
                if (p != null) pairs[k] = p.copy(name = friends[k] ?: p.name)
            }
        }
        idxLoaded = true

        val drop = pairRefs.keys.filter { it !in seen }
        for (k in drop) {
            val v = pairRefs.remove(k)
            if (v != null) v.first.removeEventListener(v.second)
        }
        for (k in seen) {
            if (pairRefs.containsKey(k)) continue
            val r = pairRef(pairId(me, k))
            val l = valueListener(onError = { _ -> }) { s -> onPair(k, s) }
            pairRefs[k] = Pair(r, l)
            r.addValueEventListener(l)
        }
        onChange?.invoke()
    }

    private fun onPair(friend: String, s: DataSnapshot) {
        synchronized(lock) {
            if (!s.exists()) {
                pairs.remove(friend)
            } else {
                pairs[friend] = Streak(
                    friend,
                    friends[friend] ?: "",
                    s.lng("days").toInt(),
                    s.lng("start"),
                    s.lng("last"),
                    s.lng("best").toInt(),
                    s.lng("total").toInt()
                )
            }
        }
        onChange?.invoke()
    }

    private fun myName(sp: SharedPreferences): String {
        val saved = sp.getString("user_name", null)
        if (!saved.isNullOrBlank()) return saved.take(30)
        val g = try {
            FirebaseAuth.getInstance().currentUser?.displayName
        } catch (e: Exception) {
            null
        }
        return if (!g.isNullOrBlank()) g.trim().take(30) else "Гость"
    }

    // ---------------------------------------------------------- API

    /** Активные общие огоньки: сначала самые длинные живые, потом по дате продления. */
    fun all(sp: SharedPreferences): List<Streak> {
        val t = today()
        val list = synchronized(lock) { ArrayList(pairs.values) }
        return list.sortedWith(
            compareByDescending<Streak> { it.current(t) }.thenByDescending { it.lastDay }
        )
    }

    /** Мои отправленные запросы, на которые друг ещё не ответил: (uid, имя). */
    fun pending(): List<Pair<String, String>> = synchronized(lock) {
        friends.filter { !pairs.containsKey(it.key) }.map { Pair(it.key, it.value) }
    }

    /** Входящие запросы: (uid, имя). */
    fun incoming(): List<Pair<String, String>> = synchronized(lock) {
        incoming.map { Pair(it.key, it.value) }
    }

    /** Все, с кем уже есть огонёк или запрос (в любую сторону). */
    fun known(): Set<String> = synchronized(lock) {
        val s = HashSet<String>()
        s.addAll(friends.keys)
        s.addAll(incoming.keys)
        s
    }

    /**
     * Отправить другу запрос на общий огонёк. Огонёк появится, когда друг примет.
     * Если друг сам уже прислал запрос — просто принимаем его.
     */
    fun add(sp: SharedPreferences, uid: String, name: String, lastTogetherMs: Long) {
        if (uid.isEmpty()) return
        val theirs = synchronized(lock) { incoming[uid] }
        if (theirs != null) {
            accept(sp, uid, theirs.ifEmpty { name }, lastTogetherMs)
            return
        }
        val mine = myName(sp)
        Fb.withUid({ me ->
            val upd = HashMap<String, Any?>()
            upd["duoIdx/$me/$uid/name"] = name
            val req = HashMap<String, Any>()
            req["name"] = mine
            req["ts"] = ServerValue.TIMESTAMP
            upd["duoReq/$uid/$me"] = req
            Fb.db.reference.updateChildren(upd)
        }, { _ -> })
    }

    /** Принять входящий запрос: создаётся общий огонёк. */
    fun accept(sp: SharedPreferences, from: String, fromName: String, lastTogetherMs: Long) {
        if (from.isEmpty()) return
        val together = lastTogetherMs > 0L && epochDay(lastTogetherMs) == today()
        Fb.withUid({ me ->
            val a = if (me < from) me else from
            val b = if (me < from) from else me
            pairRef(pairId(me, from)).runTransaction(object : Transaction.Handler {
                override fun doTransaction(d: MutableData): Transaction.Result {
                    if (d.value == null) {
                        val e = HashMap<String, Any>()
                        e["a"] = a
                        e["b"] = b
                        e["days"] = 0
                        e["start"] = 0L
                        e["last"] = 0L
                        e["best"] = 0
                        e["total"] = 0
                        d.value = e
                    }
                    return Transaction.success(d)
                }

                override fun onComplete(
                    error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?
                ) {
                    if (error != null) return
                    val upd = HashMap<String, Any?>()
                    upd["duoIdx/$me/$from/name"] = fromName
                    upd["duoReq/$me/$from"] = null
                    Fb.db.reference.updateChildren(upd).addOnSuccessListener {
                        if (together) touch(sp, from)
                    }
                }
            })
        }, { _ -> })
    }

    /**
     * Удалить огонёк у обоих / отменить свой запрос / отклонить чужой.
     */
    fun remove(sp: SharedPreferences, uid: String) {
        synchronized(lock) {
            pairs.remove(uid)
            friends.remove(uid)
            incoming.remove(uid)
        }
        onChange?.invoke()
        Fb.withUid({ me ->
            val upd = HashMap<String, Any?>()
            upd["duoPairs/" + pairId(me, uid)] = null
            upd["duoIdx/$me/$uid"] = null
            upd["duoIdx/$uid/$me"] = null
            upd["duoReq/$me/$uid"] = null
            upd["duoReq/$uid/$me"] = null
            Fb.db.reference.updateChildren(upd)
        }, { _ -> })
    }

    /** Вызывается из Store.addTogether: +1 день общего огонька (раз в сутки). */
    fun touch(sp: SharedPreferences, uid: String) {
        if (uid.isEmpty()) return
        val today = today()
        synchronized(lock) {
            if (idxLoaded && !friends.containsKey(uid)) return
            val c = pairs[uid]
            if (c != null && c.lastDay >= today) return
        }
        Fb.withUid({ me ->
            pairRef(pairId(me, uid)).runTransaction(object : Transaction.Handler {
                override fun doTransaction(d: MutableData): Transaction.Result {
                    // нет данных -> ничего не меняем, сервер перепроверит и вызовет повторно
                    val m = d.value as? Map<*, *> ?: return Transaction.success(d)
                    val last = (m["last"] as? Number)?.toLong() ?: 0L
                    if (last >= today) return Transaction.success(d)
                    val days = (m["days"] as? Number)?.toInt() ?: 0
                    val best = (m["best"] as? Number)?.toInt() ?: 0
                    val total = (m["total"] as? Number)?.toInt() ?: days
                    var start = (m["start"] as? Number)?.toLong() ?: 0L
                    val nd: Int
                    if (last == 0L || today - last > 1L) {
                        nd = 1
                        start = today
                    } else {
                        nd = days + 1
                    }
                    d.child("days").value = nd
                    d.child("start").value = start
                    d.child("last").value = today
                    d.child("best").value = maxOf(best, nd)
                    d.child("total").value = total + 1
                    return Transaction.success(d)
                }

                override fun onComplete(
                    error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?
                ) {
                }
            })
        }, { _ -> })
    }
}
KT_EOF

echo "Пишу StreakUi.kt ..."
cat > "$SRC/StreakUi.kt" <<'KT_EOF'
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

/**
 * Карточка «Стрик» на главном экране: поверх cardStatFriends рисуется оверлей.
 * Огонёк общий для двоих: создаётся после того, как друг принял запрос.
 * Тап -> список (запросы, огоньки, ожидающие) -> тап по огоньку -> подробности
 * (таймер, ранг, прогресс, 14 дней, предпросмотр огонька по дням).
 */
object StreakUi {

    private const val TAG = "streak_overlay"
    private const val STREAKS_KEY = "streaks_json"
    private const val CARD_TICK_MS = 30_000L

    private val HOT = 0xFFFF8A2B.toInt()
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

    private var watchedPrefs: SharedPreferences? = null
    private var watcher: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private fun sp(c: Context) = c.getSharedPreferences("rave_prefs", Context.MODE_PRIVATE)

    private fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ install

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
            textSize = 18f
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

    /** Перерисовать карточку. */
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

        h.flameBox.removeAllViews()
        h.flameBox.addView(
            fire(a, 52, anyAlive, true, FlameView.rankOf(top)).apply {
                layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
            }
        )
        layoutFlame(h)

        StreakCardStyle.apply(h.root, anyAlive)

        h.big.visibility = if (empty) View.GONE else View.VISIBLE
        h.big.text = top.toString()

        val urgent = list.filter { it.alive(t) && it.lastDay < t }
        val bigCap = empty || inc.isNotEmpty()
        h.caption.textSize = if (bigCap) 15f else 12f
        h.caption.setTypeface(null, if (bigCap) Typeface.BOLD else Typeface.NORMAL)
        h.caption.text = when {
            inc.isNotEmpty() -> "Запрос огонька · " + inc[0].second.ifEmpty { "друг" }
            urgent.isNotEmpty() ->
                "Погаснет через " + StreakStore.leftText(urgent.minOf { StreakStore.leftMs(it) }, false)
            empty && out.isNotEmpty() -> "Ждём ответа друга"
            empty -> "Добавить друга"
            list.size == 1 -> "Стрик · " + list[0].name
            else -> "Стрики · " + list.size
        }
    }

    // ------------------------------------------------------------------ helpers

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
        else -> "Продлите сегодня · " + StreakStore.leftText(StreakStore.leftMs(s), true)
    }

    private fun alert(a: Activity, title: String, msg: String, onOk: (() -> Unit)? = null) {
        if (a.isFinishing) return
        MaterialAlertDialogBuilder(a)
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

    // ------------------------------------------------------------------ list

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
                "Пока нет огоньков. Отправьте запрос другу, с которым смотрите вместе: " +
                "когда он согласится, у вас появится один общий огонёк. " +
                "Серия растёт, пока вы смотрите хотя бы раз в день.", 14f, soft))
        } else {
            // входящие запросы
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

            // активные общие огоньки
            for (s in list) {
                val row = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, a.dp(8), 0, a.dp(8))
                    setBackgroundResource(tv.resourceId)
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
                col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }

            // отправленные запросы
            for ((uid, name) in out) {
                val row = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, a.dp(8), 0, a.dp(8))
                    setBackgroundResource(tv.resourceId)
                    isClickable = true
                    alpha = 0.8f
                    setOnClickListener {
                        MaterialAlertDialogBuilder(a)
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
                col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }

        val sv = ScrollView(a).apply { addView(col) }
        val shown = MaterialAlertDialogBuilder(a)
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

    // ------------------------------------------------------------------ add friend

    private fun pickFriend(h: Holder) {
        val a = h.activity
        if (a.isFinishing) return
        val have = StreakStore.known()
        val all = h.partners().filter { it.first.isNotEmpty() }.sortedByDescending { it.third }

        if (all.isEmpty()) {
            alert(a, "Стрик",
                "Сначала посмотрите видео вместе с кем-нибудь — после этого можно будет предложить общий огонёк.") {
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
        MaterialAlertDialogBuilder(a)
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

    // ------------------------------------------------------------------ detail

    private fun fillCountdown(title: TextView, cd: TextView, s: StreakStore.Streak, main: Int, soft: Int) {
        val t = StreakStore.today()
        if (!s.alive(t)) {
            title.text = if (s.lastDay == 0L) "Серия не начата" else "Серия угасла"
            title.setTextColor(soft)
            cd.visibility = View.GONE
            return
        }
        cd.visibility = View.VISIBLE
        val need = s.lastDay < t
        title.text = if (need) "Продлите сегодня! До затухания" else "До затухания"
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

    /** Предпросмотр: каким станет огонёк на выбранный день (1..30). */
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

        val lbl = label(a, "", 15f, main, true).apply { gravity = Gravity.CENTER }
        val dt = label(a, "", 12f, soft).apply { gravity = Gravity.CENTER }
        box.addView(lbl, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(4) })
        box.addView(dt, LinearLayout.LayoutParams(MATCH, WRAP).also { it.topMargin = a.dp(2) })

        val sb = SeekBar(a).apply {
            max = 29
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
        for (m in intArrayOf(1, 3, 6, 10, 15, 22, 30)) {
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

        val start = (days + 1).coerceIn(1, 30)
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
        top.addView(fire(a, 64, days > 0, false, FlameView.rankOf(days)))
        top.addView(label(a, days.toString(), 44f, main, true).apply {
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
        val cd = label(a, "", 22f, main, true).apply { gravity = Gravity.CENTER }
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

        // предпросмотр по дням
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

        val title = if (s.name.isEmpty()) "Серия" else "Серия с " + s.name
        val shown = MaterialAlertDialogBuilder(a)
            .setTitle(title)
            .setView(ScrollView(a).apply { addView(col) })
            .setPositiveButton("К списку") { _, _ -> showList(h) }
            .setNegativeButton("Закрыть", null)
            .setNeutralButton("Удалить") { _, _ -> confirmDelete(h, s) }
            .show()

        startTicker(shown) {
            val cur = StreakStore.all(sp(a)).firstOrNull { it.uid == uid } ?: s
            fillCountdown(cdTitle, cd, cur, main, soft)
        }
    }

    private fun confirmDelete(h: Holder, s: StreakStore.Streak) {
        val a = h.activity
        if (a.isFinishing) return
        MaterialAlertDialogBuilder(a)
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
}
KT_EOF

echo "Правлю текст в туториале ..."
if [ -f "$RES" ]; then
  sed -i 's|<item>Смотрите вместе хотя бы раз в день — огонёк растёт.*</item>|<item>Отправьте другу запрос на общий огонёк — после согласия у вас будет один огонёк на двоих. Смотрите вместе хотя бы раз в день, иначе он погаснет. В подробностях можно посмотреть, каким огонёк станет на любой день.</item>|' "$RES" || true
fi

echo "Пишу duo_rules_snippet.json ..."
cat > "$ROOT/duo_rules_snippet.json" <<'JSON_EOF'
{
  "duoReq": {
    "$to": {
      ".read": "auth != null && auth.uid === $to",
      "$from": {
        ".read": "auth != null && (auth.uid === $to || auth.uid === $from)",
        ".write": "auth != null && (auth.uid === $to || auth.uid === $from)"
      }
    }
  },
  "duoIdx": {
    "$uid": {
      ".read": "auth != null && auth.uid === $uid",
      "$friend": {
        ".write": "auth != null && (auth.uid === $uid || auth.uid === $friend)"
      }
    }
  },
  "duoPairs": {
    "$pair": {
      ".read": "auth != null && $pair.contains(auth.uid)",
      ".write": "auth != null && $pair.contains(auth.uid)"
    }
  }
}
JSON_EOF

echo ""
echo "Готово."
echo "ОБЯЗАТЕЛЬНО: вставьте содержимое duo_rules_snippet.json внутрь \"rules\" в database.rules.json"
echo "и задеплойте правила (firebase deploy --only database), иначе запросы не заработают."
echo "Затем соберите проект в AndroidIDE."
