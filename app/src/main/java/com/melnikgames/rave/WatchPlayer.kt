package com.melnikgames.rave
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
internal class WatchPlayer(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    var player: ExoPlayer? = null
    var userSeeking = false
    var isFullscreen = false
    var panelShown = false
    private var panelParent: ViewGroup? = null
    private var panelIndex = 0
    private var panelLp: ViewGroup.LayoutParams? = null
    private var normalHeight = 0
    private var normalWeight = 0f
    val hideControlsRunnable = object : Runnable {
        override fun run() {
            if (userSeeking) {
                handler.postDelayed(this, 1500)
            } else {
                hideControlsInFullscreen()
            }
        }
    }
    fun bindControls() {
        b.btnPlayPause.setImageDrawable(a.wUi.ppDrawable)
        frameVideo(true)
        b.playerView.setBackgroundColor(Color.BLACK)
        b.btnPlayPause.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80L).start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate().scaleX(1f).scaleY(1f).setDuration(160L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }
            false
        }
        b.btnPlayPause.setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (p.playbackState == Player.STATE_ENDED) {
                p.seekTo(0L)
                p.playWhenReady = true
            } else {
                p.playWhenReady = !p.playWhenReady
            }
            a.wSync.publishState()
            a.wUi.updateUi()
            bumpControls()
        }
        b.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) b.txtCurrent.text = Util.formatTime(progress.toLong())
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) { userSeeking = true }
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                userSeeking = false
                player?.seekTo(seekBar.progress.toLong())
                a.wSync.publishState()
                bumpControls()
            }
        })
    }
    fun createPlayer() {
        if (a.video.uri.startsWith("yt:")) {
            createYtPlayer()
            return
        }
        val p = ExoPlayer.Builder(a).build()
        a.wSync.onPlayerCreated()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                a.wToast("Не удалось воспроизвести видео (" + error.errorCodeName + ")")
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                val sy = a.wSync
                if (playbackState == Player.STATE_BUFFERING) {
                    sy.wasBuffering = true
                } else if (playbackState == Player.STATE_ENDED) {
                    a.wUi.updateUi()
                    bumpControls()
                } else if (playbackState == Player.STATE_READY && sy.wasBuffering) {
                    sy.wasBuffering = false
                    sy.requestForcedCorrection()
                }
            }
        })
        b.playerView.player = p
        p.setMediaItem(MediaItem.fromUri(Uri.parse(a.video.uri)))
        p.playWhenReady = false
        p.prepare()
        player = p
    }
    private fun createYtPlayer() {
        val p = YtExoPlayer(a, ExoPlayer.Builder(a).build(), a.video.uri.removePrefix("yt:"))
        a.wSync.onPlayerCreated()
        b.playerView.alpha = 0f
        p.attachTo(b.playerContainer)
        player = p
    }
    fun destroyPlayer() {
        b.playerView.player = null
        player?.release()
        player = null
    }
    fun changeFullscreen(on: Boolean) {
        if (on == isFullscreen) return
        isFullscreen = on
        val controller = WindowInsetsControllerCompat(a.window, a.window.decorView)
        if (on) {
            a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            b.topBar.visibility = View.GONE
            b.chatHost?.visibility = View.GONE; b.chatArea.visibility = View.GONE
            val lp = b.playerContainer.layoutParams as LinearLayout.LayoutParams
            normalHeight = lp.height
            normalWeight = lp.weight
            lp.height = 0
            lp.weight = 1f
            frameVideo(false)
            b.playerContainer.layoutParams = lp
            val panel = b.panelControls
            val parent = panel.parent as ViewGroup
            panelParent = parent
            panelIndex = parent.indexOfChild(panel)
            panelLp = panel.layoutParams
            parent.removeView(panel)
            b.playerContainer.addView(
                panel,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            )
            panel.setBackgroundColor(0xCC0F1113.toInt())
            b.btnFullscreen.setImageResource(R.drawable.ic_fullscreen_exit)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            showControlsInFullscreen()
        } else {
            a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            handler.removeCallbacks(hideControlsRunnable)
            val panel = b.panelControls
            (panel.parent as? ViewGroup)?.removeView(panel)
            val parent = panelParent
            if (parent != null) parent.addView(panel, panelIndex, panelLp)
            panelParent = null
            panelShown = false
            panel.animate().cancel()
            panel.alpha = 1f
            panel.translationY = 0f
            panel.visibility = View.GONE
            panel.setBackgroundResource(R.drawable.bg_player_panel)
            val lp = b.playerContainer.layoutParams as LinearLayout.LayoutParams
            lp.height = normalHeight
            lp.weight = normalWeight
            frameVideo(true)
            b.playerContainer.layoutParams = lp
            b.topBar.visibility = View.VISIBLE
            b.chatHost?.visibility = View.VISIBLE; b.chatArea.visibility = View.VISIBLE
            b.recyclerChat.post { a.wTyping.markReadIfVisible() }
            b.btnFullscreen.visibility = View.VISIBLE
            b.btnFullscreen.setImageResource(R.drawable.ic_fullscreen)
            b.tickerLayer.translationY = 0f
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    fun frameVideo(on: Boolean) {
        val pc = b.playerContainer
        val m = if (on) (12 * a.resources.displayMetrics.density).toInt() else 0
        val lp = pc.layoutParams as? ViewGroup.MarginLayoutParams
        if (lp != null) {
            lp.setMargins(m, lp.topMargin, m, lp.bottomMargin)
            pc.layoutParams = lp
        }
        pc.clipToOutline = false
        b.videoCorners?.visibility = if (on) View.VISIBLE else View.GONE
        b.playerView.resizeMode = if (on) androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM else androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        if (on) pc.setBackgroundColor(Color.TRANSPARENT)
        else pc.setBackgroundColor(Color.BLACK)
    }
    fun showControlsInFullscreen() {
        val panel = b.panelControls
        handler.removeCallbacks(hideControlsRunnable)
        handler.postDelayed(hideControlsRunnable, 3500)
        if (isFullscreen) {
            b.btnFullscreen.visibility = View.VISIBLE
            panel.post {
                if (isFullscreen && panelShown) b.tickerLayer.translationY = -panel.height.toFloat()
            }
        }
        if (panelShown) return
        panelShown = true
        val shift = 24 * a.resources.displayMetrics.density * (if (isFullscreen) 1f else -1f)
        panel.animate().cancel()
        panel.visibility = View.VISIBLE
        panel.alpha = 0f
        panel.translationY = shift
        panel.animate().alpha(1f).translationY(0f).setDuration(280L)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
            .start()
    }
    fun hideControlsInFullscreen() {
        handler.removeCallbacks(hideControlsRunnable)
        if (isFullscreen) b.btnFullscreen.visibility = View.GONE
        b.tickerLayer.translationY = 0f
        if (!panelShown) return
        panelShown = false
        val panel = b.panelControls
        val shift = 24 * a.resources.displayMetrics.density * (if (isFullscreen) 1f else -1f)
        panel.animate().cancel()
        panel.animate().alpha(0f).translationY(shift).setDuration(200L)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { if (!panelShown) panel.visibility = View.GONE }
            .start()
    }
    fun bumpControls() {
        showControlsInFullscreen()
    }
}
