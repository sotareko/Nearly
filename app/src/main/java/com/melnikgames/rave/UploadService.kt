package com.melnikgames.rave

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Загрузка видео в фоне. Сам обмен с S3 по-прежнему делает VideoTransfer,
 * сервис держит процесс живым и показывает уведомление со шкалой.
 *
 * Использование: вместо VideoTransfer.upload(...) вызывать UploadService.upload(...)
 * с теми же аргументами. Всё состояние трогаем только из главного потока.
 */
class UploadService : Service() {

    companion object {
        private const val CHANNEL = "video_upload"
        private const val ID_PROGRESS = 4101
        private const val ID_RESULT = 4102
        private const val MB = 1024L * 1024L
        const val ACTION_CANCEL = "com.melnikgames.rave.action.UPLOAD_CANCEL"
        const val EXTRA_OPEN_UPLOAD = "open_upload_dialog"

        var running = false
            private set
        private var handle: VideoTransfer.Handle? = null
        private var openClass: Class<*>? = null
        private var doneBytes = 0L
        private var totalBytes = 0L
        private var cancelling = false
        private var uiProgress: ((Long, Long) -> Unit)? = null
        private var uiDone: ((String?, String?) -> Unit)? = null
        private var pending: Pair<String?, String?>? = null
        private var instance: UploadService? = null
        var batchActive = false
            private set
        private var batchTitle = ""
        private var batchText = ""
        private var batchPct = 0
        private var batchCancel: (() -> Unit)? = null

        /** Пакетная работа (сжатие + загрузка нескольких качеств): сервис и уведомление живут до batchEnd. */
        fun batchStart(ctx: Context, onCancel: () -> Unit) {
            val app = ctx.applicationContext
            batchActive = true
            batchTitle = "Подготовка…"
            batchText = ""
            batchPct = 0
            batchCancel = onCancel
            cancelling = false
            openClass = (ctx as? Activity)?.javaClass
            try {
                ContextCompat.startForegroundService(app, Intent(app, UploadService::class.java))
            } catch (e: Exception) {
                // без уведомления всё равно пойдёт
            }
        }

        fun batchUpdate(title: String, pct: Int, text: String) {
            batchTitle = title
            batchPct = pct
            batchText = text
            instance?.refresh(false)
        }

        fun batchEnd(app: Context, ok: Boolean, err: String?) {
            batchActive = false
            batchCancel = null
            instance?.stopWork()
            if (err != "CANCELLED") showResult(app, if (ok) "ok" else null, err)
        }

        /** Замена VideoTransfer.upload: те же аргументы, тот же результат. */
        fun upload(
            ctx: Context,
            uri: Uri,
            size: Long,
            mime: String?,
            onProgress: (Long, Long) -> Unit,
            onDone: (String?, String?) -> Unit
        ): VideoTransfer.Handle {
            val app = ctx.applicationContext
            if (running) {
                Handler(Looper.getMainLooper()).post { onDone(null, "Уже идёт другая загрузка") }
                return VideoTransfer.Handle()
            }
            running = true
            cancelling = false
            doneBytes = 0L
            totalBytes = size
            pending = null
            openClass = (ctx as? Activity)?.javaClass
            uiProgress = onProgress
            uiDone = onDone
            try {
                ContextCompat.startForegroundService(app, Intent(app, UploadService::class.java))
            } catch (e: Exception) {
                // без уведомления загрузка всё равно пойдёт
            }
            val h = VideoTransfer.upload(app, uri, size, mime,
                { d, t ->
                    doneBytes = d
                    totalBytes = t
                    instance?.refresh(false)
                    uiProgress?.invoke(d, t)
                },
                { url, err -> finish(app, url, err) })
            handle = h
            return h
        }

        /** Экран вызывает при открытии: получает текущий прогресс или результат, пришедший без него. */
        fun attach(onProgress: (Long, Long) -> Unit, onDone: (String?, String?) -> Unit) {
            val p = pending
            if (p != null) {
                pending = null
                onDone(p.first, p.second)
                return
            }
            uiProgress = onProgress
            uiDone = onDone
            if (running) onProgress(doneBytes, totalBytes)
        }

        /** Вызывать в onDestroy экрана, чтобы не держать Activity в памяти. */
        fun detach() {
            uiProgress = null
            uiDone = null
        }

        fun cancel() {
            cancelling = true
            handle?.cancel()
            batchCancel?.invoke()
            instance?.refresh(true)
        }

        private fun finish(app: Context, url: String?, err: String?) {
            running = false
            handle = null
            val cb = uiDone
            uiProgress = null
            uiDone = null
            if (cb != null) cb(url, err) else pending = Pair(url, err)
            instance?.stopWork()
            if (err != "CANCELLED") showResult(app, url, err)
        }

        private fun ensureChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Загрузка видео", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }

        private fun openIntent(app: Context): PendingIntent {
            val cls = openClass
            val i = if (cls != null) Intent(app, cls)
            else app.packageManager.getLaunchIntentForPackage(app.packageName) ?: Intent()
            i.putExtra(EXTRA_OPEN_UPLOAD, true)
            i.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            return PendingIntent.getActivity(
                app, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun showResult(app: Context, url: String?, err: String?) {
            ensureChannel(app)
            val ok = url != null
            val n = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle(if (ok) "Видео загружено" else "Не удалось загрузить видео")
                .setContentText(if (ok) "Можно вернуться в приложение" else (err ?: ""))
                .setContentIntent(openIntent(app))
                .setAutoCancel(true)
                .build()
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(ID_RESULT, n)
        }
    }

    private var lastNotify = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            if (running || batchActive) cancel() else stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val n = build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID_PROGRESS, n)
        }
        if (!running && !batchActive) stopWork()
        return START_NOT_STICKY
    }

    fun refresh(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastNotify < 500L) return
        lastNotify = now
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ID_PROGRESS, build())
    }

    fun stopWork() {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun build(): Notification {
        val total = totalBytes
        val done = doneBytes
        val pct = if (batchActive) batchPct.coerceIn(0, 100)
        else if (total > 0L) (done * 100L / total).toInt().coerceIn(0, 100) else 0
        val text = if (batchActive) batchText else "$pct% · ${done / MB} из ${total / MB} МБ"
        val ttl = if (cancelling) "Отмена загрузки…" else if (batchActive) batchTitle else "Видео загружается"
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(ttl)
            .setContentText(text)
            .setProgress(100, pct, !batchActive && total <= 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent(this))
        if (!cancelling) {
            b.addAction(0, "Подробнее", openIntent(this))
            val cancelPi = PendingIntent.getService(
                this, 2,
                Intent(this, UploadService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(0, "Отмена", cancelPi)
        }
        return b.build()
    }
}
