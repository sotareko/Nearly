package com.melnikgames.rave

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import com.google.firebase.FirebaseApp
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Мои стикеры: картинка уменьшается до 320 px по длинной стороне, уходит в S3 через воркер
 * (как аватарки и свои реакции), а в сообщение пишется обычное поле stickerUrl.
 * Правила базы менять не нужно. Список моих стикеров хранится на телефоне.
 */
object Stickers {
    const val MAX = 60
    private const val MEDIA_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private const val PROXY_PREFIX = "https://rave-upload.melnikovsko.workers.dev/f/"
    private const val MAX_BYTES = 1024 * 1024
    private const val SIDE = 320
    private const val SOFT_LIMIT = 450 * 1024
    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var directBlocked = false
    private val mem = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val waiting = HashMap<String, ArrayList<(Bitmap?) -> Unit>>()

    // ---------- мой список ----------
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("rave_stickers", Context.MODE_PRIVATE)

    fun list(ctx: Context): List<String> {
        val s = prefs(ctx).getString("list", "") ?: ""
        return if (s.isEmpty()) emptyList() else s.split("\n").filter { it.startsWith(MEDIA_PREFIX) }
    }

    private fun save(ctx: Context, l: List<String>) {
        prefs(ctx).edit().putString("list", l.joinToString("\n")).apply()
    }

    fun add(ctx: Context, url: String) {
        val l = list(ctx).toMutableList()
        if (!l.contains(url)) l.add(url)
        save(ctx, l)
    }

    fun remove(ctx: Context, url: String) {
        save(ctx, list(ctx).filter { it != url })
        mem.remove(url)
        try {
            File(cacheDir(), fileName(url)).delete()
        } catch (e: Exception) {
        }
    }

    // ---------- загрузка нового ----------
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

    /** Грузит в S3 и добавляет в мой список. done(url, ошибка) вызывается в главном потоке. */
    fun addFrom(ctx: Context, uri: Uri, done: (String?, String?) -> Unit) {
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
                            add(app, url)
                            done(url, null)
                        }
                    }
                }
            }
        }.start()
    }

    // ---------- показ ----------
    private fun cacheDir(): File =
        File(FirebaseApp.getInstance().applicationContext.cacheDir, "sticker_img").apply { mkdirs() }

    private fun fileName(url: String): String {
        val dg = MessageDigest.getInstance("SHA-1").digest(url.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (x in dg) sb.append(String.format("%02x", x))
        return sb.toString() + ".img"
    }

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

    /** cb вызывается в главном потоке (сразу, если картинка уже в памяти). */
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
