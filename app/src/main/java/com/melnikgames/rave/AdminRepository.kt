package com.melnikgames.rave

import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Всё, что админка знает об одном аккаунте. */
internal class AdminAccount(
    val uid: String,
    var name: String = "",
    var email: String = "",
    var totalMs: Long = 0L,
    var updatedAt: Long = 0L,
    var streaks: List<StreakStore.Streak> = emptyList(),
    var statKeys: Set<String> = emptySet(),
    var device: String = "",
    var model: String = "",
    var sessDevice: String = "",
    var sessModel: String = "",
    var sessTs: Long = 0L,
    var lastSeen: Long = 0L,
    var partners: Int = 0,
    var pending: List<String> = emptyList()
)

/**
 * Снимок данных админки. Заполняется [AdminRepository] по мере загрузки.
 * Флаги `*Ok` показывают, что соответствующий узел базы удалось прочитать
 * (иначе UI пишет «нет доступа», а не «пусто»).
 */
internal class AdminData {
    val accounts = LinkedHashMap<String, AdminAccount>()
    val profileKeys = HashSet<String>()
    val blockedDevices = HashSet<String>()
    val roomOnline = HashSet<String>()
    var sessionsOk = true
    var onlineOk = true
    var duoOk = true
    var idxOk = true

    fun account(uid: String): AdminAccount = accounts.getOrPut(uid) { AdminAccount(uid) }

    fun isBlocked(a: AdminAccount) = a.device.isNotEmpty() && a.device in blockedDevices

    /** Подставляет имена в огоньки, у которых имя друга в индексе не нашлось. */
    fun resolveStreakNames() {
        for (a in accounts.values) {
            if (a.streaks.none { it.name.isEmpty() }) continue
            a.streaks = a.streaks.map { s ->
                if (s.name.isNotEmpty()) s else s.copy(name = accounts[s.uid]?.name ?: "")
            }
        }
    }
}

/**
 * Загружает [AdminData] из Firebase. Не знает ничего про View.
 *
 * Загрузка — это список [Stage], выполняемых строго по очереди; ошибка
 * чтения одного узла не обрывает остальные (см. `onFail`). Перед каждым шагом
 * проверяется [isActive], так что устаревшая загрузка молча затухает.
 */
internal class AdminRepository {

    interface Callback {
        fun onProgress(percent: Int, label: String)
        fun onLoaded()
        fun onFailed(message: String)
    }

    private class Stage(
        val percent: Int,
        val label: String,
        val run: (data: AdminData, next: () -> Unit) -> Unit
    )

    private val db get() = Fb.db
    private val main = Handler(Looper.getMainLooper())

    fun load(target: AdminData, isActive: () -> Boolean, cb: Callback) {
        cb.onProgress(3, "Подключение…")
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) { cb.onFailed("Нет входа"); return }
        val base = db.reference.toString()
        user.getIdToken(false)
            .addOnSuccessListener { r ->
                val token = r.token
                if (token == null) { if (isActive()) cb.onFailed("Не удалось получить токен"); return@addOnSuccessListener }
                if (!isActive()) return@addOnSuccessListener
                cb.onProgress(8, "Список профилей…")
                Thread {
                    val keys = try { fetchProfileKeys(base, token) } catch (e: Exception) { null }
                    main.post {
                        if (!isActive()) return@post
                        if (keys == null) {
                            cb.onFailed("Не удалось получить список профилей.\nПроверь, что правила базы обновлены (database.rules.json).")
                        } else {
                            target.profileKeys.addAll(keys)
                            for (k in keys) target.account(k)
                            runStages(target, isActive, cb)
                        }
                    }
                }.start()
            }
            .addOnFailureListener { if (isActive()) cb.onFailed("Не удалось получить токен") }
    }

    /** Список uid-ключей профилей через REST `?shallow=true` — SDK столько бы не отдал за один запрос. */
    private fun fetchProfileKeys(base: String, token: String): List<String>? {
        val url = URL(base.trimEnd('/') + "/profiles.json?shallow=true&auth=" + URLEncoder.encode(token, "UTF-8"))
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        try {
            if (c.responseCode != 200) return null
            val text = c.inputStream.bufferedReader().use { it.readText() }
            if (text.trim() == "null") return emptyList()
            return JSONObject(text).keys().asSequence().toList()
        } finally { c.disconnect() }
    }

    // ───────────────────────── pipeline ─────────────────────────

    private val stages: List<Stage> = listOf(
        snapshotStage(15, "Почты…", "emails") { data, snap ->
            for (c in snap.children) {
                val k = c.key ?: continue
                val v = c.getValue(String::class.java) ?: continue
                data.account(k).email = v
            }
        },
        snapshotStage(28, "Устройства…", "accountDevices") { data, snap ->
            for (c in snap.children) {
                val acc = data.account(c.key ?: continue)
                acc.device = c.str("device")
                acc.model = c.str("model")
            }
        },
        snapshotStage(40, "Блокировки…", "blocked") { data, snap ->
            for (c in snap.children) data.blockedDevices.add(c.key ?: continue)
        },
        snapshotStage(46, "Сессии…", "activeSession", onFail = { it.sessionsOk = false }) { data, snap ->
            for (c in snap.children) {
                val acc = data.account(c.key ?: continue)
                acc.sessDevice = c.str("device")
                acc.sessModel = c.str("model")
                acc.sessTs = c.lng("ts")
            }
        },
        snapshotStage(49, "Кто онлайн…", "roomOnline", onFail = { it.onlineOk = false }) { data, snap ->
            for (c in snap.children) data.roomOnline.add(c.key ?: continue)
        },
        Stage(52, "Огоньки…") { data, next ->
            db.getReference("duoPairs").addListenerForSingleValueEvent(
                valueListener(onError = { data.duoOk = false; next() }) { pairs ->
                    db.getReference("duoIdx").addListenerForSingleValueEvent(
                        valueListener(onError = { data.idxOk = false; applyDuo(data, pairs, null); next() }) { idx ->
                            applyDuo(data, pairs, idx); next()
                        }
                    )
                }
            )
        }
    )

    private fun runStages(data: AdminData, isActive: () -> Boolean, cb: Callback) {
        fun step(i: Int) {
            if (!isActive()) return
            if (i == stages.size) { loadProfiles(data, isActive, cb); return }
            val st = stages[i]
            cb.onProgress(st.percent, st.label)
            st.run(data) { step(i + 1) }
        }
        step(0)
    }

    /** Один одиночный `get` узла [path]; при ошибке чтения вызывает [onFail] и всё равно идёт дальше. */
    private fun snapshotStage(
        percent: Int,
        label: String,
        path: String,
        onFail: (AdminData) -> Unit = {},
        apply: (AdminData, DataSnapshot) -> Unit
    ) = Stage(percent, label) { data, next ->
        db.getReference(path).addListenerForSingleValueEvent(
            valueListener(onError = { onFail(data); next() }) { snap -> apply(data, snap); next() }
        )
    }

    private fun applyDuo(data: AdminData, pairs: DataSnapshot, idx: DataSnapshot?) {
        val lists = HashMap<String, ArrayList<StreakStore.Streak>>()
        val pairIds = HashSet<String>()
        for (p in pairs.children) {
            val pid = p.key ?: continue
            pairIds.add(pid)
            var a = p.str("a")
            var b = p.str("b")
            if (a.isEmpty() || b.isEmpty()) {
                val parts = pid.split("_")
                if (parts.size != 2) continue
                a = parts[0]
                b = parts[1]
            }
            val days = p.lng("days").toInt()
            val start = p.lng("start")
            val last = p.lng("last")
            val best = p.lng("best").toInt()
            val total = p.lng("total").toInt()
            for ((owner, friend) in listOf(a to b, b to a)) {
                val name = idx?.child(owner)?.child(friend)?.child("name")
                    ?.getValue(String::class.java) ?: ""
                lists.getOrPut(owner) { ArrayList() }
                    .add(StreakStore.Streak(friend, name, days, start, last, best, total))
            }
        }
        for ((k, l) in lists) data.accounts[k]?.streaks = l
        if (idx == null) return
        val pending = HashMap<String, ArrayList<String>>()
        for (o in idx.children) {
            val owner = o.key ?: continue
            for (f in o.children) {
                val friend = f.key ?: continue
                if (StreakStore.pairId(owner, friend) in pairIds) continue
                val name = f.str("name")
                pending.getOrPut(owner) { ArrayList() }.add(if (name.isEmpty()) friend else name)
            }
        }
        for ((k, l) in pending) data.accounts[k]?.pending = l
    }

    // ───────────────────────── профили ─────────────────────────

    private fun loadProfiles(data: AdminData, isActive: () -> Boolean, cb: Callback) {
        val uids = data.accounts.keys.toList()
        if (uids.isEmpty()) { finish(data, isActive, cb); return }
        val reads = 4
        val total = uids.size * reads
        var left = total
        fun tick() {
            if (!isActive()) return
            left--
            val done = total - left
            cb.onProgress(55 + 45 * done / total, "Профили: ${done / reads} из ${uids.size}")
            if (left <= 0) finish(data, isActive, cb)
        }
        for (uid in uids) {
            val ref = db.getReference("profiles").child(uid)
            fun read(child: String, apply: (AdminAccount, DataSnapshot) -> Unit) =
                ref.child(child).addListenerForSingleValueEvent(
                    valueListener(onError = { tick() }) { snap ->
                        data.accounts[uid]?.let { apply(it, snap) }
                        tick()
                    }
                )
            read("name") { a, s -> a.name = s.getValue(String::class.java) ?: "" }
            read("totalMs") { a, s -> a.totalMs = (s.value as? Number)?.toLong() ?: 0L }
            read("updatedAt") { a, s -> a.updatedAt = (s.value as? Number)?.toLong() ?: 0L }
            read("stats") { a, s ->
                a.statKeys = s.children.mapNotNull { it.key }.toSet()
                a.lastSeen = s.children.maxOfOrNull { it.lng("last") } ?: 0L
                a.partners = s.childrenCount.toInt()
            }
        }
    }

    private fun finish(data: AdminData, isActive: () -> Boolean, cb: Callback) {
        if (!isActive()) return
        data.resolveStreakNames()
        cb.onProgress(100, "Готово")
        cb.onLoaded()
    }
}
