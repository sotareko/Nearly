package com.melnikgames.rave
import android.content.Context
import android.net.Uri
import android.widget.ImageView

object Banners {
    private const val WIDTH = 720
    private const val HEIGHT = 240

    fun bindMine(view: ImageView) = view.setImageBitmap(Img.BANNER.bitmap(view.context))
    fun saveMine(ctx: Context, bytes: ByteArray) = Img.BANNER.save(ctx, bytes)
    fun deleteMine(ctx: Context) = Img.BANNER.delete(ctx)
    fun mineBase64(ctx: Context): String? = Img.BANNER.base64(ctx)

    /** Центральная обрезка 3:1 до 720×240 в JPEG; null, если фото не читается. */
    fun process(ctx: Context, uri: Uri): ByteArray? = try {
        Img.decode(ctx, uri) { w, h -> w / 2 >= WIDTH && h / 2 >= HEIGHT }?.let { Img.jpeg(Img.fill(it, WIDTH, HEIGHT)) }
    } catch (e: Throwable) {
        null
    }
}
