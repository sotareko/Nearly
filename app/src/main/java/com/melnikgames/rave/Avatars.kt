package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.ImageView
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import com.google.firebase.auth.FirebaseAuth

object Avatars {
    private const val SIZE = 192

    fun initials(ctx: Context, name: String, uid: String): Drawable {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val c = Canvas(bmp)
        paint.color = Util.avatarColor(uid)
        c.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = Color.WHITE
        paint.textSize = 52f
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        c.drawText(Util.initials(name), size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
        return BitmapDrawable(ctx.resources, bmp)
    }

    fun circle(ctx: Context, bmp: Bitmap): Drawable =
        RoundedBitmapDrawableFactory.create(ctx.resources, bmp).apply { isCircular = true }

    fun bind(view: ImageView, uid: String, name: String) {
        view.tag = uid
        view.setImageDrawable(initials(view.context, name, uid))
        load(view, uid, 0)
    }

    /** Если аватар в облаке не скачался — пробуем ещё несколько раз, пока строка всё ещё показывает этого пользователя. */
    private fun load(view: ImageView, uid: String, attempt: Int) {
        Profiles.get(uid) { p ->
            if (view.tag != uid) return@get
            val bmp = p.avatar
            if (bmp != null) {
                view.setImageDrawable(circle(view.context, bmp))
            } else if (!p.complete && attempt < 4) {
                view.postDelayed({
                    if (view.tag == uid) load(view, uid, attempt + 1)
                }, Profiles.RETRY_MS + 1000L)
            }
        }
    }

    fun bindMine(view: ImageView, store: Store) {
        val ctx = view.context
        view.tag = "mine"
        val bmp = Img.AVATAR.bitmap(ctx)
        view.setImageDrawable(
            if (bmp != null) circle(ctx, bmp)
            else initials(ctx, store.userName, FirebaseAuth.getInstance().currentUser?.uid ?: "me")
        )
    }

    fun saveMine(ctx: Context, bytes: ByteArray) = Img.AVATAR.save(ctx, bytes)
    fun deleteMine(ctx: Context) = Img.AVATAR.delete(ctx)
    fun mineBase64(ctx: Context): String? = Img.AVATAR.base64(ctx)

    /** Центральный квадрат 192×192 в JPEG; null, если фото не читается. */
    fun process(ctx: Context, uri: Uri): ByteArray? = try {
        Img.decode(ctx, uri) { w, h -> minOf(w, h) / 2 >= 256 }?.let { Img.jpeg(Img.fill(it, SIZE, SIZE)) }
    } catch (e: Throwable) {
        null
    }
}

