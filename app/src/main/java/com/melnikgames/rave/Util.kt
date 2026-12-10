package com.melnikgames.rave
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
object Util {
    const val LINK_HOST = "nearly-app.web.app"
    fun roomLink(code: String): String = "https://" + LINK_HOST + "/room/" + code
    fun roomLinkShort(code: String): String = LINK_HOST + "/room/" + code
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    fun randomCode(): String {
        val r = SecureRandom()
        val sb = StringBuilder()
        for (i in 0 until 6) sb.append(ALPHABET[r.nextInt(ALPHABET.length)])
        return sb.toString()
    }
    fun sha256(s: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        val sb = StringBuilder()
        for (b in digest) sb.append(String.format("%02x", b))
        return sb.toString()
    }
    fun formatTime(ms: Long): String {
        val t = if (ms < 0) 0L else ms / 1000
        val h = t / 3600
        val m = (t % 3600) / 60
        val s = t % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }
    fun formatDuration(ms: Long): String {
        val totalMin = ms / 60000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 -> "$h ч $m мин"
            totalMin > 0 -> "$m мин"
            ms > 0 -> "меньше минуты"
            else -> "0 мин"
        }
    }
    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "—"
        val mb = bytes / 1048576.0
        return if (mb >= 1024) String.format(Locale.US, "%.2f ГБ", mb / 1024)
        else String.format(Locale.US, "%.1f МБ", mb)
    }
    fun onlineText(n: Long): String {
        val m10 = n % 10
        val m100 = n % 100
        val word = when {
            m100 in 11..14 -> "человек"
            m10 == 1L -> "человек"
            m10 in 2..4 -> "человека"
            else -> "человек"
        }
        return "$n $word онлайн"
    }
    fun initials(name: String): String {
        val parts = name.trim().split(" ").filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(1).uppercase()
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
        }
    }
    fun avatarColor(uid: String): Int {
        val palette = intArrayOf(
            0xFF8B5CF6.toInt(), 0xFFEC4899.toInt(), 0xFF06B6D4.toInt(),
            0xFFF59E0B.toInt(), 0xFFF472B6.toInt(), 0xFFEF4444.toInt(),
            0xFF3B82F6.toInt(), 0xFFA855F7.toInt()
        )
        return palette[(uid.hashCode() and 0x7fffffff) % palette.size]
    }
    fun persist(ctx: Context, uri: Uri) {
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
        }
    }
    fun readVideoInfo(ctx: Context, uri: Uri): VideoInfo {
        var name = "video"
        var size = 0L
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (e: Exception) {
        }
        var duration = 0L
        try {
            val r = MediaMetadataRetriever()
            r.setDataSource(ctx, uri)
            duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            r.release()
        } catch (e: Exception) {
        }
        return VideoInfo(uri.toString(), name, size, duration)
    }
    fun readVideoInfoAsync(ctx: Context, uri: Uri, callback: (VideoInfo) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val info = readVideoInfo(app, uri)
            Handler(Looper.getMainLooper()).post { callback(info) }
        }.start()
    }
}
