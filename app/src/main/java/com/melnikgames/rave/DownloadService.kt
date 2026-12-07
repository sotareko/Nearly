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
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Скачивание видео из облака в фоне. Обмен с S3 делает VideoTransfer,
 * сервис держит процесс живым и показывает уведомление со шкалой (как у загрузки).
 * Всё состояние трогаем только из главного потока.
 */
class DownloadService : Service() {

    companion object {
        private const val CHANNEL = "video_download"
        private const val ID_PROGRESS = 4111
        private const val ID_RESULT = 4112
        private const val MB = 1024L * 1024L
        const val ACTION_CANCEL = "com.melnikgames.rave.action.DOWNLOAD_CANCEL"
        const val EXTRA_OPEN_DOWNLOAD = "open_download_dialog"

        var running = false
            private set
        private var handle: VideoTransfer.Handle? = null
        private var openClass: Class<*>? = null
        private var doneBytes = 0L
        private var totalBytes = 0L
        private var cancelling = false
        private var title = ""
        private var curDest = ""
        private var uiProgress: ((Long, Long) -> Unit)? = null
        private var uiDone: ((String?) -> Unit)? = null
        private var instance: DownloadService? = null

        /** Замена VideoTransfer.download: те же результаты, плюс уведомление. */
        fun download(
            ctx: Context,
            url: String,
            dest: File,
            expectedSize: Long,
            name: String,
            onProgress: (Long, Long) -> Unit,
            onDone: (String?) -> Unit
        ): VideoTransfer.Handle {
            val app = ctx.applicationContext
            if (running) {
                if (curDest == dest.path) {
                    // тот же файл: экран открылся заново, подключаем его к идущему скачиванию
                    uiProgress = onProgress
                    uiDone = onDone
                    onProgress(doneBytes, totalBytes)
                    return handle ?: VideoTransfer.Handle()
                }
                Handler(Looper.getMainLooper()).post { onDone("Уже идёт другое скачивание") }
                return VideoTransfer.Handle()
            }
            running = true
            cancelling = false
            doneBytes = 0L
            totalBytes = expectedSize
            title = name
            curDest = dest.path
            openClass = (ctx as? Activity)?.javaClass
            uiProgress = onProgress
            uiDone = onDone
            try {
                ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
            } catch (e: Exception) {
                // без уведомления скачивание всё равно пойдёт
            }
            val h = VideoTransfer.download(url, dest, expectedSize,
                { d, t ->
                    doneBytes = d
                    totalBytes = t
                    instance?.refresh(false)
                    uiProgress?.invoke(d, t)
                },
                { err -> finish(app, err) })
            handle = h
            return h
        }

        /** Вызывать в onDestroy экрана, чтобы не держать Activity в памяти. */
        fun detach() {
            uiProgress = null
            uiDone = null
        }

        fun cancel() {
            cancelling = true
            handle?.cancel()
            instance?.refresh(true)
        }

        private fun finish(app: Context, err: String?) {
            running = false
            handle = null
            curDest = ""
            val cb = uiDone
            uiProgress = null
            uiDone = null
            cb?.invoke(err)
            instance?.stopWork()
            if (err != "CANCELLED") showResult(app, err)
        }

        private fun ensureChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Скачивание видео", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }

        private fun openIntent(app: Context): PendingIntent {
            val cls = openClass
            val i = if (cls != null) Intent(app, cls)
            else app.packageManager.getLaunchIntentForPackage(app.packageName) ?: Intent()
            i.putExtra(EXTRA_OPEN_DOWNLOAD, true)
            i.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            return PendingIntent.getActivity(
                app, 3, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun showResult(app: Context, err: String?) {
            ensureChannel(app)
            val ok = err == null
            val n = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(if (ok) "Видео скачано" else "Не удалось скачать видео")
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
            if (running) cancel() else stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val n = build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID_PROGRESS, n)
        }
        if (!running) stopWork()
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
        val pct = if (total > 0L) (done * 100L / total).toInt().coerceIn(0, 100) else 0
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (cancelling) "Отмена скачивания…" else "Видео скачивается")
            .setContentText(
                if (total > 0L) "$pct% · ${done / MB} из ${total / MB} МБ"
                else (if (title.isNotEmpty()) title else "Подготовка…")
            )
            .setProgress(100, pct, total <= 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent(this))
        if (!cancelling) {
            b.addAction(0, "Подробнее", openIntent(this))
            val cancelPi = PendingIntent.getService(
                this, 4,
                Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(0, "Отмена", cancelPi)
        }
        return b.build()
    }
}
