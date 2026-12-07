package com.melnikgames.rave

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import android.widget.TextView
import com.google.firebase.FirebaseApp
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Свои реакции: квадратная картинка 128x128 уходит в S3 через воркер (как аватарки),
 * а в сообщении хранится обычный ключ реакции c_<путь в S3 в base64>.
 * Это допустимый ключ Firebase (только буквы, цифры, _ и -), поэтому правила базы не меняются:
 * счётчик лежит там же, где у эмодзи: messages/{id}/reactions/{ключ}.
 * Мой список реакций хранится на телефоне.
 */
object CustomReactions {
    const val MAX = 30
    private const val PREFIX = "c_"
    private const val MEDIA_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private const val PROXY_PREFIX = "https://rave-upload.melnikovsko.workers.dev/f/"
    private const val MAX_BYTES = 512 * 1024
    private const val SIDE = 128
    private const val B64 = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var directBlocked = false
    private val mem = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val waiting = HashMap<String, ArrayList<(Bitmap?) -> Unit>>()

    fun isCustom(key: String): Boolean = key.length > PREFIX.length + 1 && key.startsWith(PREFIX)

    /** Для выгрузки чата и подобных мест, где картинку не показать. */
    fun label(key: String): String = if (isCustom(key)) "🖼" else key

    fun keyOf(url: String): String? {
        if (!url.startsWith(MEDIA_PREFIX)) return null
        val path = url.substring(MEDIA_PREFIX.length)
        if (path.isEmpty()) return null
        return PREFIX + Base64.encodeToString(path.toByteArray(Charsets.UTF_8), B64)
    }

    private fun urlOf(key: String): String? = try {
        if (!isCustom(key)) null
        else MEDIA_PREFIX + String(Base64.decode(key.substring(PREFIX.length), B64), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    // ---------- мой список ----------
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("rave_react", Context.MODE_PRIVATE)

    fun list(ctx: Context): List<String> {
        val s = prefs(ctx).getString("list", "") ?: ""
        return if (s.isEmpty()) emptyList() else s.split(",").filter { isCustom(it) }
    }

    private fun save(ctx: Context, l: List<String>) {
        prefs(ctx).edit().putString("list", l.joinToString(",")).apply()
    }

    fun add(ctx: Context, key: String) {
        val l = list(ctx).toMutableList()
        if (!l.contains(key)) l.add(key)
        save(ctx, l)
    }

    fun remove(ctx: Context, key: String) {
        save(ctx, list(ctx).filter { it != key })
    }

    // ---------- загрузка новой ----------
    private fun encode(ctx: Context, uri: Uri): ByteArray? {
        val src = Img.decode(ctx, uri) { w, h -> minOf(w, h) / 2 >= 256 } ?: return null
        val side = minOf(src.width, src.height)
        val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = Bitmap.createScaledBitmap(sq, SIDE, SIDE, true)
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.PNG, 100, bos)
        return bos.toByteArray()
    }

    /** Режет картинку по центру в квадрат, грузит в S3 и добавляет в мой список. done вызывается в главном потоке. */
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
                    done(null, "картинка не читается")
                } else {
                    Uploader.uploadBase64(Base64.encodeToString(bytes, Base64.NO_WRAP)) { url, err ->
                        val key = if (url != null) keyOf(url) else null
                        if (key == null) {
                            done(null, err ?: "ссылка не распознана")
                        } else {
                            Thread {
                                try {
                                    File(cacheDir(), key + ".img").writeBytes(bytes)
                                } catch (e: Exception) {
                                }
                            }.start()
                            add(app, key)
                            done(key, null)
                        }
                    }
                }
            }
        }.start()
    }

    // ---------- показ ----------
    private fun cacheDir(): File =
        File(FirebaseApp.getInstance().applicationContext.cacheDir, "react_img").apply { mkdirs() }

    fun cached(key: String): Bitmap? = mem.get(key)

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

    /** Прямая ссылка на S3, а если она недоступна, запасной путь через воркер (как у фото в чате). */
    private fun download(url: String): ByteArray? {
        val proxy = PROXY_PREFIX + url.substring(MEDIA_PREFIX.length)
        val order = if (directBlocked) listOf(proxy, url) else listOf(url, proxy)
        for (t in order) {
            val b = httpGet(t)
            if (b != null) {
                directBlocked = (t == proxy)
                return b
            }
        }
        return null
    }

    private fun fetch(key: String): Bitmap? {
        val url = urlOf(key) ?: return null
        val dir = cacheDir()
        val f = File(dir, key + ".img")
        if (!f.exists()) {
            val bytes = download(url) ?: return null
            val tmp = File(dir, key + ".tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(f)
        }
        val bmp = BitmapFactory.decodeFile(f.path)
        if (bmp == null) f.delete()
        return bmp
    }

    /** cb вызывается в главном потоке (сразу, если картинка уже в памяти). */
    fun load(key: String, cb: (Bitmap?) -> Unit) {
        val hit = mem.get(key)
        if (hit != null) {
            cb(hit)
            return
        }
        val list = waiting[key]
        if (list != null) {
            list.add(cb)
            return
        }
        waiting[key] = arrayListOf(cb)
        Thread {
            val bmp = try {
                fetch(key)
            } catch (e: Throwable) {
                null
            }
            main.post {
                if (bmp != null) mem.put(key, bmp)
                val cbs = waiting.remove(key)
                if (cbs != null) for (c in cbs) c(bmp)
            }
        }.start()
    }

    private fun setIcon(tv: TextView, bmp: Bitmap, size: Int) {
        val dr = BitmapDrawable(tv.resources, bmp)
        dr.setBounds(0, 0, size, size)
        tv.setCompoundDrawablesRelative(dr, null, null, null)
        tv.compoundDrawablePadding = (5 * tv.resources.displayMetrics.density).toInt()
    }

    /** Картинка слева от счётчика на плашке реакции. */
    fun attach(tv: TextView, key: String, size: Int) {
        tv.tag = key
        val c = cached(key)
        if (c != null) {
            setIcon(tv, c, size)
            return
        }
        val ph = ColorDrawable(Color.TRANSPARENT)
        ph.setBounds(0, 0, size, size)
        tv.setCompoundDrawablesRelative(ph, null, null, null)
        tv.compoundDrawablePadding = (5 * tv.resources.displayMetrics.density).toInt()
        load(key) { bmp ->
            if (bmp != null && tv.tag == key) setIcon(tv, bmp, size)
        }
    }
}
