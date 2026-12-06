package com.melnikgames.rave
import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject
data class RecentRoom(
    val code: String,
    val videoName: String,
    val durationMs: Long,
    val ts: Long
)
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
                out.add(VideoInfo(o.getString("uri"), o.getString("name"), o.getLong("size"), o.getLong("dur"), o.optBoolean("cloud", false)))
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
                    .put("cloud", x.cloud)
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
        recents().filter { it.hash == hash && it.cloud }.forEach { deleteCloudFile(it) }
        saveRecents(recents().filter { it.hash != hash })
    }
    /** Файл облачного видео стираем только когда человек сам убрал его из «Недавних». */
    private fun deleteCloudFile(v: VideoInfo) {
        try {
            val p = android.net.Uri.parse(v.uri).path ?: return
            val f = java.io.File(p)
            if (f.parentFile?.name == "cloud") f.delete()
        } catch (e: Exception) {
        }
    }
    fun findByHash(hash: String): VideoInfo? = recents().firstOrNull { it.hash == hash }
    /** Видео из недавних для комнаты: совпадают размер и длительность (±1 сек), имя файла не важно. */
    fun findForRoom(size: Long, durationMs: Long, hash: String): VideoInfo? =
        recents().firstOrNull { RoomVideo.matches(it.size, it.durationMs, it.hash, size, durationMs, hash) }
    fun recentRooms(): List<RecentRoom> {
        val out = ArrayList<RecentRoom>()
        try {
            val arr = JSONArray(sp.getString("recent_rooms", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    RecentRoom(
                        code = o.optString("code", ""),
                        videoName = o.optString("name", ""),
                        durationMs = o.optLong("dur", 0L),
                        ts = o.optLong("ts", 0L)
                    )
                )
            }
        } catch (e: Exception) {
        }
        return out.filter { it.code.isNotEmpty() }
    }
    private fun saveRecentRooms(list: List<RecentRoom>) {
        val arr = JSONArray()
        for (x in list.take(10)) {
            arr.put(
                JSONObject()
                    .put("code", x.code)
                    .put("name", x.videoName)
                    .put("dur", x.durationMs)
                    .put("cloud", x.cloud)
                    .put("ts", x.ts)
            )
        }
        sp.edit().putString("recent_rooms", arr.toString()).apply()
    }
    fun addRecentRoom(r: RecentRoom) {
        if (r.code.isEmpty()) return
        val list = recentRooms()
            .filter { it.code != r.code }
            .toMutableList()
        list.add(0, r)
        saveRecentRooms(list)
    }
    fun removeRecentRoom(code: String) {
        saveRecentRooms(recentRooms().filter { it.code != code })
    }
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
