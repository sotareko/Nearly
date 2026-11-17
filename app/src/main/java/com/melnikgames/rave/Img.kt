package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File

/** Общие помощники для картинок: чтение с уменьшением, EXIF-поворот, обрезка, JPEG, файл «моей» картинки. */
object Img {
    val AVATAR = MyImage("avatar")
    val BANNER = MyImage("banner")

    fun mine(kind: String) = if (kind == "avatar") AVATAR else BANNER

    fun rotation(ctx: Context, uri: Uri): Int = try {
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

    fun rotate(b: Bitmap, deg: Int): Bitmap {
        if (deg == 0) return b
        val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
        if (r !== b) b.recycle()
        return r
    }

    /** Читает картинку с EXIF-поворотом; пока [shouldHalve] (текущие ширина/высота) true — уменьшает вдвое. */
    fun decode(ctx: Context, uri: Uri, shouldHalve: (Int, Int) -> Boolean): Bitmap? {
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var w = o.outWidth
        var h = o.outHeight
        if (w <= 0 || h <= 0) return null
        var s = 1
        while (shouldHalve(w, h)) {
            s *= 2
            w /= 2
            h /= 2
        }
        val src = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
        } ?: return null
        return rotate(src, rotation(ctx, uri))
    }

    /** Файл с уменьшением до [maxSide]; null, если это не картинка. */
    fun decodeFile(path: String, maxSide: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1
        while (o.outWidth / s > maxSide || o.outHeight / s > maxSide) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    } catch (e: Throwable) {
        null
    }

    /** Центральная обрезка и масштаб до w×h. */
    fun fill(src: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val k = maxOf(w / src.width.toFloat(), h / src.height.toFloat())
        val m = Matrix().apply {
            setScale(k, k)
            postTranslate((w - src.width * k) / 2f, (h - src.height * k) / 2f)
        }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        return out
    }

    fun jpeg(b: Bitmap, q: Int = 82): ByteArray =
        ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()

    /** Читает фото, режет по центру до w×h, кодирует в JPEG; null, если фото не читается. */
    fun cover(ctx: Context, uri: Uri, w: Int, h: Int, shouldHalve: (Int, Int) -> Boolean): ByteArray? = try {
        decode(ctx, uri, shouldHalve)?.let { jpeg(fill(it, w, h)) }
    } catch (e: Throwable) {
        null
    }
}

/** Моя картинка профиля (аватар или баннер): файл во внутренней папке + служебные метки загрузки. */
class MyImage(private val kind: String) {
    private fun file(ctx: Context) = File(ctx.filesDir, "$kind.jpg")

    fun save(ctx: Context, bytes: ByteArray) = file(ctx).writeBytes(bytes)

    /** Удаляет файл и метки облака: иначе незавершённое восстановление вернёт удалённое фото. */
    fun delete(ctx: Context) {
        file(ctx).delete()
        ctx.getSharedPreferences("rave_media", Context.MODE_PRIVATE).edit()
            .remove(kind + "_url").remove(kind + "_hash").remove(kind + "_pending").apply()
    }

    fun base64(ctx: Context): String? = try {
        Base64.encodeToString(file(ctx).readBytes(), Base64.NO_WRAP)
    } catch (e: Exception) {
        null
    }

    fun bitmap(ctx: Context): Bitmap? = file(ctx).let { if (it.exists()) Img.decodeFile(it.path, 1024) else null }
}
