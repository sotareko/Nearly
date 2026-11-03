package com.melnikgames.rave
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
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
        fun alive(today: Long): Boolean = lastDay > 0L && today - lastDay <= 1L
        fun current(today: Long): Int = if (alive(today)) days else 0
        fun ranDay(day: Long): Boolean = startDay > 0L && day in startDay..lastDay
    }
    private const val MSK_OFFSET_MS = 3L * 3_600_000L
    fun epochDay(ms: Long): Long = Math.floorDiv(ms + MSK_OFFSET_MS, 86_400_000L)
    @Volatile private var anchorServer = 0L
    @Volatile private var anchorElapsed = 0L
    @Volatile private var lastWall = 0L
    @Volatile private var lastEl = 0L
    @Volatile private var offsetKnown = false
    fun now(): Long =
        if (offsetKnown) anchorServer + (SystemClock.elapsedRealtime() - anchorElapsed)
        else System.currentTimeMillis()
    fun today(): Long = epochDay(now())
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
    fun daysLabel(days: Int): String = when {
        days % 10 == 1 && days % 100 != 11 -> "$days день"
        days % 10 in 2..4 && days % 100 !in 12..14 -> "$days дня"
        else -> "$days дней"
    }
    fun fadeAt(lastDay: Long): Long =
        if (lastDay <= 0L) 0L else (lastDay + 2L) * 86_400_000L - MSK_OFFSET_MS
    fun leftMs(s: Streak): Long =
        (fadeAt(s.lastDay) - now()).coerceAtLeast(0L)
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
    fun rankName(days: Int): String = when {
        days >= 90 -> "Сверхновая"
        days >= 75 -> "Феникс"
        days >= 60 -> "Солнце"
        days >= 50 -> "Комета"
        days >= 40 -> "Звезда"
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
    private val lock = Any()
    private val pairs = LinkedHashMap<String, Streak>()
    private val friends = LinkedHashMap<String, String>()
    private val incoming = LinkedHashMap<String, String>()
    private val pairRefs = HashMap<String, Pair<DatabaseReference, ValueEventListener>>()
    private var idxLoaded = false
    private var curUid: String? = null
    private var idxRef: DatabaseReference? = null
    private var idxListener: ValueEventListener? = null
    private var reqRef: DatabaseReference? = null
    private var reqListener: ValueEventListener? = null
    private var authListener: FirebaseAuth.AuthStateListener? = null
    var onChange: (() -> Unit)? = null
    fun isLoaded(): Boolean = idxLoaded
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
        watchOffset()
    }
    private var offsetRef: DatabaseReference? = null
    private var offsetListener: ValueEventListener? = null
    private fun watchOffset() {
        if (offsetListener != null) return
        val r = Fb.db.getReference(".info/serverTimeOffset")
        val l = valueListener(onError = { _ -> }) { snap ->
            val off = (snap.value as? Number)?.toLong() ?: return@valueListener
            val wall = System.currentTimeMillis()
            val el = SystemClock.elapsedRealtime()
            if (offsetKnown) {
                val jumped = Math.abs((wall - lastWall) - (el - lastEl)) > 5000L
                if (jumped) return@valueListener
            }
            lastWall = wall
            lastEl = el
            anchorServer = wall + off
            anchorElapsed = el
            offsetKnown = true
            onChange?.invoke()
        }
        offsetRef = r
        offsetListener = l
        r.addValueEventListener(l)
    }
    private fun attach(uid: String, app: Context) {
        if (uid == curUid && idxListener != null) return
        detach()
        curUid = uid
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
    fun restore(uid: String, days: Int, onDone: (String?) -> Unit) {
        val admin = BuildConfig.ADMIN_UID
        val me = try {
            FirebaseAuth.getInstance().currentUser?.uid
        } catch (e: Exception) {
            null
        }
        if (admin.isEmpty() || me == null || me != admin) {
            onDone("Только для админа")
            return
        }
        if (uid.isEmpty() || days < 1) {
            onDone("Неверные данные")
            return
        }
        val today = today()
        pairRef(pairId(me, uid)).runTransaction(object : Transaction.Handler {
            override fun doTransaction(d: MutableData): Transaction.Result {
                val m = d.value as? Map<*, *> ?: return Transaction.abort()
                val last = (m["last"] as? Number)?.toLong() ?: 0L
                val best = (m["best"] as? Number)?.toInt() ?: 0
                val total = (m["total"] as? Number)?.toInt() ?: 0
                val nl = maxOf(last, today - 1L)
                d.child("days").value = days
                d.child("start").value = nl - (days - 1L)
                d.child("last").value = nl
                d.child("best").value = maxOf(best, days)
                d.child("total").value = maxOf(total, days)
                return Transaction.success(d)
            }
            override fun onComplete(
                error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?
            ) {
                onDone(
                    when {
                        error != null -> "Нет прав или нет сети: " + error.message
                        !committed -> "Серия не найдена"
                        else -> null
                    }
                )
            }
        })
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
