package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64

object Photos {
    const val MAX_BASE64_CHARS = 160 * 1024
    private val SIDES = intArrayOf(1024, 800, 640, 480, 360)
    private val QUALITIES = intArrayOf(80, 70, 60, 50)

    fun pick(activity: Activity, requestCode: Int, title: String) {
        val intent = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        activity.startActivityForResult(Intent.createChooser(intent, title), requestCode)
    }

    fun encodeAsync(ctx: Context, uri: Uri, callback: (String?) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val result = try {
                encode(app, uri)
            } catch (e: Throwable) {
                null
            }
            Handler(Looper.getMainLooper()).post { callback(result) }
        }.start()
    }

    /** JPEG в base64, не длиннее MAX_BASE64_CHARS: пробует размеры и качество от большего к меньшему. */
    private fun encode(ctx: Context, uri: Uri): String? {
        var src = Img.decode(ctx, uri) { w, h -> maxOf(w, h) / 2 >= SIDES[0] } ?: return null
        if (src.hasAlpha()) {
            val flat = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            Canvas(flat).apply {
                drawColor(Color.WHITE)
                drawBitmap(src, 0f, 0f, null)
            }
            src.recycle()
            src = flat
        }
        val longest = maxOf(src.width, src.height).toFloat()
        try {
            for (k in SIDES.map { minOf(1f, it / longest) }.distinct()) {
                val bmp = if (k < 1f) {
                    Bitmap.createScaledBitmap(src, maxOf(1, (src.width * k).toInt()), maxOf(1, (src.height * k).toInt()), true)
                } else src
                val b64 = QUALITIES.asList().firstNotNullOfOrNull { q ->
                    Base64.encodeToString(Img.jpeg(bmp, q), Base64.NO_WRAP).takeIf { it.length <= MAX_BASE64_CHARS }
                }
                if (bmp !== src) bmp.recycle()
                if (b64 != null) return b64
            }
        } finally {
            src.recycle()
        }
        return null
    }
}
