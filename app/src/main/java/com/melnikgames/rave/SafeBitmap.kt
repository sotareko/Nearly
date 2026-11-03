package com.melnikgames.rave
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
object SafeBitmap {
    private const val MAX_B64 = 400000
    private const val MAX_SIDE_HARD = 4096
    private const val MAX_PIXELS = 12000000L
    fun decode(b64: String?, maxSide: Int = 1024): Bitmap? {
        if (b64.isNullOrEmpty() || b64.length > MAX_B64) return null
        return try {
            decodeBytes(Base64.decode(b64, Base64.DEFAULT), maxSide)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }
    fun decodeBytes(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0 || w > MAX_SIDE_HARD || h > MAX_SIDE_HARD) return null
        if (w.toLong() * h.toLong() > MAX_PIXELS) return null
        var sample = 1
        while (w / sample > maxSide || h / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
