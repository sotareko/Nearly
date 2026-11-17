package com.melnikgames.ravechat

import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Загрузка фото через тот же воркер, что и в Rave (проверяет Firebase-токен). */
object Uploader {
    private const val WORKER_URL = "https://rave-upload.melnikovsko.workers.dev/upload"
    private const val MAX_BYTES = 400 * 1024
    private class Unauthorized : RuntimeException("unauthorized")

    private val main = Handler(Looper.getMainLooper())

    /** callback вызывается в главном потоке: (url, ошибка). */
    fun upload(bytes: ByteArray, callback: (String?, String?) -> Unit) = run(bytes, false, callback)

    private fun run(bytes: ByteArray, forceRefresh: Boolean, callback: (String?, String?) -> Unit) {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            callback(null, "AUTH_REQUIRED")
            return
        }
        user.getIdToken(forceRefresh).addOnCompleteListener { task ->
            val token = if (task.isSuccessful) task.result?.token else null
            if (token == null) {
                callback(null, "TOKEN_ERROR")
                return@addOnCompleteListener
            }
            Thread {
                var url: String? = null
                var err: String? = null
                var unauthorized = false
                try {
                    if (bytes.size > MAX_BYTES) throw IllegalArgumentException("File too large")
                    url = put(bytes, token)
                } catch (e: Unauthorized) {
                    unauthorized = true
                    err = "AUTH_REJECTED"
                } catch (e: Exception) {
                    err = e.javaClass.simpleName + ": " + (e.message ?: "")
                }
                main.post {
                    if (unauthorized && !forceRefresh) run(bytes, true, callback) else callback(url, err)
                }
            }.start()
        }
    }

    private fun put(bytes: ByteArray, token: String): String {
        var last: Exception? = null
        for (attempt in 1..2) {
            try {
                return doPut(bytes, token)
            } catch (e: Unauthorized) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: RuntimeException("upload failed")
    }

    private fun doPut(bytes: ByteArray, token: String): String {
        val c = URL(WORKER_URL).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "PUT"
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.doOutput = true
            c.setFixedLengthStreamingMode(bytes.size)
            c.setRequestProperty("Content-Type", "image/jpeg")
            c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 401) throw Unauthorized()
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            return JSONObject(body).getString("url")
        } finally {
            c.disconnect()
        }
    }
}
