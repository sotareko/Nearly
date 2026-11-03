package com.melnikgames.rave

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

object VideoTransfer {
    private const val BASE = "https://rave-upload.melnikovsko.workers.dev"
    const val MAX_BYTES = 5L * 1024L * 1024L * 1024L
    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var appCtx: Context? = null
    @Volatile
    private var useDirect = true

    fun bindContext(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    // Сеть без VPN (Wi-Fi / мобильная). S3 у Timeweb (s3.twcstorage.ru) —
    // российский хост, через зарубежный выход VPN он режется или тормозит.
    private fun directNetwork(): Network? {
        val ctx = appCtx ?: return null
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.allNetworks.firstOrNull { n ->
                val c = cm.getNetworkCapabilities(n)
                c != null &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                    !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun openS3(url: String): HttpURLConnection {
        val u = URL(url)
        val net = if (useDirect) directNetwork() else null
        return (if (net != null) net.openConnection(u) else u.openConnection()) as HttpURLConnection
    }

    class Handle {
        @Volatile
        var cancelled = false
        fun cancel() {
            cancelled = true
        }
    }

    private class Cancelled : RuntimeException("cancelled")
    private class Unauthorized : RuntimeException("unauthorized")
    private class MpUnsupported : RuntimeException("multipart unsupported")

    // ---------------- загрузка в S3 ----------------

    fun upload(
        ctx: Context,
        uri: Uri,
        size: Long,
        mime: String?,
        onProgress: (Long, Long) -> Unit,
        onDone: (String?, String?) -> Unit
    ): Handle {
        val h = Handle()
        val app = ctx.applicationContext
        appCtx = app
        if (size <= 0L) {
            main.post { onDone(null, "Не удалось определить размер файла") }
            return h
        }
        if (size > MAX_BYTES) {
            main.post { onDone(null, "Файл больше 5 ГБ — такой в облако не загрузить") }
            return h
        }
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            main.post { onDone(null, "Нужно войти в аккаунт") }
            return h
        }
        fun attempt(refresh: Boolean) {
            user.getIdToken(refresh).addOnCompleteListener { task ->
                val token = if (task.isSuccessful) task.result?.token else null
                if (token == null) {
                    onDone(null, "Ошибка авторизации")
                    return@addOnCompleteListener
                }
                Thread {
                    var url: String? = null
                    var err: String? = null
                    var unauth = false
                    try {
                        url = doUpload(app, uri, size, mime, token, h, onProgress)
                    } catch (e: Cancelled) {
                        err = "CANCELLED"
                    } catch (e: Unauthorized) {
                        unauth = true
                        err = "Ошибка авторизации"
                    } catch (e: Exception) {
                        err = e.message ?: e.javaClass.simpleName
                    }
                    main.post {
                        if (unauth && !refresh) attempt(true) else onDone(url, err)
                    }
                }.start()
            }
        }
        attempt(false)
        return h
    }

    private fun doUpload(
        app: Context,
        uri: Uri,
        size: Long,
        mime: String?,
        token: String,
        h: Handle,
        onProgress: (Long, Long) -> Unit
    ): String {
        val raw = mime ?: try {
            app.contentResolver.getType(uri)
        } catch (e: Exception) {
            null
        }
        val type = if (raw != null && raw.startsWith("video/")) raw else "video/mp4"
        if (size >= MP_MIN_SIZE && seekable(app, uri)) {
            try {
                return doMultipart(app, uri, size, type, token, h, onProgress)
            } catch (e: MpUnsupported) {
                // воркер ещё без /mp — грузим одним запросом, как раньше
            }
        }
        var uploadUrl = ""
        var publicUrl = ""
        val pc = URL("$BASE/presign").openConnection() as HttpURLConnection
        try {
            pc.requestMethod = "POST"
            pc.connectTimeout = 15000
            pc.readTimeout = 30000
            pc.doOutput = true
            pc.setRequestProperty("Authorization", "Bearer $token")
            pc.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("size", size).put("type", type).toString().toByteArray()
            pc.setFixedLengthStreamingMode(body.size)
            pc.outputStream.use { it.write(body) }
            val code = pc.responseCode
            val txt = (if (code in 200..299) pc.inputStream else pc.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 401) throw Unauthorized()
            if (code != 200) throw RuntimeException(("Сервер: HTTP $code $txt").take(200))
            val j = JSONObject(txt)
            uploadUrl = j.getString("uploadUrl")
            publicUrl = j.getString("url")
        } finally {
            pc.disconnect()
        }
        var last: Exception? = null
        for (i in 1..4) {
            useDirect = (i % 2 == 1)
            if (h.cancelled) throw Cancelled()
            try {
                putFile(app, uri, size, type, uploadUrl, h, onProgress)
                return publicUrl
            } catch (e: Cancelled) {
                throw e
            } catch (e: IOException) {
                last = e
                try {
                    Thread.sleep(1500)
                } catch (ie: InterruptedException) {
                }
            }
        }
        throw RuntimeException("Сеть: " + (last?.message ?: "обрыв соединения"))
    }

    // ---------------- быстрая multipart-загрузка (параллельные части) ----------------

    private const val MP_MIN_SIZE = 10L * 1024L * 1024L
    private const val MP_THREADS = 6

    @Volatile
    private var mpDirect = true

    private fun openNet(url: String, direct: Boolean): HttpURLConnection {
        val u = URL(url)
        val net = if (direct) directNetwork() else null
        return (if (net != null) net.openConnection(u) else u.openConnection()) as HttpURLConnection
    }

    // Файл должен поддерживать произвольный доступ (seek), иначе грузим одним потоком
    private fun seekable(app: Context, uri: Uri): Boolean {
        return try {
            val pfd = app.contentResolver.openFileDescriptor(uri, "r") ?: return false
            pfd.use {
                java.io.FileInputStream(it.fileDescriptor).channel.position(1L)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    // Свежий токен перед завершением: очень долгая загрузка может пережить час жизни токена
    private fun freshToken(old: String): String {
        return try {
            val u = FirebaseAuth.getInstance().currentUser ?: return old
            com.google.android.gms.tasks.Tasks.await(
                u.getIdToken(false), 20, java.util.concurrent.TimeUnit.SECONDS
            ).token ?: old
        } catch (e: Exception) {
            old
        }
    }

    private fun postJson(path: String, token: String, json: JSONObject, unsupportedOn404: Boolean): JSONObject {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20000
            c.readTimeout = 60000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer " + token)
            c.setRequestProperty("Content-Type", "application/json")
            val body = json.toString().toByteArray()
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 401) throw Unauthorized()
            if (unsupportedOn404 && (code == 404 || code == 405)) throw MpUnsupported()
            if (code !in 200..299) throw RuntimeException(("Сервер: HTTP " + code + " " + txt).take(200))
            return JSONObject(txt)
        } finally {
            c.disconnect()
        }
    }

    private fun mpAbort(token: String, key: String, uploadId: String) {
        try {
            postJson(
                "/mp/abort", freshToken(token),
                JSONObject().put("key", key).put("uploadId", uploadId), false
            )
        } catch (e: Exception) {
        }
    }

    private fun putPart(
        app: Context,
        uri: Uri,
        off: Long,
        len: Long,
        url: String,
        sent: java.util.concurrent.atomic.AtomicLong,
        stop: () -> Boolean
    ): String {
        var last: Exception? = null
        for (a in 1..5) {
            if (stop()) throw Cancelled()
            val direct = mpDirect
            var partSent = 0L
            var result: String? = null
            try {
                val pfd = app.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("Не удалось открыть файл")
                pfd.use {
                    val ins = java.io.FileInputStream(it.fileDescriptor)
                    ins.channel.position(off)
                    val c = openNet(url, direct)
                    try {
                        c.requestMethod = "PUT"
                        c.connectTimeout = 20000
                        c.readTimeout = 120000
                        c.doOutput = true
                        c.setFixedLengthStreamingMode(len)
                        c.outputStream.use { out ->
                            val buf = ByteArray(256 * 1024)
                            var rem = len
                            while (rem > 0L) {
                                if (stop()) throw Cancelled()
                                val r = ins.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                                if (r < 0) throw IOException("Файл изменился во время загрузки")
                                out.write(buf, 0, r)
                                rem -= r.toLong()
                                partSent += r.toLong()
                                sent.addAndGet(r.toLong())
                            }
                        }
                        val code = c.responseCode
                        val etag = c.getHeaderField("ETag")
                        val txt = (if (code in 200..299) c.inputStream else c.errorStream)
                            ?.bufferedReader()?.use { s -> s.readText() } ?: ""
                        if (code !in 200..299) throw IOException(("Хранилище: HTTP " + code + " " + txt).take(200))
                        if (etag.isNullOrEmpty()) throw IOException("Хранилище не вернуло ETag")
                        result = etag
                    } finally {
                        c.disconnect()
                    }
                    Unit
                }
            } catch (e: Cancelled) {
                throw e
            } catch (e: Exception) {
                last = e
                sent.addAndGet(-partSent)
                mpDirect = !direct
                try {
                    Thread.sleep(800L * a)
                } catch (ie: InterruptedException) {
                }
            }
            val ok = result
            if (ok != null) return ok
        }
        throw IOException(last?.message ?: "обрыв соединения")
    }

    private fun doMultipart(
        app: Context,
        uri: Uri,
        size: Long,
        type: String,
        token: String,
        h: Handle,
        onProgress: (Long, Long) -> Unit
    ): String {
        val st = postJson("/mp/start", token, JSONObject().put("size", size).put("type", type), true)
        val key = st.getString("key")
        val uploadId = st.getString("uploadId")
        val partSize = st.getLong("partSize")
        val publicUrl = st.getString("url")
        val arr = st.getJSONArray("parts")
        val n = arr.length()
        val urls = Array(n) { arr.getString(it) }
        val etags = arrayOfNulls<String>(n)
        val sent = java.util.concurrent.atomic.AtomicLong(0L)
        val next = java.util.concurrent.atomic.AtomicInteger(0)
        val failure = java.util.concurrent.atomic.AtomicReference<Exception?>(null)
        val stop = { h.cancelled || failure.get() != null }
        val threads = ArrayList<Thread>()
        for (w in 0 until minOf(MP_THREADS, n)) {
            val t = Thread {
                try {
                    while (!stop()) {
                        val i = next.getAndIncrement()
                        if (i >= n) break
                        val off = i.toLong() * partSize
                        val len = minOf(partSize, size - off)
                        etags[i] = putPart(app, uri, off, len, urls[i], sent, stop)
                    }
                } catch (e: Exception) {
                    failure.compareAndSet(null, e)
                }
            }
            t.start()
            threads.add(t)
        }
        while (threads.any { it.isAlive }) {
            try {
                Thread.sleep(150)
            } catch (ie: InterruptedException) {
            }
            val s = minOf(sent.get(), size)
            main.post { onProgress(s, size) }
        }
        for (t in threads) t.join()
        if (h.cancelled) {
            mpAbort(token, key, uploadId)
            throw Cancelled()
        }
        val f = failure.get()
        if (f != null) {
            mpAbort(token, key, uploadId)
            if (f is IOException) throw RuntimeException("Сеть: " + (f.message ?: "обрыв соединения"))
            throw f
        }
        main.post { onProgress(size, size) }
        val parts = org.json.JSONArray()
        for (i in 0 until n) {
            parts.put(JSONObject().put("n", i + 1).put("etag", etags[i]))
        }
        try {
            postJson(
                "/mp/complete", freshToken(token),
                JSONObject().put("key", key).put("uploadId", uploadId).put("parts", parts), false
            )
        } catch (e: Unauthorized) {
            throw RuntimeException("Ошибка авторизации при завершении загрузки")
        }
        return publicUrl
    }
    private fun putFile(
        app: Context,
        uri: Uri,
        size: Long,
        type: String,
        uploadUrl: String,
        h: Handle,
        onProgress: (Long, Long) -> Unit
    ) {
        val c = openS3(uploadUrl)
        try {
            c.requestMethod = "PUT"
            c.connectTimeout = 20000
            c.readTimeout = 120000
            c.doOutput = true
            c.setFixedLengthStreamingMode(size)
            c.setRequestProperty("Content-Type", type)
            val input = app.contentResolver.openInputStream(uri)
                ?: throw RuntimeException("Не удалось открыть файл")
            input.use { ins ->
                c.outputStream.use { out ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    var lastTick = 0L
                    while (true) {
                        if (h.cancelled) throw Cancelled()
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastTick >= 100) {
                            lastTick = now
                            val s = sent
                            main.post { onProgress(s, size) }
                        }
                    }
                    if (sent != size) throw IOException("Файл изменился во время загрузки")
                    main.post { onProgress(size, size) }
                }
            }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException(("Хранилище: HTTP $code $txt").take(200))
        } finally {
            c.disconnect()
        }
    }

    // ---------------- скачивание ----------------

    fun download(
        url: String,
        dest: File,
        expectedSize: Long,
        onProgress: (Long, Long) -> Unit,
        onDone: (String?) -> Unit
    ): Handle {
        val h = Handle()
        Thread {
            var err: String? = null
            try {
                var last: Exception? = null
                var ok = false
                for (i in 1..4) {
                    if (h.cancelled) throw Cancelled()
                    try {
                        useDirect = (i % 2 == 1)
                        doDownload(url, dest, expectedSize, h, onProgress)
                        ok = true
                        break
                    } catch (e: Cancelled) {
                        throw e
                    } catch (e: IOException) {
                        last = e
                        try {
                            Thread.sleep(1500)
                        } catch (ie: InterruptedException) {
                        }
                    }
                }
                if (!ok) throw RuntimeException("Сеть: " + (last?.message ?: "обрыв соединения"))
            } catch (e: Cancelled) {
                err = "CANCELLED"
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            main.post { onDone(err) }
        }.start()
        return h
    }

    private fun doDownload(
        url: String,
        dest: File,
        expectedSize: Long,
        h: Handle,
        onProgress: (Long, Long) -> Unit
    ) {
        dest.parentFile?.mkdirs()
        val part = File(dest.path + ".part")
        var have = if (part.exists()) part.length() else 0L
        if (expectedSize > 0 && have > expectedSize) {
            part.delete()
            have = 0L
        }
        if (expectedSize > 0 && have == expectedSize) {
            finish(part, dest, expectedSize)
            return
        }
        val c = openS3(url)
        try {
            c.connectTimeout = 20000
            c.readTimeout = 30000
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code == 416) {
                part.delete()
                throw IOException("Повторяю скачивание заново")
            }
            if (code != 200 && code != 206) {
                if (code == 403 || code == 404) {
                    throw RuntimeException("Видео недоступно (HTTP $code). Возможно, его удалили.")
                }
                throw IOException("Сервер вернул HTTP $code")
            }
            val resumed = code == 206
            if (!resumed) have = 0L
            val len = c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val total = if (expectedSize > 0) expectedSize else if (len >= 0) have + len else -1L
            var done = have
            var lastTick = 0L
            FileOutputStream(part, resumed).use { out ->
                c.inputStream.use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (h.cancelled) throw Cancelled()
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastTick >= 100) {
                            lastTick = now
                            val d = done
                            main.post { onProgress(d, total) }
                        }
                    }
                }
            }
            main.post { onProgress(done, if (total > 0) total else done) }
        } finally {
            c.disconnect()
        }
        finish(part, dest, expectedSize)
    }

    private fun finish(part: File, dest: File, expectedSize: Long) {
        if (expectedSize > 0 && part.length() != expectedSize) {
            throw IOException("Файл скачан не полностью")
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw RuntimeException("Не удалось сохранить файл")
    }

    /** Оставляет только файл keepName (и его .part), остальное в папке удаляет. */
    fun cleanupExcept(dir: File, keepName: String) {
        dir.listFiles()?.forEach {
            if (!it.name.startsWith(keepName)) it.delete()
        }
    }
}
