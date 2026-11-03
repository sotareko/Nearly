package com.melnikgames.rave
import android.app.Activity
import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.AttributeSet
import android.util.Base64
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.InputStream
class ChatEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.editTextStyle
) : AppCompatEditText(context, attrs, defStyleAttr) {
    var onStickerReceived: ((String) -> Unit)? = null
    var onStickerError: ((Int) -> Unit)? = null
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs)
        if (base == null) {
            StickerLog.add("ime", "super.onCreateInputConnection вернул null")
            return null
        }
        EditorInfoCompat.setContentMimeTypes(outAttrs, MIME_TYPES)
        StickerLog.add(
            "ime",
            "поле ввода готово принимать image/*; клавиатура: " + StickerLog.currentIme(context)
        )
        val listener = InputConnectionCompat.OnCommitContentListener { info, flags, _ ->
            handleCommit(info, flags)
        }
        return InputConnectionCompat.createWrapper(base, outAttrs, listener)
    }
    private fun findActivity(): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
    private fun openStream(resolver: ContentResolver, uri: Uri): InputStream? {
        try {
            return resolver.openInputStream(uri)
        } catch (e: FileNotFoundException) {
            val auth = uri.authority
            if (auth != null && auth.contains('@')) {
                val fixed = uri.buildUpon().authority(auth.substringAfter('@')).build()
                StickerLog.add(
                    "read",
                    "провайдер для " + auth + " не найден, пробуем без префикса пользователя: " + fixed
                )
                return resolver.openInputStream(fixed)
            }
            throw e
        }
    }
    private fun handleCommit(info: InputContentInfoCompat, flags: Int): Boolean {
        var mime = "?"
        try {
            val d = info.description
            if (d.mimeTypeCount > 0) mime = d.getMimeType(0)
        } catch (e: Exception) {
        }
        StickerLog.add(
            "commit",
            "клавиатура прислала контент: mime=" + mime +
                    ", uri=" + info.contentUri +
                    ", flags=" + flags +
                    ", API=" + Build.VERSION.SDK_INT
        )
        val needPermission = Build.VERSION.SDK_INT >= 25 &&
                (flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0
        if (needPermission) {
            try {
                info.requestPermission()
                StickerLog.add("perm", "requestPermission() вызван")
            } catch (e: Exception) {
                StickerLog.add("perm", "requestPermission() упал, commitContent отклонён", e)
                return false
            }
        } else {
            StickerLog.add("perm", "requestPermission не требуется (flags=" + flags + ")")
        }
        val resolver = context.applicationContext.contentResolver
        Thread {
            var result: String? = null
            var reason = "Не удалось прочитать стикер от клавиатуры"
            var errorRes = R.string.sticker_failed
            try {
                val stream = openStream(resolver, info.contentUri)
                if (stream == null) {
                    StickerLog.add("read", "openInputStream вернул null (провайдер не отдал данные)")
                } else {
                    var bytes: ByteArray? = null
                    stream.use { s ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = s.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_RAW_BYTES) {
                                out.reset()
                                total = -1
                                break
                            }
                            out.write(buf, 0, n)
                        }
                        if (total > 0) bytes = out.toByteArray()
                        if (total < 0) {
                            errorRes = R.string.sticker_too_large
                            reason = "Файл больше " + (MAX_RAW_BYTES / 1024) + " КБ"
                        }
                        if (total == 0) reason = "Клавиатура отдала пустой файл"
                    }
                    val data = bytes
                    if (data != null) {
                        StickerLog.add("read", "прочитано " + data.size + " байт")
                        val res = prepare(data)
                        if (res == null) {
                            errorRes = R.string.sticker_too_large
                            reason = "Не удалось уложиться в 100 КБ даже после сжатия (исходник " +
                                    data.size + " байт)"
                        } else {
                            result = res
                        }
                    } else {
                        StickerLog.add("read", reason)
                    }
                }
            } catch (e: OutOfMemoryError) {
                result = null
                errorRes = R.string.sticker_too_large
                reason = "Не хватило памяти при обработке стикера"
                StickerLog.add("read", reason, e)
            } catch (e: Exception) {
                result = null
                reason = "Ошибка чтения: " + e.javaClass.simpleName + ": " + (e.message ?: "")
                if (e is FileNotFoundException && (e.message ?: "").contains("No content provider")) {
                    reason += " (вероятно, пакет клавиатуры не виден приложению: нужен <queries> в AndroidManifest.xml)"
                }
                StickerLog.add("read", "исключение при чтении/обработке", e)
            } finally {
                if (needPermission) {
                    try {
                        info.releasePermission()
                    } catch (e: Exception) {
                        StickerLog.add("perm", "releasePermission() упал", e)
                    }
                }
            }
            val r = result
            val why = reason
            post {
                if (r != null) {
                    StickerLog.add("ok", "стикер готов к отправке, base64 " + r.length + " симв.")
                    onStickerReceived?.invoke(r)
                } else {
                    StickerLog.add("fail", why)
                    val act = findActivity()
                    if (act != null && !act.isFinishing) {
                        StickerLog.show(act)
                    } else {
                        onStickerError?.invoke(errorRes)
                    }
                }
            }
        }.start()
        return true
    }
    private fun prepare(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        if (bytes.size <= DIRECT_MAX_BYTES) {
            StickerLog.add("prepare", "размер " + bytes.size + " Б — отправляем без пережатия")
            return Base64.encodeToString(bytes, Base64.NO_WRAP)
        }
        return compress(bytes)
    }
    private fun compress(bytes: ByteArray): String? {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) {
            StickerLog.add("compress", "не удалось определить размеры картинки (не изображение?), mime=" + bounds.outMimeType)
            return null
        }
        var sample = 1
        while (maxOf(w, h) / sample > 1024) sample *= 2
        StickerLog.add("compress", "исходник " + w + "x" + h + " (" + bounds.outMimeType + "), " + bytes.size + " Б, sample=" + sample)
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (src == null) {
            StickerLog.add("compress", "decodeByteArray вернул null")
            return null
        }
        try {
            val longest = maxOf(src.width, src.height).toFloat()
            var smallest = 0
            for (side in intArrayOf(384, 256, 192, 128)) {
                val scale = minOf(1f, side / longest)
                val bmp = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        src,
                        maxOf(1, (src.width * scale).toInt()),
                        maxOf(1, (src.height * scale).toInt()),
                        true
                    )
                } else {
                    src
                }
                for (q in intArrayOf(90, 75, 60)) {
                    val out = ByteArrayOutputStream()
                    bmp.compress(webpFormat(), q, out)
                    val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    smallest = b64.length
                    if (b64.length <= MAX_BASE64_CHARS) {
                        StickerLog.add(
                            "compress",
                            "уложились: сторона " + side + ", качество " + q + ", base64 " + b64.length
                        )
                        if (bmp !== src) bmp.recycle()
                        return b64
                    }
                }
                if (bmp !== src) bmp.recycle()
            }
            StickerLog.add("compress", "не уложились даже в 128 px / качество 60 (последний результат " + smallest + " симв.)")
        } finally {
            src.recycle()
        }
        return null
    }
    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else Bitmap.CompressFormat.WEBP
    companion object {
        const val MAX_BASE64_CHARS = 100 * 1024
        private val MIME_TYPES = arrayOf("image/*", "image/png", "image/gif", "image/webp")
        private const val DIRECT_MAX_BYTES = 60 * 1024
        private const val MAX_RAW_BYTES = 6 * 1024 * 1024
    }
}
