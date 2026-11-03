package com.melnikgames.rave
import android.content.Context
import android.os.Handler
import android.os.Looper
internal class WatchPip(private val a: WatchActivity) {
    private var pipLastPlaying: Boolean? = null
    private var pipLastRect: android.graphics.Rect? = null
    private var pipOrigBg: android.graphics.drawable.Drawable? = null
    private var pipBgSet = false
    private val pipHandler = Handler(Looper.getMainLooper())
    private val pipSavedVis = HashMap<String, Int>()
    private var pipSavedH = Int.MIN_VALUE
    private var pipSavedW = 0f
    private val pipHideNames = arrayOf(
        "topBar", "panelControls", "chatHost", "chatArea", "btnFullscreen", "txtSyncStatus", "tickerLayer", "reactionFx"
    )
    private val pipTick = object : Runnable {
        override fun run() {
            pipTickRun()
            pipHandler.postDelayed(this, 1000L)
        }
    }
    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
        when (event) {
            androidx.lifecycle.Lifecycle.Event.ON_START -> {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                    PipHelper.isSupported(a)
                ) {
                    PipHelper.registerActionsReceiver(a) { cmd ->
                        PipHelper.applyCommand(pipPlayer(), cmd)
                        pipLastPlaying = null
                        pipUpdateParams()
                    }
                    pipHandler.removeCallbacks(pipTick)
                    pipHandler.post(pipTick)
                }
            }
            androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                if (PipHelper.isSupported(a)) pipBlackBg(true)
            }
            androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                pipBlackBg(false)
            }
            androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                pipHandler.removeCallbacks(pipTick)
            }
            androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> {
                pipHandler.removeCallbacks(pipTick)
                PipHelper.unregisterActionsReceiver(a)
            }
            else -> {
            }
        }
    }
    private fun pipBlackBg(on: Boolean) {
        try {
            if (on) {
                if (!pipBgSet) {
                    pipOrigBg = a.window.decorView.background
                    pipBgSet = true
                }
                a.window.setBackgroundDrawable(
                    android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK)
                )
            } else if (pipBgSet) {
                a.window.setBackgroundDrawable(pipOrigBg)
                pipBgSet = false
                pipOrigBg = null
            }
        } catch (e: Exception) {
        }
    }
    private fun pipPlayer(): androidx.media3.common.Player? = try {
        a.player
    } catch (e: Throwable) {
        null
    }
    private fun pipRect(): android.graphics.Rect? {
        return try {
            val v = pipView("playerView") ?: pipView("playerContainer") ?: return null
            val r = android.graphics.Rect()
            if (!v.getGlobalVisibleRect(r)) return null
            if (r.width() <= 0 || r.height() <= 0) return null
            var w = r.width()
            var h = w * 9 / 16
            if (h > r.height()) {
                h = r.height()
                w = h * 16 / 9
            }
            val cx = r.centerX()
            val cy = r.centerY()
            android.graphics.Rect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        } catch (e: Exception) {
            null
        }
    }
    private fun pipTickRun() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        val playing = PipHelper.isPlaying(pipPlayer())
        val rect = if (a.isInPictureInPictureMode) pipLastRect else pipRect()
        if (pipLastPlaying != playing || rect != pipLastRect) {
            pipLastPlaying = playing
            pipLastRect = rect
            pipUpdateParams()
        }
    }
    private fun pipUpdateParams() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        if (!PipHelper.isSupported(a)) return
        try {
            val rect = if (a.isInPictureInPictureMode) null else pipRect()
            a.setPictureInPictureParams(PipHelper.buildParams(a, pipPlayer(), rect))
        } catch (e: Exception) {
        }
    }
    fun pipEnter() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        if (!PipHelper.isSupported(a)) return
        if (a.isFinishing || a.isDestroyed) return
        if (a.isInPictureInPictureMode) return
        if (a.wMedia.pickingPhoto) return
        val p = pipPlayer() ?: return
        if (p.playbackState == androidx.media3.common.Player.STATE_IDLE) return
        val hint = pipRect()
        pipBlackBg(true)
        PipHelper.enter(a, p, hint)
    }
    private fun pipSnake(name: String): String {
        val sb = StringBuilder()
        for (c in name) {
            if (c.isUpperCase()) {
                sb.append('_')
                sb.append(Character.toLowerCase(c))
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }
    private fun pipView(name: String): android.view.View? {
        var id = a.resources.getIdentifier(name, "id", a.packageName)
        if (id == 0) id = a.resources.getIdentifier(pipSnake(name), "id", a.packageName)
        return if (id == 0) null else a.findViewById<android.view.View>(id)
    }
    fun onModeChanged(inPip: Boolean) {
        a.wPlayer.frameVideo(!inPip && !a.wPlayer.isFullscreen)
        if (inPip) {
            if (pipSavedVis.isEmpty()) {
                for (n in pipHideNames) {
                    val v = pipView(n) ?: continue
                    pipSavedVis[n] = v.visibility
                    v.visibility = android.view.View.GONE
                }
            }
            val pc = pipView("playerContainer")
            if (pc != null && pipSavedH == Int.MIN_VALUE) {
                val lp = pc.layoutParams
                if (lp != null) {
                    pipSavedH = lp.height
                    if (lp is android.widget.LinearLayout.LayoutParams) {
                        pipSavedW = lp.weight
                        lp.weight = 0f
                    }
                    lp.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    pc.layoutParams = lp
                }
            }
            try {
                val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                val f = a.currentFocus
                if (f != null) imm.hideSoftInputFromWindow(f.windowToken, 0)
            } catch (e: Exception) {
            }
        } else {
            for ((n, vis) in pipSavedVis) {
                pipView(n)?.visibility = vis
            }
            pipSavedVis.clear()
            val pc = pipView("playerContainer")
            if (pc != null && pipSavedH != Int.MIN_VALUE) {
                val lp = pc.layoutParams
                if (lp != null) {
                    lp.height = pipSavedH
                    if (lp is android.widget.LinearLayout.LayoutParams) lp.weight = pipSavedW
                    pc.layoutParams = lp
                }
            }
            pipSavedH = Int.MIN_VALUE
            pipSavedW = 0f
            pipLastPlaying = null
            pipLastRect = null
            pipBlackBg(false)
        }
    }
}
