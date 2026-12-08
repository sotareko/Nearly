package com.melnikgames.rave

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import coil.Coil
import coil.ImageLoader
import coil.decode.ImageDecoderDecoder
import com.google.firebase.FirebaseApp
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Мои стикеры лежат в Firebase: stickers/{uid}/{id} = {url, ts, anim}.
 * Туда их кладёт и приложение (картинка из галереи), и телеграм-бот.
 * Файлы в S3. Анимированные (из видеостикеров) лежат в папке sa/: рядом с file.webp
 * есть file.png, первый кадр. Сетка в панели показывает кадры, а в чате на Android 9+ идёт анимация.
 */
object Stickers {
    const val MAX = 60
    const val MEDIA_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private const val PROXY_PREFIX = "https://rave-upload.melnikovsko.workers.dev/f/"
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val SIDE = 320
    private const val SOFT_LIMIT = 450 * 1024
    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var directBlocked = false
    private val mem = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val waiting = HashMap<String, ArrayList<(Bitmap?) -> Unit>>()

    class Item(val id: String, val url: String, val ts: Long)

    @Volatile
    var items: List<Item> = emptyList()
        private set

    // ---------- вид стикера ----------
    fun isAnim(url: String): Boolean = url.startsWith(MEDIA_PREFIX + "sa/")

    /** Первый кадр анимированного стикера (png рядом с webp). У обычных стикеров тот же адрес. */
    fun posterOf(url: String): String =
        if (isAnim(url) && url.endsWith(".webp")) url.substring(0, url.length - 5) + ".png" else url

    /** Для чата: на Android 9+ играет анимация, на старых показываем кадр. */
    fun chatUrl(url: String): String =
        if (isAnim(url) && Build.VERSION.SDK_INT < 28) posterOf(url) else url

    @Volatile
    private var animLoader: ImageLoader? = null

    /** Загрузчик Coil: для анимированных стикеров с системным декодером анимации. */
    fun loaderFor(ctx: Context, url: String): ImageLoader {
        val base = Coil.imageLoader(ctx)
        if (!isAnim(url) || Build.VERSION.SDK_INT < 28 || !url.endsWith(".webp")) return base
        var l = animLoader
        if (l == null) {
            l = base.newBuilder().components { add(ImageDecoderDecoder.Factory()) }.build()
            animLoader = l
        }
        return l!!
    }

    // ---------- Firebase ----------
    private fun ref(uid: String) = Fb.db.getReference("stickers").child(uid)

    fun idFor(url: String): String = sha1(url).substring(0, 20)

    /** Следит за списком. Возвращает функцию, которая отключает слежение. */
    fun listen(uid: String, cb: (List<Item>) -> Unit): () -> Unit {
        val r = ref(uid)
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                val out = ArrayList<Item>()
                for (c in s.children) {
                    val id = c.key ?: continue
                    val u = c.child("url").value as? String ?: continue
                    if (!u.startsWith(MEDIA_PREFIX)) continue
                    out.add(Item(id, u, (c.child("ts").value as? Number)?.toLong() ?: 0L))
                }
                out.sortByDescending { it.ts }
                items = out
                cb(out)
            }

            override fun onCancelled(error: DatabaseError) {
                cb(items)
            }
        }
        r.addValueEventListener(l)
        return { r.removeEventListener(l) }
    }

    fun save(uid: String, url: String) {
        val m = hashMapOf<String, Any>(
            "url" to url,
            "ts" to ServerValue.TIMESTAMP,
            "anim" to isAnim(url)
        )
        ref(uid).child(idFor(url)).setValue(m)
    }

    fun delete(uid: String, item: Item) {
        ref(uid).child(item.id).removeValue()
        mem.remove(item.url)
        mem.remove(posterOf(item.url))
    }

    /** Стикеры, добавленные в прошлой версии (хранились на телефоне), переносим в Firebase. */
    fun migrateLocal(ctx: Context, uid: String) {
        val p = ctx.applicationContext.getSharedPreferences("rave_stickers", Context.MODE_PRIVATE)
        val s = p.getString("list", "") ?: ""
        if (s.isEmpty()) return
        for (u in s.split("\n")) if (u.startsWith(MEDIA_PREFIX)) save(uid, u)
        p.edit().remove("list").apply()
    }

    // ---------- загрузка нового из галереи ----------
    private fun scaled(src: Bitmap, side: Int): Bitmap {
        val m = maxOf(src.width, src.height)
        if (m <= side) return src
        val k = side.toFloat() / m
        return Bitmap.createScaledBitmap(
            src,
            maxOf(1, (src.width * k).toInt()),
            maxOf(1, (src.height * k).toInt()),
            true
        )
    }

    private fun encode(ctx: Context, uri: Uri): ByteArray? {
        val src = Img.decode(ctx, uri) { w, h -> maxOf(w, h) / 2 >= SIDE } ?: return null
        var side = SIDE
        while (true) {
            val out = scaled(src, side)
            val bos = ByteArrayOutputStream()
            out.compress(Bitmap.CompressFormat.PNG, 100, bos)
            val bytes = bos.toByteArray()
            if (bytes.size <= SOFT_LIMIT || side <= 160) {
                return if (bytes.size <= MAX_BYTES) bytes else null
            }
            side = side * 3 / 4
        }
    }

    /** Грузит в S3 и записывает в мой список. done(url, ошибка) вызывается в главном потоке. */
    fun addFrom(ctx: Context, uid: String, uri: Uri, done: (String?, String?) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val bytes = try {
                encode(app, uri)
            } catch (e: Throwable) {
                null
            }
            main.post {
                if (bytes == null) {
                    done(null, "картинка не читается или слишком тяжёлая")
                } else {
                    Uploader.uploadBase64(Base64.encodeToString(bytes, Base64.NO_WRAP)) { url, err ->
                        if (url == null || !url.startsWith(MEDIA_PREFIX)) {
                            done(null, err ?: "ссылка не распознана")
                        } else {
                            Thread {
                                try {
                                    File(cacheDir(), fileName(url)).writeBytes(bytes)
                                } catch (e: Exception) {
                                }
                            }.start()
                            save(uid, url)
                            done(url, null)
                        }
                    }
                }
            }
        }.start()
    }

    // ---------- показ картинок в сетке ----------
    private fun cacheDir(): File =
        File(FirebaseApp.getInstance().applicationContext.cacheDir, "sticker_img").apply { mkdirs() }

    private fun sha1(s: String): String {
        val dg = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (x in dg) sb.append(String.format("%02x", x))
        return sb.toString()
    }

    private fun fileName(url: String): String = sha1(url) + ".img"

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
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** Прямая ссылка на S3, а если недоступна, запасной путь через воркер. */
    private fun download(url: String): ByteArray? {
        val proxy = PROXY_PREFIX + url.substring(MEDIA_PREFIX.length)
        val order = if (directBlocked) listOf(proxy, url) else listOf(url, proxy)
        for (t in order) {
            val bt = httpGet(t)
            if (bt != null) {
                directBlocked = (t == proxy)
                return bt
            }
        }
        return null
    }

    private fun fetch(url: String): Bitmap? {
        val dir = cacheDir()
        val f = File(dir, fileName(url))
        if (!f.exists()) {
            val bytes = download(url) ?: return null
            val tmp = File(dir, fileName(url) + ".tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(f)
        }
        val bmp = BitmapFactory.decodeFile(f.path)
        if (bmp == null) f.delete()
        return bmp
    }

    /** Статичная картинка (для анимированных передавай posterOf). cb в главном потоке. */
    fun load(url: String, cb: (Bitmap?) -> Unit) {
        val hit = mem.get(url)
        if (hit != null) {
            cb(hit)
            return
        }
        val l = waiting[url]
        if (l != null) {
            l.add(cb)
            return
        }
        waiting[url] = arrayListOf(cb)
        Thread {
            val bmp = try {
                fetch(url)
            } catch (e: Throwable) {
                null
            }
            main.post {
                if (bmp != null) mem.put(url, bmp)
                val cbs = waiting.remove(url)
                if (cbs != null) for (c in cbs) c(bmp)
            }
        }.start()
    }
}
