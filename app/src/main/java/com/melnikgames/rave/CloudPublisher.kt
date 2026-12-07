package com.melnikgames.rave

import android.app.Activity
import android.net.Uri
import java.io.File

/**
 * Готовит и загружает выбранные варианты качества по очереди: сжатие (если нужно) → загрузка в S3.
 * Весь процесс держит UploadService (уведомление со шкалой), поэтому можно сворачивать приложение.
 * Все вызовы и колбэки — в главном потоке.
 */
object CloudPublisher {
    private const val MB = 1024L * 1024L

    class Variant(val key: String, val side: Int, val url: String, val size: Long) {
        val label: String get() = if (side <= 0 || key == "orig") "Оригинал" else side.toString() + "p"
    }

    class Handle {
        @Volatile
        var cancelled = false
        internal var job: VideoQuality.Job? = null
        internal var up: VideoTransfer.Handle? = null
        fun cancel() {
            cancelled = true
            job?.cancel()
            up?.cancel()
        }
    }

    fun publish(
        act: Activity,
        uri: Uri,
        size: Long,
        picks: List<VideoQuality.Option>,
        onStage: (String) -> Unit,
        onTranscode: (Int) -> Unit,
        onUpload: (Long, Long) -> Unit,
        onDone: (List<Variant>?, String?) -> Unit
    ): Handle {
        val h = Handle()
        val app = act.applicationContext
        val result = ArrayList<Variant>()
        var finished = false
        UploadService.batchStart(act) { h.cancel() }
        fun finish(list: List<Variant>?, err: String?) {
            if (finished) return
            finished = true
            UploadService.batchEnd(app, list != null, err)
            onDone(list, err)
        }
        fun step(i: Int) {
            if (h.cancelled) {
                finish(null, "CANCELLED")
                return
            }
            if (i >= picks.size) {
                finish(result, null)
                return
            }
            val o = picks[i]
            val tag = if (picks.size > 1) o.label + " (" + (i + 1) + " из " + picks.size + ")" else o.label
            fun upload(u: Uri, sz: Long, tmp: File?) {
                val title = "Загрузка · " + tag
                onStage(title)
                UploadService.batchUpdate(title, 0, "")
                h.up = VideoTransfer.upload(app, u, sz, null,
                    { d, t ->
                        onUpload(d, t)
                        val pct = if (t > 0L) (d * 100L / t).toInt().coerceIn(0, 100) else 0
                        UploadService.batchUpdate(title, pct, "" + pct + "% · " + (d / MB) + " из " + (t / MB) + " МБ")
                    },
                    { url, err ->
                        tmp?.delete()
                        h.up = null
                        if (h.cancelled || err == "CANCELLED") {
                            finish(null, "CANCELLED")
                        } else if (url == null) {
                            finish(null, err ?: "ошибка")
                        } else {
                            result.add(Variant(o.key, o.side, url, sz))
                            step(i + 1)
                        }
                    })
            }
            if (o.side == 0) {
                upload(uri, size, null)
            } else {
                val title = "Сжатие · " + tag
                onStage(title)
                UploadService.batchUpdate(title, 0, "")
                val f = File(app.cacheDir, "q_" + o.key + ".mp4")
                h.job = VideoQuality.transcode(app, uri, o, f,
                    { p ->
                        onTranscode(p)
                        UploadService.batchUpdate(title, p, "" + p + "%")
                    },
                    { err ->
                        h.job = null
                        if (h.cancelled || err == "CANCELLED") {
                            f.delete()
                            finish(null, "CANCELLED")
                        } else if (err != null) {
                            f.delete()
                            finish(null, err)
                        } else {
                            upload(Uri.fromFile(f), f.length(), f)
                        }
                    })
            }
        }
        step(0)
        return h
    }
}
