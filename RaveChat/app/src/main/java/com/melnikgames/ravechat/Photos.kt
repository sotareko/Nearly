package com.melnikgames.ravechat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

object Photos {
    private val SIDES = intArrayOf(1280, 1024, 800, 640, 480, 360)
    private val QUALITIES = intArrayOf(82, 70, 60, 50)

    fun pick(activity: Activity, requestCode: Int, title: String) {
        val intent = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        activity.startActivityForResult(Intent.createChooser(intent, title), requestCode)
    }

    private fun rotation(ctx: Context, uri: Uri): Int = try {
        ctx.contentResolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    } catch (e: Exception) {
        0
    }

    /** JPEG не больше [maxBytes]: пробует размеры и качество от большего к меньшему. Вызывать не в главном потоке. */
    fun encode(ctx: Context, uri: Uri, maxBytes: Int): ByteArray? {
        return try {
            val cr = ctx.contentResolver
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= SIDES[0]) s *= 2
            var src = cr.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
            } ?: return null
            val deg = rotation(ctx, uri)
            if (deg != 0) {
                val r = Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
                if (r !== src) src.recycle()
                src = r
            }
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
                for (side in SIDES) {
                    val k = minOf(1f, side / longest)
                    val bmp = if (k < 1f) {
                        Bitmap.createScaledBitmap(src, maxOf(1, (src.width * k).toInt()), maxOf(1, (src.height * k).toInt()), true)
                    } else src
                    for (q in QUALITIES) {
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
                        if (out.size() <= maxBytes) {
                            if (bmp !== src) bmp.recycle()
                            return out.toByteArray()
                        }
                    }
                    if (bmp !== src) bmp.recycle()
                }
            } finally {
                src.recycle()
            }
            null
        } catch (e: Throwable) {
            null
        }
    }
}
