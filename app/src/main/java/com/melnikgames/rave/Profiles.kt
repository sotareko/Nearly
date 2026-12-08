package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ServerValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object Profiles {
    class FriendStat(val uid: String, val name: String, val ms: Long, val last: Long)
    class Profile(
        val uid: String,
        val name: String,
        val avatar: Bitmap?,
        val banner: Bitmap?,
        val totalMs: Long = 0L,
        val stats: List<FriendStat> = emptyList(),
        val complete: Boolean = true,
        val statusUrl: String = "",
        val status: Bitmap? = null,
        val lastMs: Long = 0L,
        val about: String = ""
    )

    private const val MEDIA_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val PROXY_PREFIX = "https://rave-upload.melnikovsko.workers.dev/f/"
    const val RETRY_MS = 8_000L
    @Volatile
    private var directBlocked = false
    private val cache = HashMap<String, Profile>()
    private val retryAt = HashMap<String, Long>()
    private val waiting = HashMap<String, ArrayList<(Profile) -> Unit>>()
    private val main = Handler(Looper.getMainLooper())

    private fun media(app: Context) = app.getSharedPreferences("rave_media", Context.MODE_PRIVATE)

    private fun proxyOf(url: String): String? =
        if (url.startsWith(MEDIA_PREFIX)) PROXY_PREFIX + url.substring(MEDIA_PREFIX.length) else null

    private fun httpGet(target: String): ByteArray? {
        return try {
            val c = URL(target).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 7000
                c.readTimeout = 15000
                if (c.responseCode in 200..299) {
                    c.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() && it.size <= MAX_BYTES }
                } else {
                    null
                }
            } finally {
                c.disconnect()
            }
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null
        }
    }

    /** Прямая ссылка на S3, а если она недоступна (блокировка/VPN) — запасной путь через прокси, как у фото в чате. */
    private fun download(url: String, attempts: Int): ByteArray? {
        if (!url.startsWith(MEDIA_PREFIX)) return null
        val proxy = proxyOf(url)
        repeat(attempts) {
            val order = if (proxy == null) listOf(url) else if (directBlocked) listOf(proxy, url) else listOf(url, proxy)
            for (target in order) {
                val bytes = httpGet(target)
                if (bytes != null) {
                    if (proxy != null) directBlocked = (target == proxy)
                    return bytes
                }
            }
        }
        return null
    }

    /** Картинка по ссылке с дисковым кэшем; битый файл из кэша удаляется, чтобы не «залипал» навсегда. */
    private fun fetchUrl(url: String): Bitmap? = try {
        val name = url.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (name.isEmpty() || !url.startsWith(MEDIA_PREFIX)) {
            null
        } else {
            val dir = File(FirebaseApp.getInstance().applicationContext.cacheDir, "profile_img").apply { mkdirs() }
            val f = File(dir, name)
            if (!f.exists()) {
                val bytes = download(url, 1)
                if (bytes != null) {
                    val tmp = File(dir, "$name.tmp")
                    tmp.writeBytes(bytes)
                    tmp.renameTo(f)
                }
            }
            if (f.exists()) Img.decodeFile(f.path, 1024) ?: run { f.delete(); null } else null
        }
    } catch (e: Throwable) {
        null
    }

    private fun bitmapOf(url: String, legacyB64: String): Bitmap? =
        (if (url.isNotEmpty()) fetchUrl(url) else null)
            ?: if (legacyB64.isNotEmpty()) SafeBitmap.decode(legacyB64, 1024) else null

    fun get(uid: String, callback: (Profile) -> Unit) {
        val cached = cache[uid]
        val retry = retryAt[uid] ?: 0L
        if (cached != null && (retry == 0L || SystemClock.elapsedRealtime() < retry)) {
            callback(cached)
            return
        }
        val list = waiting[uid]
        if (list != null) {
            list.add(callback)
            return
        }
        waiting[uid] = arrayListOf(callback)
        Fb.withUid({ _ ->
            Fb.db.getReference("profiles").child(uid).addListenerForSingleValueEvent(
                valueListener(onError = { _ -> finish(uid, Profile(uid, "", null, null), false, true) }) { snap ->
                    val stats = ArrayList<FriendStat>()
                    for (c in snap.child("stats").children) {
                        val key = c.key ?: continue
                        stats.add(
                            FriendStat(
                                key,
                                c.child("name").getValue(String::class.java) ?: "",
                                c.child("ms").getValue(Long::class.java) ?: 0L,
                                c.child("last").getValue(Long::class.java) ?: 0L
                            )
                        )
                    }
                    stats.sortByDescending { it.ms }
                    val total = snap.child("totalMs").getValue(Long::class.java) ?: 0L
                    val name = snap.str("name")
                    val aUrl = snap.str("avatarUrl")
                    val bUrl = snap.str("bannerUrl")
                    val sUrl = snap.str("statusUrl")
                    val seen = maxOf(snap.child("updatedAt").getValue(Long::class.java) ?: 0L, stats.maxOfOrNull { it.last } ?: 0L)
                    Thread {
                        val a = bitmapOf(aUrl, snap.str("avatar"))
                        val b = bitmapOf(bUrl, snap.str("banner"))
                        val st = if (sUrl.isNotEmpty()) fetchUrl(sUrl) else null
                        // Не запоминаем профиль, если картинка есть в облаке, но не скачалась: повторим позже
                        val complete = (aUrl.isEmpty() || a != null) && (bUrl.isEmpty() || b != null) && (sUrl.isEmpty() || st != null)
                        main.post { finish(uid, Profile(uid, name, a, b, total, stats, complete, sUrl, st, seen, snap.str("about")), true, complete) }
                    }.start()
                }
            )
        }, { _ -> finish(uid, Profile(uid, "", null, null), false, true) })
    }

    private fun finish(uid: String, profile: Profile, remember: Boolean, complete: Boolean) {
        if (remember) {
            cache[uid] = profile
            if (complete) retryAt.remove(uid) else retryAt[uid] = SystemClock.elapsedRealtime() + RETRY_MS
        }
        for (cb in waiting.remove(uid) ?: return) cb(profile)
    }

    fun invalidate(uid: String) {
        cache.remove(uid)
        retryAt.remove(uid)
    }

    private fun statsMap(store: Store): HashMap<String, Any> {
        val m = HashMap<String, Any>()
        for (p in store.partners()) {
            if (Deleted.has(p.uid)) continue
            m[p.uid] = hashMapOf<String, Any>("name" to p.name.take(60), "ms" to p.ms, "last" to p.last)
        }
        return m
    }

    private fun publishEmail(uid: String) {
        try {
            val ctx = FirebaseApp.getInstance().applicationContext
            Fb.db.getReference("accountDevices").child(uid).setValue(
                hashMapOf(
                    "device" to Blocked.deviceId(ctx),
                    "model" to (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).take(80)
                )
            )
        } catch (e: Exception) {
        }
        val email = try {
            FirebaseAuth.getInstance().currentUser?.email
        } catch (e: Exception) {
            null
        } ?: return
        Fb.db.getReference("emails").child(uid).setValue(email.take(200))
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun decode64(s: String): ByteArray? = try {
        if (s.isEmpty()) null else Base64.decode(s, Base64.DEFAULT)
    } catch (e: Exception) {
        null
    }

    private fun restoreOne(app: Context, kind: String, url: String, legacyB64: String): Boolean {
        val ed = media(app).edit()
        val bytes = (if (url.isNotEmpty()) download(url, 3) else null) ?: decode64(legacyB64)
        if (bytes == null) {
            if (url.isNotEmpty()) {
                ed.putString(kind + "_url", url).putBoolean(kind + "_pending", true).apply()
                return false
            }
            Img.mine(kind).delete(app)
            return true
        }
        Img.mine(kind).save(app, bytes)
        ed.remove(kind + "_pending")
        if (url.isNotEmpty()) {
            ed.putString(kind + "_url", url)
                .putString(kind + "_hash", sha256(Base64.encodeToString(bytes, Base64.NO_WRAP)))
        } else {
            ed.remove(kind + "_url").remove(kind + "_hash")
        }
        ed.apply()
        return true
    }

    fun restoreMine(
        ctx: Context,
        avatarUrl: String, avatarB64: String,
        bannerUrl: String, bannerB64: String,
        done: () -> Unit
    ) {
        val app = ctx.applicationContext
        Thread {
            try {
                restoreOne(app, "avatar", avatarUrl, avatarB64)
                restoreOne(app, "banner", bannerUrl, bannerB64)
            } catch (e: Exception) {
            }
            main.post { done() }
        }.start()
    }

    /** Ссылка на картинку в облаке: из кэша по хэшу, из недокачанного восстановления или новой загрузкой. */
    private fun uploadCached(app: Context, kind: String, b64: String?, cb: (String?) -> Unit) {
        val prefs = media(app)
        val saved = prefs.getString(kind + "_url", null)
        if (b64 == null) {
            if (saved != null && prefs.getBoolean(kind + "_pending", false)) {
                Thread {
                    try {
                        restoreOne(app, kind, saved, "")
                    } catch (e: Exception) {
                    }
                }.start()
                cb(saved)
            } else {
                cb(null)
            }
            return
        }
        val h = sha256(b64)
        if (saved != null && prefs.getString(kind + "_hash", null) == h) {
            cb(saved)
            return
        }
        Uploader.uploadBase64(b64) { url, _ ->
            if (url != null) {
                prefs.edit().remove(kind + "_pending").putString(kind + "_hash", h).putString(kind + "_url", url).apply()
            }
            cb(url)
        }
    }

    fun publishMine(ctx: Context) {
        val app = ctx.applicationContext
        val store = Store(app)
        Fb.withUid({ uid ->
            val avatar = Avatars.mineBase64(app)
            val banner = Banners.mineBase64(app)
            uploadCached(app, "avatar", avatar) { avatarUrl ->
                uploadCached(app, "banner", banner) { bannerUrl ->
                    val map = HashMap<String, Any>()
                    map["name"] = store.userName.take(60)
                    map["updatedAt"] = ServerValue.TIMESTAMP
                    map["totalMs"] = store.totalTogetherMs()
                    map["stats"] = statsMap(store)
                    if (avatarUrl != null) map["avatarUrl"] = avatarUrl else if (avatar != null) map["avatar"] = avatar
                    if (bannerUrl != null) map["bannerUrl"] = bannerUrl else if (banner != null) map["banner"] = banner
                    Statuses.carry(app, uid) { su ->
                        if (su != null) map["statusUrl"] = su
                        val ref = Fb.db.getReference("profiles").child(uid)
                        ref.child("about").get().addOnCompleteListener { t ->
                            if (t.isSuccessful) {
                                (t.result?.value as? String)?.let { map["about"] = it }
                                ref.setValue(map)
                            } else {
                                ref.updateChildren(map)
                            }
                        }
                    }
                    publishEmail(uid)
                    cache.remove(uid)
                }
            }
        }, { _ -> })
    }

    fun publishStats(ctx: Context) {
        val store = Store(ctx.applicationContext)
        Fb.withUid({ uid ->
            Fb.db.getReference("profiles").child(uid).updateChildren(
                hashMapOf<String, Any>("totalMs" to store.totalTogetherMs(), "stats" to statsMap(store))
            )
            publishEmail(uid)
            cache.remove(uid)
        }, { _ -> })
    }
}

