package com.melnikgames.rave

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object S3 {
    private const val HOST = "s3.twcstorage.ru"
    private const val BUCKET = "rave-media-2026"
    private const val ACCESS = "K2P5JU0MO9AZWWOP1MW3"
    private const val SECRET = "IDnPXUIODo5OoaRHJt0jGDFoGeznZF0XcUQsRpXW"
    private const val REGION = "ru-1"

    private fun hmac(key: ByteArray, s: String): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        return m.doFinal(s.toByteArray(Charsets.UTF_8))
    }

    private fun hex(b: ByteArray) = b.joinToString("") { String.format("%02x", it) }
    private fun sha(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        .replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

    /** Тело ответа или null при ошибке. Только не из главного потока. */
    fun request(method: String, key: String, query: Map<String, String> = emptyMap(), body: ByteArray? = null): ByteArray? {
        return try {
            val payload = body ?: ByteArray(0)
            val path = "/$BUCKET" + (if (key.isEmpty()) "" else "/" + key.split("/").joinToString("/") { enc(it) })
            val q = query.toSortedMap().entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
            val now = Date()
            val f1 = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val f2 = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val amz = f1.format(now)
            val day = f2.format(now)
            val ph = sha(payload)
            val canonical = method + "\n" + path + "\n" + q + "\n" +
                "host:" + HOST + "\nx-amz-content-sha256:" + ph + "\nx-amz-date:" + amz + "\n\n" +
                "host;x-amz-content-sha256;x-amz-date\n" + ph
            val scope = "$day/$REGION/s3/aws4_request"
            val sts = "AWS4-HMAC-SHA256\n$amz\n$scope\n" + sha(canonical.toByteArray(Charsets.UTF_8))
            val k = hmac(hmac(hmac(hmac(("AWS4" + SECRET).toByteArray(Charsets.UTF_8), day), REGION), "s3"), "aws4_request")
            val auth = "AWS4-HMAC-SHA256 Credential=$ACCESS/$scope, SignedHeaders=host;x-amz-content-sha256;x-amz-date, Signature=" +
                hex(hmac(k, sts))
            val c = URL("https://" + HOST + path + (if (q.isEmpty()) "" else "?$q")).openConnection() as HttpURLConnection
            c.requestMethod = method
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("x-amz-date", amz)
            c.setRequestProperty("x-amz-content-sha256", ph)
            c.setRequestProperty("Authorization", auth)
            if (body != null) {
                c.doOutput = true
                c.setFixedLengthStreamingMode(payload.size)
                c.outputStream.use { it.write(payload) }
            }
            if (c.responseCode in 200..299) c.inputStream.use { it.readBytes() } else null
        } catch (e: Exception) {
            null
        }
    }

    fun put(key: String, text: String) = request("PUT", key, body = text.toByteArray(Charsets.UTF_8)) != null

    fun get(key: String) = request("GET", key)?.toString(Charsets.UTF_8)

    /** Все ключи с префиксом строго после after, по возрастанию. null при ошибке. */
    fun list(prefix: String, after: String?): List<String>? {
        val out = ArrayList<String>()
        var token: String? = null
        while (true) {
            val q = HashMap<String, String>()
            q["list-type"] = "2"
            q["prefix"] = prefix
            q["encoding-type"] = "url"
            if (token != null) q["continuation-token"] = token else if (after != null) q["start-after"] = after
            val xml = request("GET", "", q)?.toString(Charsets.UTF_8) ?: return null
            for (m in Regex("<Key>([^<]+)</Key>").findAll(xml)) out.add(java.net.URLDecoder.decode(m.groupValues[1], "UTF-8"))
            token = Regex("<NextContinuationToken>([^<]+)</NextContinuationToken>").find(xml)
                ?.groupValues?.get(1)?.replace("&amp;", "&")
            if (token == null) break
        }
        return out
    }
}
