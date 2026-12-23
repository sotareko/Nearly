package com.melnikgames.rave

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.ConsoleMessage
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** Пальцы проходят сквозь WebView: тапы и двойные тапы ловит сама комната, как с обычным видео. */
internal class YtWebView(a: WatchActivity) : WebView(a) {
    override fun onTouchEvent(event: MotionEvent): Boolean = false
}

internal class YtBridge(private val p: YtExoPlayer) {
    @JavascriptInterface
    fun ready() = p.jsReady()

    @JavascriptInterface
    fun fail(c: Int) = p.jsFail(c)

    @JavascriptInterface
    fun tick(pos: Double, dur: Double, st: Int) = p.jsTick(pos.toLong(), dur.toLong(), st)
}

/**
 * Для остального кода комнаты это обычный ExoPlayer (позиция, пауза, перемотка, длительность),
 * но картинку и звук даёт встроенный плеер YouTube. Синхронизация, чат, PiP, перемотка,
 * восстановление комнаты работают без изменений.
 */
internal class YtExoPlayer(
    private val a: WatchActivity,
    private val base: ExoPlayer,
    id: String
) : ExoPlayer by base {
    private val videoId = if (YouTube.validId(id)) id else ""
    private val tw = Twitch.isId(videoId)
    private val live = Twitch.isLive(videoId)
    private var web: YtWebView? = null
    private var ready = false
    private var released = false
    private var want = false
    private var pos = 0L
    private var posAt = SystemClock.elapsedRealtime()
    private var dur = C.TIME_UNSET
    private var yt = -1
    private var guardUntil = 0L
    private var cmdAt = 0L
    private var lastPb = Player.STATE_BUFFERING

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    fun attachTo(box: FrameLayout) {
        val w = YtWebView(a)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.mediaPlaybackRequiresUserGesture = false
        if (tw) {
            w.settings.useWideViewPort = true
            w.settings.loadWithOverviewMode = true
        }
        w.setBackgroundColor(Color.BLACK)
        w.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) lastErr = m.message().take(90)
                return true
            }
        }
        w.webViewClient = object : WebViewClient() {
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun onReceivedError(view: WebView, errorCode: Int, description: String, failingUrl: String) {
                lastErr = description + " (" + android.net.Uri.parse(failingUrl).host + ")"
            }
        }
        w.addJavascriptInterface(YtBridge(this), "App")
        box.addView(w, 0, FrameLayout.LayoutParams(-1, -1))
        web = w
        if (videoId.isEmpty()) {
            a.wToast("Некорректная ссылка на видео")
            return
        }
        val html = """<html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}</style></head>
<body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script><script>
var p=null;
function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$videoId',
playerVars:{controls:0,disablekb:1,fs:0,rel:0,playsinline:1,modestbranding:1,iv_load_policy:3},
events:{onReady:function(){App.ready();setInterval(tick,250);},onError:function(e){App.fail(e.data);}}});}
function tick(){var d=p.getDuration();App.tick(p.getCurrentTime()*1000,d>0?d*1000:0,p.getPlayerState());}
function play(){if(p)p.playVideo();}
function pause(){if(p)p.pauseVideo();}
function seek(ms){if(p)p.seekTo(ms/1000,true);}
</script></body></html>"""
        lastHtml = if (tw) Twitch.html(videoId) else html
        load()
    }

    private var lastHtml = ""
    private var lastErr = ""
    private var tries = 0

    private fun load() {
        val w = web ?: return
        tries++
        w.loadDataWithBaseURL("https://nearly-app.web.app", lastHtml, "text/html", "utf-8", null)
        w.postDelayed({
            if (released || ready) return@postDelayed
            if (tries < 3) load()
            else a.wToast("Плеер не отвечает: " + lastErr.ifEmpty { "нет ответа от сервера" })
        }, 9000L)
    }

    private fun js(s: String) {
        if (!released) web?.evaluateJavascript(s, null)
    }

    private fun curPos(): Long {
        var p = pos
        if (ready && yt == 1) p += SystemClock.elapsedRealtime() - posAt
        if (dur > 0 && p > dur) p = dur
        return if (p < 0L) 0L else p
    }

    private fun pbChanged() {
        val cur = getPlaybackState()
        if (cur == lastPb) return
        lastPb = cur
        val sy = a.wSync
        if (cur == Player.STATE_BUFFERING) {
            sy.wasBuffering = true
        } else if (cur == Player.STATE_ENDED) {
            a.wUi.updateUi()
            a.wPlayer.bumpControls()
        } else if (cur == Player.STATE_READY && sy.wasBuffering) {
            sy.wasBuffering = false
            sy.requestForcedCorrection()
        }
    }

    private fun setWant(v: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (v != want) {
            pos = curPos()
            posAt = now
        }
        want = v
        if (!ready || released) return
        cmdAt = now
        if (v) {
            if (yt != 0) js("play()")
        } else {
            yt = 2
            js("pause()")
        }
    }

    private fun seekInternal(ms: Long) {
        var t = if (ms < 0L) 0L else ms
        if (dur > 0 && t > dur) t = dur
        val now = SystemClock.elapsedRealtime()
        pos = t
        posAt = now
        guardUntil = now + 700L
        if (yt == 0) yt = 2
        if (ready) js("seek($t)")
        pbChanged()
    }

    // ---- вызовы из JS (уже в UI-потоке через post)
    internal fun jsReady() {
        web?.post {
            if (released) return@post
            ready = true
            val now = SystemClock.elapsedRealtime()
            cmdAt = now
            if (pos > 0L) {
                guardUntil = now + 800L
                js("seek($pos)")
            }
            js(if (want) "play()" else "pause()")
            pbChanged()
            a.wSync.requestForcedCorrection()
        }
    }

    internal fun jsFail(c: Int) {
        web?.post {
            if (released) return@post
            a.wToast(
                if (c == 1000) "Стример сейчас не в эфире"
                else if (c == 101 || c == 150 || c == 153) "Автор запретил показ этого видео вне YouTube"
                else "Видео не воспроизводится (ошибка $c)"
            )
        }
    }

    internal fun jsTick(p: Long, d: Long, s: Int) {
        web?.post {
            if (released) return@post
            val now = SystemClock.elapsedRealtime()
            if (!live && now >= guardUntil) {
                pos = p
                posAt = now
            }
            if (d > 0L) dur = d
            yt = s
            if (want && s != 1 && s != 3 && s != 0 && now - cmdAt > 2000L) {
                cmdAt = now
                js("play()")
            } else if (!want && s == 1 && now - cmdAt > 2000L) {
                cmdAt = now
                js("pause()")
            }
            pbChanged()
        }
    }

    // ---- то, что видит остальной код комнаты
    override fun getCurrentPosition(): Long = curPos()
    override fun getContentPosition(): Long = curPos()
    override fun getDuration(): Long = dur
    override fun getContentDuration(): Long = dur
    override fun getPlayWhenReady(): Boolean = want
    override fun setPlayWhenReady(playWhenReady: Boolean) = setWant(playWhenReady)
    override fun play() = setWant(true)
    override fun pause() = setWant(false)
    override fun stop() = setWant(false)
    override fun isPlaying(): Boolean = want && yt == 1
    override fun getPlaybackState(): Int = when {
        !ready -> Player.STATE_BUFFERING
        yt == 0 -> Player.STATE_ENDED
        yt == 3 -> Player.STATE_BUFFERING
        else -> Player.STATE_READY
    }

    override fun seekTo(positionMs: Long) = seekInternal(positionMs)
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) = seekInternal(positionMs)
    override fun seekForward() = seekInternal(curPos() + 10000L)
    override fun seekBack() = seekInternal(curPos() - 10000L)
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {}
    override fun setPlaybackSpeed(speed: Float) {}

    override fun release() {
        if (released) return
        released = true
        val w = web
        web = null
        if (w != null) {
            (w.parent as? ViewGroup)?.removeView(w)
            w.stopLoading()
            w.removeJavascriptInterface("App")
            w.destroy()
        }
        base.release()
    }
}
