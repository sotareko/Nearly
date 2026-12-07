package com.melnikgames.rave

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File

/**
 * Варианты качества для облачной комнаты. Качество считается по короткой стороне кадра
 * (1080p, 720p…), выше качества исходного видео вариантов не бывает.
 * Сжатие делает Media3 Transformer на телефоне (H.264 + AAC, mp4).
 */
object VideoQuality {
    private val LADDER = intArrayOf(2160, 1440, 1080, 900, 720, 576, 480, 360, 288, 240, 180, 144)
    private val main = Handler(Looper.getMainLooper())

    class Source(val w: Int, val h: Int, val bitrate: Long)

    /** side = 0 — исходный файл без сжатия. */
    class Option(
        val key: String,
        val side: Int,
        val label: String,
        val outW: Int,
        val outH: Int,
        val bitrate: Int,
        val estBytes: Long
    )

    class Job {
        @Volatile
        var cancelled = false
        internal var tr: Transformer? = null
        internal var poll: Runnable? = null
        fun cancel() {
            cancelled = true
            main.post {
                val p = poll
                if (p != null) main.removeCallbacks(p)
                try {
                    tr?.cancel()
                } catch (e: Exception) {
                }
                tr = null
            }
        }
    }

    fun originalOption(size: Long, label: String = "Оригинал"): Option =
        Option("orig", 0, label, 0, 0, 0, size)

    /** Размер кадра и битрейт исходника. Вызывать не в главном потоке. */
    fun probe(ctx: Context, uri: Uri): Source? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) {
                val t = w
                w = h
                h = t
            }
            val br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            if (w <= 0 || h <= 0) null else Source(w, h, br)
        } catch (e: Exception) {
            null
        } finally {
            try {
                r.release()
            } catch (e: Exception) {
            }
        }
    }

    private fun even(x: Double): Int {
        val v = (Math.round(x / 2.0) * 2L).toInt()
        return if (v < 2) 2 else v
    }

    /** Оригинал и все ступени ниже него, у которых получится файл меньше исходного. */
    fun options(src: Source?, durationMs: Long, size: Long): List<Option> {
        val out = ArrayList<Option>()
        val srcSide = if (src != null) minOf(src.w, src.h) else 0
        out.add(originalOption(size, if (srcSide > 0) "Оригинал · " + srcSide + "p" else "Оригинал"))
        if (src == null || srcSide <= 0) return out
        val sec = maxOf(durationMs, 1000L) / 1000.0
        val srcBr = if (src.bitrate > 0L) src.bitrate else (size * 8L / sec).toLong()
        for (s in LADDER) {
            if (s >= srcSide) continue
            val k = s.toDouble() / srcSide.toDouble()
            val ow = even(src.w * k)
            val oh = even(src.h * k)
            val pix = ow.toLong() * oh.toLong()
            var br = (pix * 30L * 0.08).toLong().coerceIn(120000L, 16000000L)
            val cap = (srcBr * 0.9).toLong().coerceAtLeast(120000L)
            if (br > cap) br = cap
            val est = ((br + 96000L) * sec / 8.0).toLong()
            if (est >= size) continue
            out.add(Option("q" + s, s, s.toString() + "p", ow, oh, br.toInt(), est))
        }
        return out
    }

    /** Сжимает uri в out. onProgress — проценты, onDone(null) — успех. Всё в главном потоке. */
    fun transcode(
        ctx: Context,
        uri: Uri,
        opt: Option,
        out: File,
        onProgress: (Int) -> Unit,
        onDone: (String?) -> Unit
    ): Job {
        val job = Job()
        val app = ctx.applicationContext
        main.post {
            if (job.cancelled) {
                onDone("CANCELLED")
                return@post
            }
            try {
                out.parentFile?.mkdirs()
                if (out.exists()) out.delete()
                val enc = DefaultEncoderFactory.Builder(app)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(opt.bitrate).build()
                    )
                    .build()
                val poll = object : Runnable {
                    override fun run() {
                        val t = job.tr ?: return
                        val ph = ProgressHolder()
                        if (t.getProgress(ph) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(ph.progress)
                        }
                        main.postDelayed(this, 400L)
                    }
                }
                job.poll = poll
                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        main.removeCallbacks(poll)
                        job.tr = null
                        onProgress(100)
                        onDone(null)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        main.removeCallbacks(poll)
                        job.tr = null
                        out.delete()
                        onDone("Не удалось сжать видео: " + (exportException.message ?: "ошибка кодека"))
                    }
                }
                val t = Transformer.Builder(app)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(enc)
                    .addListener(listener)
                    .build()
                job.tr = t
                val effects: List<Effect> = listOf(Presentation.createForHeight(opt.outH))
                val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))
                    .setEffects(Effects(emptyList(), effects))
                    .build()
                t.start(item, out.absolutePath)
                main.postDelayed(poll, 400L)
            } catch (e: Exception) {
                job.tr = null
                onDone("Не удалось сжать видео: " + (e.message ?: e.javaClass.simpleName))
            }
        }
        return job
    }
}
