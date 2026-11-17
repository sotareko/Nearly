package com.melnikgames.ravechat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Картинки по ссылке (с дисковым кэшем и запасным путём через прокси) или из base64. */
object ImageLoader {
    private const val MEDIA_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private const val PROXY_PREFIX = "https://rave-upload.melnikovsko.workers.dev/f/"
    private const val MAX_BYTES = 3 * 1024 * 1024

    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(3)
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    @Volatile
    private var directBlocked = false
    private var cacheDir: File? = null

    fun init(dir: File) {
        cacheDir = File(dir, "rc_img").apply { mkdirs() }
    }

    fun load(iv: ImageView, url: String?, b64: String?, maxSide: Int) {
        val key = if (!url.isNullOrEmpty()) url else "b64:" + (b64?.hashCode() ?: 0) + ":" + (b64?.length ?: 0)
        iv.tag = key
        val hit = cache.get(key + "@" + maxSide)
        if (hit != null) {
            iv.setImageBitmap(hit)
            return
        }
        iv.setImageDrawable(null)
        pool.execute {
            var bmp: Bitmap? = null
            try {
                if (!url.isNullOrEmpty()) bmp = fromUrl(url, maxSide)
                if (bmp == null && !b64.isNullOrEmpty()) bmp = fromB64(b64, maxSide)
            } catch (e: Throwable) {
            }
            val result = bmp
            if (result != null) cache.put(key + "@" + maxSide, result)
            main.post { if (iv.tag == key && result != null) iv.setImageBitmap(result) }
        }
    }

    private fun fromB64(b64: String, maxSide: Int): Bitmap? {
        if (b64.length > 400000) return null
        return decode(Base64.decode(b64, Base64.DEFAULT), maxSide)
    }

    private fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 8192 || o.outHeight > 8192) return null
        var s = 1
        while (o.outWidth / s > maxSide || o.outHeight / s > maxSide) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun fromUrl(url: String, maxSide: Int): Bitmap? {
        if (!url.startsWith(MEDIA_PREFIX)) return null
        val dir = cacheDir ?: return null
        val name = url.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (name.isEmpty()) return null
        val f = File(dir, name)
        if (!f.exists()) {
            val bytes = download(url) ?: return null
            val tmp = File(dir, "$name.tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(f)
        }
        val bmp = decode(f.readBytes(), maxSide)
        if (bmp == null) f.delete()
        return bmp
    }

    private fun download(url: String): ByteArray? {
        val proxy = PROXY_PREFIX + url.substring(MEDIA_PREFIX.length)
        val order = if (directBlocked) listOf(proxy, url) else listOf(url, proxy)
        for (target in order) {
            val b = httpGet(target)
            if (b != null) {
                directBlocked = (target == proxy)
                return b
            }
        }
        return null
    }

    private fun httpGet(target: String): ByteArray? = try {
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
    }
}
