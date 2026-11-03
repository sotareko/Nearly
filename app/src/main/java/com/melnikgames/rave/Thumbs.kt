package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors
object Thumbs {
    private const val MAX_SIDE = 256
    private val cache = LruCache<String, Bitmap>(40)
    private val failed = HashSet<String>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    fun load(ctx: Context, uri: String, view: ImageView) {
        view.tag = uri
        val cached = cache.get(uri)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        view.setImageDrawable(null)
        if (failed.contains(uri)) return
        val app = ctx.applicationContext
        pool.execute {
            var result: Bitmap? = null
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(app, Uri.parse(uri))
                val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: r.getFrameAtTime()
                if (frame != null) {
                    val s = MAX_SIDE.toFloat() / maxOf(frame.width, frame.height)
                    result = if (s < 1f) {
                        Bitmap.createScaledBitmap(
                            frame,
                            (frame.width * s).toInt().coerceAtLeast(1),
                            (frame.height * s).toInt().coerceAtLeast(1),
                            true
                        )
                    } else frame
                }
            } catch (e: Exception) {
            } finally {
                try {
                    r.release()
                } catch (e: Exception) {
                }
            }
            val bmp = result
            main.post {
                if (bmp != null) {
                    cache.put(uri, bmp)
                    if (view.tag == uri) view.setImageBitmap(bmp)
                } else {
                    failed.add(uri)
                }
            }
        }
    }
}
