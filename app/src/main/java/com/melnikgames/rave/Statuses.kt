package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Base64

/**
 * Статус профиля: может поставить любой. У кого есть корона или наручники, статус заменяет их.
 * В базе: profiles/{uid}/statusUrl. Пока статуса нет, на его месте корона / наручники.
 */
object Statuses {
    private const val KEY = "status_url"

    /** Причина последней неудачи (показываем в тосте, чтобы было видно, что именно не сработало). */
    @Volatile
    var lastError: String = ""

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("rave_media", Context.MODE_PRIVATE)

    fun mineUrl(ctx: Context): String? = prefs(ctx).getString(KEY, null)?.takeIf { it.isNotEmpty() }

    /** Центральный квадрат 256×256 в JPEG; null, если фото не читается. Вызывать не в главном потоке. */
    fun process(ctx: Context, uri: Uri): ByteArray? =
        Img.cover(ctx, uri, 256, 256) { w, h -> minOf(w, h) / 2 >= 256 }

    /** Загрузка через воркер, ссылка в профиль. done вызывается в главном потоке: готовая картинка или null. */
    fun saveMine(ctx: Context, bytes: ByteArray, done: (Bitmap?) -> Unit) {
        val app = ctx.applicationContext
        Fb.withUid({ uid ->
            Uploader.uploadBase64(Base64.encodeToString(bytes, Base64.NO_WRAP)) { url, err ->
                if (url == null) {
                    lastError = "загрузка: " + (err ?: "?")
                    done(null)
                    return@uploadBase64
                }
                Fb.db.getReference("profiles").child(uid).child("statusUrl").setValue(url)
                    .addOnCompleteListener { t ->
                        if (t.isSuccessful) {
                            prefs(app).edit().putString(KEY, url).apply()
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            AdminCrown.putStatus(uid, bmp)
                            done(bmp)
                        } else {
                            lastError = "база: " + (t.exception?.message ?: "?")
                            done(null)
                        }
                    }
            }
        }, { lastError = "нет входа"; done(null) })
    }

    /** Убирает статус: на его месте снова корона / наручники. */
    fun removeMine(ctx: Context, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        Fb.withUid({ uid ->
            Fb.db.getReference("profiles").child(uid).child("statusUrl").removeValue()
                .addOnCompleteListener { t ->
                    if (t.isSuccessful) {
                        prefs(app).edit().remove(KEY).apply()
                        AdminCrown.putStatus(uid, null)
                        done(true)
                    } else {
                        done(false)
                    }
                }
        }, { done(false) })
    }

    /**
     * Ссылка на мой статус для Profiles.publishMine (она перезаписывает профиль целиком и иначе стёрла бы статус).
     * Если локально ссылки нет (новый телефон), берём её из облака.
     */
    fun carry(ctx: Context, uid: String, cb: (String?) -> Unit) {
        val app = ctx.applicationContext
        val saved = mineUrl(app)
        if (saved != null) {
            cb(saved)
            return
        }
        Fb.db.getReference("profiles").child(uid).child("statusUrl").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> cb(null) }) { s ->
                val u = (s.value as? String) ?: ""
                if (u.isNotEmpty()) {
                    prefs(app).edit().putString(KEY, u).apply()
                    cb(u)
                } else {
                    cb(null)
                }
            }
        )
    }
}
