#!/bin/bash
# Кладёт StreakMigration.kt, StreakStore.kt, Store.kt в проект Rave.
# Запускать из корня проекта (или положить скрипт в корень и запустить оттуда).
set -e
cd "$(dirname "$0")"

D="app/src/main/java/com/melnikgames/rave"
mkdir -p "$D"

# ============================================================ StreakMigration.kt
cat > "$D/StreakMigration.kt" <<'EOF_STREAK_MIGRATION'
package com.melnikgames.rave

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Одноразовая миграция старых огоньков (streaks/{uid}/{friendUid}) в модель
 * «общий огонёк на двоих» (duoPairs/{a}_{b} + duoIdx/{uid}/{friend}).
 *
 * Запускается из StreakStore.attach() сразу после входа.
 *
 * 1) читает streaks/{uid};
 * 2) для каждой пары проверяет, есть ли уже duoPairs/{pairId} — если есть, НЕ трогает её;
 * 3) одним updateChildren создаёт недостающие duoPairs, свой duoIdx и флаг duoMigrated/{uid};
 * 4) отдельно, «по возможности», пишет duoIdx/{friend}/{uid}, чтобы друг сразу увидел огонёк
 *    (если правила БД не разрешают — не страшно, друг создаст его при своём входе);
 * 5) флаг ставится ТОЛЬКО себе — у друга могут быть свои старые огоньки с другими людьми;
 * 6) старые streaks/ не удаляются.
 */
object StreakMigration {

    private const val KEY_DONE = "streaks_to_duo_done"

    private val running = AtomicBoolean(false)

    private data class PairMig(
        val pairId: String,
        val friend: String,
        val friendName: String,
        val days: Int,
        val start: Long,
        val last: Long,
        val best: Int,
        val total: Int
    )

    private fun mStr(s: DataSnapshot, k: String): String =
        s.child(k).getValue(String::class.java) ?: ""

    private fun mLng(s: DataSnapshot, k: String): Long =
        (s.child(k).value as? Number)?.toLong() ?: 0L

    private fun localDone(sp: SharedPreferences, uid: String): Boolean =
        sp.getBoolean(KEY_DONE + "_" + uid, false)

    private fun setLocalDone(sp: SharedPreferences, uid: String) {
        sp.edit().putBoolean(KEY_DONE + "_" + uid, true).apply()
    }

    /**
     * cb(true)  — миграция выполнена (или уже была);
     * cb(false) — не удалась (нет сети, нет прав и т.п.), повторится при следующем входе;
     * cb(null)  — мигрировать нечего.
     */
    fun runIfNeeded(
        ctx: Context,
        sp: SharedPreferences,
        cb: ((Boolean?) -> Unit)? = null
    ) {
        if (!running.compareAndSet(false, true)) {
            cb?.invoke(false)
            return
        }
        val uid = try {
            FirebaseAuth.getInstance().currentUser?.uid
        } catch (e: Exception) {
            null
        }
        if (uid.isNullOrEmpty()) {
            running.set(false)
            cb?.invoke(false)
            return
        }
        if (localDone(sp, uid)) {
            running.set(false)
            cb?.invoke(true)
            return
        }

        val db = Fb.db

        db.getReference("duoMigrated").child(uid).get()
            .addOnSuccessListener { snap ->
                if (snap.exists() && snap.getValue(Boolean::class.java) == true) {
                    setLocalDone(sp, uid)
                    running.set(false)
                    cb?.invoke(true)
                    return@addOnSuccessListener
                }
                db.getReference("streaks").child(uid).get()
                    .addOnSuccessListener { oldSnap ->
                        if (!oldSnap.exists() || oldSnap.childrenCount == 0L) {
                            db.getReference("duoMigrated").child(uid).setValue(true)
                            setLocalDone(sp, uid)
                            running.set(false)
                            cb?.invoke(null)
                            return@addOnSuccessListener
                        }
                        doMigrate(sp, uid, oldSnap) { ok ->
                            running.set(false)
                            cb?.invoke(ok)
                        }
                    }
                    .addOnFailureListener {
                        running.set(false)
                        cb?.invoke(false)
                    }
            }
            .addOnFailureListener {
                running.set(false)
                cb?.invoke(false)
            }
    }

    private fun doMigrate(
        sp: SharedPreferences,
        me: String,
        oldSnap: DataSnapshot,
        cb: (Boolean) -> Unit
    ) {
        val db = Fb.db

        val pairs = ArrayList<PairMig>()
        for (c in oldSnap.children) {
            val friend = c.key ?: continue
            if (friend.isEmpty() || friend == me) continue
            val days = mLng(c, "days").toInt()
            val last = mLng(c, "last")
            if (days == 0 && last == 0L) continue
            pairs.add(
                PairMig(
                    pairId = if (me < friend) "${me}_$friend" else "${friend}_$me",
                    friend = friend,
                    friendName = mStr(c, "name"),
                    days = days,
                    start = mLng(c, "start"),
                    last = last,
                    best = mLng(c, "best").toInt(),
                    total = mLng(c, "total").toInt()
                )
            )
        }

        if (pairs.isEmpty()) {
            db.getReference("duoMigrated").child(me).setValue(true)
            setLocalDone(sp, me)
            cb(true)
            return
        }

        // Сначала узнаём, какие общие пары уже существуют (их не перезаписываем).
        val left = AtomicInteger(pairs.size)
        val exists = java.util.Collections.synchronizedSet(HashSet<String>())
        val failed = AtomicBoolean(false)

        fun step() {
            if (left.decrementAndGet() != 0) return
            if (failed.get()) cb(false) else writeAll(sp, me, pairs, exists, cb)
        }

        for (p in pairs) {
            db.getReference("duoPairs").child(p.pairId).get()
                .addOnSuccessListener { s ->
                    if (s.exists()) exists.add(p.pairId)
                    step()
                }
                .addOnFailureListener {
                    failed.set(true)
                    step()
                }
        }
    }

    private fun writeAll(
        sp: SharedPreferences,
        me: String,
        pairs: List<PairMig>,
        exists: Set<String>,
        cb: (Boolean) -> Unit
    ) {
        val db = Fb.db
        val myName = myName(sp)
        val upd = HashMap<String, Any?>()
        for (p in pairs) {
            if (p.pairId !in exists) {
                upd["duoPairs/${p.pairId}/a"] = if (me < p.friend) me else p.friend
                upd["duoPairs/${p.pairId}/b"] = if (me < p.friend) p.friend else me
                upd["duoPairs/${p.pairId}/days"] = p.days
                upd["duoPairs/${p.pairId}/start"] = p.start
                upd["duoPairs/${p.pairId}/last"] = p.last
                upd["duoPairs/${p.pairId}/best"] = p.best
                upd["duoPairs/${p.pairId}/total"] = p.total
            }
            upd["duoIdx/$me/${p.friend}/name"] =
                if (p.friendName.isEmpty()) "Гость" else p.friendName
        }
        upd["duoMigrated/$me"] = true

        db.reference.updateChildren(upd)
            .addOnSuccessListener {
                setLocalDone(sp, me)
                cb(true)
                // Для друга — по возможности, отдельно (может не пройти по правилам).
                for (p in pairs) {
                    if (p.pairId in exists) continue
                    db.getReference("duoIdx").child(p.friend).child(me).child("name")
                        .setValue(myName)
                }
            }
            .addOnFailureListener {
                cb(false)
            }
    }

    private fun myName(sp: SharedPreferences): String {
        val saved = sp.getString("user_name", null)
        if (!saved.isNullOrEmpty()) return saved.take(30)
        val g = try {
            FirebaseAuth.getInstance().currentUser?.displayName
        } catch (e: Exception) {
            null
        }
        return if (!g.isNullOrEmpty()) g.trim().take(30) else "Гость"
    }
}
EOF_STREAK_MIGRATION

# ============================================================ StreakStore.kt
cat > "$D/StreakStore.kt" <<'EOF_STREAK_STORE'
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
 *   duoReq/{кому}/{от кого} = { name, ts }         запрос на создание огонька
 *   duoIdx/{мой uid}/{друг} = { name }             мой список (ожидающие и активные)
 *   duoPairs/{пара}         = { a, b, days, start, last, best, total }  общий огонёк
 *   duoMigrated/{uid}       = true                 одноразовая миграция выполнена
 *
 * Пара = два uid по алфавиту через "_".
 * Огонёк активен, когда существует duoPairs/{пара}; пока друг не принял запрос — «ожидает».
 * «День» = epochDay по локальной дате (через UTC-календарь, без java.time).
 *
 * При входе (attach) вызывает StreakMigration.runIfNeeded() — старые streaks/{uid}
 * автоматически конвертируются в duoPairs.
 */
object StreakStore {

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

    fun leftMs(s: Streak): Long =
        (fadeAt(s.lastDay) - System.currentTimeMillis()).coerceAtLeast(0L)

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

    fun pairId(a: String, b: String): String = if (a < b) "${a}_$b" else "${b}_$a"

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

        val sp = app.getSharedPreferences("rave_prefs", Context.MODE_PRIVATE)

        // Миграция старых streaks/{uid} в duoPairs при каждом входе.
        // Если уже выполнена (локальный флаг / duoMigrated) — выходит сразу.
        // Не блокирует подписку; при неудаче повторится при следующем входе.
        StreakMigration.runIfNeeded(app, sp) { ok ->
            if (ok == true) onChange?.invoke()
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
        }
        idxLoaded = true

        // Подписки на пары: для каждого друга, которого видим в duoIdx, слушаем duoPairs.
        for (f in seen) {
            val pid = pairId(me, f)
            if (pairRefs.containsKey(pid)) continue
            val r = pairRef(pid)
            val l = valueListener(onError = { _ -> }) { ps ->
                val s = ps
                if (!s.exists()) return@valueListener
                synchronized(lock) {
                    pairs[f] = Streak(
                        f,
                        friends[f] ?: "",
                        s.lng("days").toInt(),
                        s.lng("start"),
                        s.lng("last"),
                        s.lng("best").toInt(),
                        s.lng("total").toInt()
                    )
                }
                onChange?.invoke()
            }
            r.addValueEventListener(l)
            pairRefs[pid] = Pair(r, l)
        }

        // Убираем слушатели для пар, которых больше нет в индексе.
        val livePids = seen.map { pairId(me, it) }.toSet()
        val deadPids = pairRefs.keys.filter { it !in livePids }
        for (pid in deadPids) {
            pairRefs.remove(pid)?.let { (r, l) -> r.removeEventListener(l) }
        }

        onChange?.invoke()
    }

    private fun myName(sp: SharedPreferences): String {
        val saved = sp.getString("user_name", null)
        if (!saved.isNullOrEmpty()) return saved.take(30)
        val g = try {
            FirebaseAuth.getInstance().currentUser?.displayName
        } catch (e: Exception) {
            null
        }
        return if (!g.isNullOrEmpty()) g.trim().take(30) else "Гость"
    }

    // ---------------------------------------------------------- API

    fun all(sp: SharedPreferences): List<Streak> {
        val t = today()
        val list = synchronized(lock) { ArrayList(pairs.values) }
        return list.sortedWith(
            compareByDescending<Streak> { it.current(t) }.thenByDescending { it.lastDay }
        )
    }

    fun pending(): List<Pair<String, String>> = synchronized(lock) {
        friends.filter { !pairs.containsKey(it.key) }.map { Pair(it.key, it.value) }
    }

    fun incoming(): List<Pair<String, String>> = synchronized(lock) {
        incoming.map { Pair(it.key, it.value) }
    }

    fun known(): Set<String> = synchronized(lock) {
        val s = HashSet<String>()
        s.addAll(friends.keys)
        s.addAll(incoming.keys)
        s
    }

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

    fun remove(sp: SharedPreferences, uid: String) {
        synchronized(lock) {
            pairs.remove(uid)
            friends.remove(uid)
            incoming.remove(uid)
        }
        onChange?.invoke()
        Fb.withUid({ me ->
            val upd = HashMap<String, Any?>()
            upd["duoPairs/${pairId(me, uid)}"] = null
            upd["duoIdx/$me/$uid"] = null
            upd["duoIdx/$uid/$me"] = null
            upd["duoReq/$me/$uid"] = null
            upd["duoReq/$uid/$me"] = null
            Fb.db.reference.updateChildren(upd)
        }, { _ -> })
    }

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
EOF_STREAK_STORE

# ============================================================ Store.kt
cat > "$D/Store.kt" <<'EOF_STORE'
package com.melnikgames.rave

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

class Store(private val context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("rave_prefs", Context.MODE_PRIVATE)

    var userName: String
        get() {
            val saved = sp.getString("user_name", null)
            if (saved != null) return saved
            val google = try {
                FirebaseAuth.getInstance().currentUser?.displayName
            } catch (e: Exception) {
                null
            }
            val name = if (!google.isNullOrBlank()) {
                google.trim().take(30)
            } else {
                "Гость " + (1000..9999).random()
            }
            sp.edit().putString("user_name", name).apply()
            return name
        }
        set(value) {
            sp.edit().putString("user_name", value).apply()
        }

    fun clearGeneratedName() {
        val n = sp.getString("user_name", null) ?: return
        if (Regex("Гость \\d{4}").matches(n)) {
            sp.edit().remove("user_name").apply()
        }
    }

    fun recents(): List<VideoInfo> {
        val out = ArrayList<VideoInfo>()
        try {
            val arr = JSONArray(sp.getString("recents", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(VideoInfo(o.getString("uri"), o.getString("name"), o.getLong("size"), o.getLong("dur")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun saveRecents(list: List<VideoInfo>) {
        val arr = JSONArray()
        for (x in list.take(10)) {
            arr.put(
                JSONObject()
                    .put("uri", x.uri)
                    .put("name", x.name)
                    .put("size", x.size)
                    .put("dur", x.durationMs)
            )
        }
        sp.edit().putString("recents", arr.toString()).apply()
    }

    fun addRecent(v: VideoInfo) {
        val list = recents().filter { it.hash != v.hash && it.uri != v.uri }.toMutableList()
        list.add(0, v)
        saveRecents(list)
    }

    fun removeRecent(hash: String) {
        saveRecents(recents().filter { it.hash != hash })
    }

    fun findByHash(hash: String): VideoInfo? = recents().firstOrNull { it.hash == hash }

    fun tutorialSeen(): Boolean = context.applicationContext
        .getSharedPreferences("rave_tutorial", Context.MODE_PRIVATE)
        .getBoolean("seen", false)

    fun setTutorialSeen(seen: Boolean) {
        context.applicationContext
            .getSharedPreferences("rave_tutorial", Context.MODE_PRIVATE)
            .edit().putBoolean("seen", seen).apply()
    }

    fun totalTogetherMs(): Long = sp.getLong("total_together", 0L)

    fun replaceStats(totalMs: Long, partners: List<Partner>) {
        val o = JSONObject()
        for (p in partners) {
            o.put(p.uid, JSONObject().put("name", p.name).put("ms", p.ms).put("last", p.last))
        }
        sp.edit().putLong("total_together", totalMs).putString("partners", o.toString()).apply()
    }

    fun resetProfile() {
        sp.edit().remove("user_name").remove("total_together").remove("partners").apply()
    }

    fun addTotal(deltaMs: Long) {
        if (deltaMs <= 0) return
        sp.edit().putLong("total_together", totalTogetherMs() + deltaMs).apply()
    }

    fun partners(): List<Partner> {
        val out = ArrayList<Partner>()
        try {
            val o = JSONObject(sp.getString("partners", "{}"))
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val p = o.getJSONObject(k)
                out.add(Partner(k, p.optString("name", "Гость"), p.optLong("ms", 0L), p.optLong("last", 0L)))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun removePartner(uid: String) {
        val o = try {
            JSONObject(sp.getString("partners", "{}"))
        } catch (e: Exception) {
            return
        }
        if (o.has(uid)) {
            o.remove(uid)
            sp.edit().putString("partners", o.toString()).apply()
        }
    }

    fun applyDeleted(ids: List<String>): Boolean {
        val applied = HashSet<String>(sp.getStringSet("deleted_applied", null) ?: emptySet())
        val fresh = ids.filter { it !in applied }
        val keep = applied.filter { it in ids }.toMutableSet()
        if (fresh.isEmpty()) {
            if (keep.size != applied.size) sp.edit().putStringSet("deleted_applied", keep).apply()
            return false
        }
        val o = try {
            JSONObject(sp.getString("partners", "{}"))
        } catch (e: Exception) {
            JSONObject()
        }
        var total = totalTogetherMs()
        var lost = false
        for (id in fresh) {
            val p = o.optJSONObject(id)
            if (p != null) {
                total -= p.optLong("ms", 0L)
                o.remove(id)
            } else {
                lost = true
            }
            keep.add(id)
        }
        if (lost) {
            var sum = 0L
            val ks = o.keys()
            while (ks.hasNext()) sum += o.optJSONObject(ks.next())?.optLong("ms", 0L) ?: 0L
            if (sum < total) total = sum
        }
        if (total < 0L) total = 0L
        sp.edit()
            .putLong("total_together", total)
            .putString("partners", o.toString())
            .putStringSet("deleted_applied", keep)
            .apply()
        return true
    }

    /** +1 день общего огонька, если смотрели вместе (touch). */
    fun addTogether(uid: String, name: String, deltaMs: Long) {
        if (deltaMs > 0) StreakStore.touch(sp, uid)
        if (deltaMs <= 0) return
        val o = try {
            JSONObject(sp.getString("partners", "{}"))
        } catch (e: Exception) {
            JSONObject()
        }
        val prev = o.optJSONObject(uid)
        val ms = (prev?.optLong("ms", 0L) ?: 0L) + deltaMs
        o.put(
            uid,
            JSONObject()
                .put("name", name)
                .put("ms", ms)
                .put("last", System.currentTimeMillis())
        )
        sp.edit().putString("partners", o.toString()).apply()
    }

    fun removeFriend(uid: String) {
        val o = try {
            JSONObject(sp.getString("partners", "{}"))
        } catch (e: Exception) {
            return
        }
        val p = o.optJSONObject(uid) ?: return
        val ms = p.optLong("ms", 0L)
        o.remove(uid)
        val total = (totalTogetherMs() - ms).coerceAtLeast(0L)
        sp.edit()
            .putLong("total_together", total)
            .putString("partners", o.toString())
            .apply()
    }
}
EOF_STORE

echo "Готово: StreakMigration.kt, StreakStore.kt, Store.kt записаны в $D"
