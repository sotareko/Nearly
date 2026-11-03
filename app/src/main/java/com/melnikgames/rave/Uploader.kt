package com.melnikgames.rave
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
object Uploader {
    private const val WORKER_URL = "https://rave-upload.melnikovsko.workers.dev/upload"
    private const val MAX_BYTES = 400 * 1024
    private class UnauthorizedException : RuntimeException("unauthorized")
    private val main = Handler(Looper.getMainLooper())
    fun uploadBase64(base64: String, callback: (String?, String?) -> Unit) {
        run(base64, false, callback)
    }
    private fun run(base64: String, forceRefresh: Boolean, callback: (String?, String?) -> Unit) {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            callback(null, "AUTH_REQUIRED")
            return
        }
        user.getIdToken(forceRefresh).addOnCompleteListener { task ->
            val token = if (task.isSuccessful) task.result?.token else null
            if (token == null) {
                callback(null, "TOKEN_ERROR: " + (task.exception?.message ?: "unknown"))
                return@addOnCompleteListener
            }
            Thread {
                var url: String? = null
                var err: String? = null
                var unauthorized = false
                try {
                    val bytes = Base64.decode(base64, Base64.DEFAULT)
                    if (bytes.size > MAX_BYTES) throw IllegalArgumentException("File too large")
                    url = upload(bytes, token)
                } catch (e: UnauthorizedException) {
                    unauthorized = true
                    err = "AUTH_REJECTED"
                } catch (e: Exception) {
                    err = e.javaClass.simpleName + ": " + (e.message ?: "")
                } catch (e: OutOfMemoryError) {
                    err = "OutOfMemoryError"
                }
                main.post {
                    if (unauthorized && !forceRefresh) {
                        run(base64, true, callback)
                    } else {
                        callback(url, err)
                    }
                }
            }.start()
        }
    }
    private fun mimeOf(b: ByteArray): String = when {
        b.size > 3 && b[0] == 0x89.toByte() && b[1] == 0x50.toByte() -> "image/png"
        b.size > 3 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() -> "image/gif"
        b.size > 11 && b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte() -> "image/webp"
        else -> "image/jpeg"
    }
    private fun upload(bytes: ByteArray, token: String): String {
        var last: Exception? = null
        for (attempt in 1..2) {
            try {
                return doUpload(bytes, token)
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: RuntimeException("upload failed")
    }
    private fun doUpload(bytes: ByteArray, token: String): String {
        val c = URL(WORKER_URL).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "PUT"
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.doOutput = true
            c.setFixedLengthStreamingMode(bytes.size)
            c.setRequestProperty("Content-Type", mimeOf(bytes))
            c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 401) throw UnauthorizedException()
            if (code !in 200..299) throw RuntimeException("HTTP $code $body")
            return JSONObject(body).getString("url")
        } finally {
            c.disconnect()
        }
    }
}
