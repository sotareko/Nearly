package com.melnikgames.rave
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
import com.melnikgames.rave.WatchActivity.Companion.DRIFT_HARD_MS
import com.melnikgames.rave.WatchActivity.Companion.DRIFT_INTERVAL_MS
import com.melnikgames.rave.WatchActivity.Companion.DRIFT_SOFT_MS
import com.melnikgames.rave.WatchActivity.Companion.SEEK_LIMIT_COUNT
import com.melnikgames.rave.WatchActivity.Companion.SEEK_LIMIT_WINDOW_MS
import com.melnikgames.rave.WatchActivity.Companion.SPEED_CATCH_UP
import com.melnikgames.rave.WatchActivity.Companion.SPEED_SLOW_DOWN
import com.melnikgames.rave.WatchActivity.Companion.SYNC_STATUS_MS
internal class WatchSync(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    private var serverOffset = 0L
    private var lastAppliedAt = 0L
    var needInitialSync = true
    private var syncState: RoomState? = null     // эталон (последнее известное состояние комнаты)
    private var corrSpeed = 1.0f                 // текущая скорость, выставленная коррекцией
    var wasBuffering = false                     // были в буферизации
    private val seekTimes = java.util.ArrayDeque<Long>()  // времена жёстких seekTo
    private val driftRunnable = object : Runnable {
        override fun run() {
            checkDrift()
            handler.postDelayed(this, DRIFT_INTERVAL_MS)
        }
    }
    private val hideSyncStatusRunnable = Runnable {
        b.txtSyncStatus?.visibility = View.GONE
    }
    fun resetForAttach() {
        needInitialSync = true
        lastAppliedAt = 0L
        syncState = null
    }
    fun onPlayerCreated() {
        corrSpeed = 1.0f
        wasBuffering = false
    }
    fun listenServerOffset() {
        a.listen(Fb.db.getReference(".info/serverTimeOffset"), a.wValueListener { s ->
            serverOffset = (s.value as? Number)?.toLong() ?: 0L
        })
    }
    fun listenState(room: DatabaseReference) {
        a.listen(room.child("state"), a.wValueListener { s ->
            if (s.exists()) {
                val st = RoomState(
                    a.wLng(s, "positionMs"),
                    (s.child("isPlaying").value as? Boolean) ?: false,
                    a.wLng(s, "updatedAt"),
                    a.wStr(s, "updatedBy")
                )
                if (st.updatedAt < lastAppliedAt) return@wValueListener
                if (st.updatedBy == a.uid && !needInitialSync) {
                    syncState = st
                    return@wValueListener
                }
                needInitialSync = false
                applyRemote(st)
            }
        })
    }
    fun startDriftLoop() {
        handler.removeCallbacks(driftRunnable)
        handler.postDelayed(driftRunnable, DRIFT_INTERVAL_MS)
    }
    fun stopDriftLoop() {
        handler.removeCallbacks(driftRunnable)
    }
    private fun expectedPosition(s: RoomState, p: ExoPlayer): Long {
        var target = s.positionMs
        if (s.isPlaying) {
            val now = System.currentTimeMillis() + serverOffset
            target += maxOf(0L, now - s.updatedAt)
        }
        val dur = p.duration
        if (dur > 0 && target > dur) target = dur
        if (target < 0) target = 0
        return target
    }
    private fun applyRemote(s: RoomState) {
        val p = a.player ?: return
        lastAppliedAt = maxOf(lastAppliedAt, s.updatedAt)
        syncState = s
        val target = expectedPosition(s, p)
        val wasPlaying = p.playWhenReady
        if (Math.abs(p.currentPosition - target) > 1000L) {
            resetSpeed()
            p.seekTo(target)
        }
        p.playWhenReady = s.isPlaying
        if (!s.isPlaying) {
            resetSpeed()
        } else if (!wasPlaying) {
            requestForcedCorrection()
        }
        a.wUi.updateUi()
    }
    fun publishState() {
        val p = a.player ?: return
        if (a.uid.isEmpty()) return
        syncState = RoomState(
            p.currentPosition,
            p.playWhenReady,
            System.currentTimeMillis() + serverOffset,
            a.uid
        )
        if (!p.playWhenReady) resetSpeed()
        val state = hashMapOf<String, Any>(
            "positionMs" to p.currentPosition,
            "isPlaying" to p.playWhenReady,
            "updatedAt" to ServerValue.TIMESTAMP,
            "updatedBy" to a.uid
        )
        Fb.room(a.roomId).child("state").setValue(state)
    }
    fun requestForcedCorrection() {
        if (!a.attached) return
        handler.removeCallbacks(driftRunnable)
        handler.post(driftRunnable)
    }
    private var driftView: TextView? = null
    private fun ensureDriftView() {
        if (driftView != null) return
        val d = a.resources.displayMetrics.density
        val tv = TextView(a)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        tv.typeface = android.graphics.Typeface.MONOSPACE
        tv.gravity = Gravity.CENTER
        tv.maxLines = 1
        tv.setPadding((8 * d).toInt(), (3 * d).toInt(), (8 * d).toInt(), (3 * d).toInt())
        tv.setBackgroundColor(0x99000000.toInt())
        tv.setTextColor(0xFF4CC2A1.toInt())
        tv.visibility = View.GONE
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        )
        val m = (8 * d).toInt()
        lp.setMargins(m, m, m, m)
        b.playerContainer.addView(tv, lp)
        driftView = tv
        tv.post(object : Runnable {
            override fun run() {
                updateDriftView()
                if (tv.isAttachedToWindow) tv.postDelayed(this, 250)
            }
        })
    }
    private fun updateDriftView() {
        val tv = driftView ?: return
        val p = a.player
        val s = syncState
        if (p == null || s == null) {
            tv.visibility = View.GONE
            return
        }
        tv.visibility = View.VISIBLE
        val text: String
        val color: Int
        if (a.wPresence.onlineOthers.isEmpty()) {
            text = "\u2014 \u043e\u0434\u0438\u043d \u0432 \u043a\u043e\u043c\u043d\u0430\u0442\u0435"
            color = 0xFF959AA1.toInt()
        } else if (p.playbackState == Player.STATE_BUFFERING) {
            text = "\u23F3 \u0431\u0443\u0444\u0435\u0440\u0438\u0437\u0430\u0446\u0438\u044f"
            color = 0xFFF59E0B.toInt()
        } else {
            val diff = expectedPosition(s, p) - p.currentPosition
            val ab = Math.abs(diff)
            val pause = if (s.isPlaying) "" else "\u23F8 "
            val ms = " \u043c\u0441"
            text = if (ab < 500L) pause + "\u2713 " + diff + ms
            else if (diff > 0) pause + "\u043e\u0442\u0441\u0442\u0430\u044e " + ab + ms
            else pause + "\u0432\u043f\u0435\u0440\u0435\u0434\u0438 " + ab + ms
            color = if (ab < 500L) 0xFF4CC2A1.toInt()
            else if (ab <= 3000L) 0xFFF59E0B.toInt()
            else 0xFFEF4444.toInt()
        }
        if (tv.text.toString() != text) tv.text = text
        if (tv.currentTextColor != color) tv.setTextColor(color)
    }
    private fun checkDrift() {
        val p = a.player ?: return
        val s = syncState ?: return
        if (!s.isPlaying) {
            resetSpeed()
            return
        }
        if (a.wPlayer.userSeeking) return
        val st = p.playbackState
        if (st == Player.STATE_BUFFERING) {
            wasBuffering = true
            return
        }
        if (st != Player.STATE_READY || !p.playWhenReady) return
        val expected = expectedPosition(s, p)
        val diff = expected - p.currentPosition   // > 0: отстаю, < 0: убежал
        val absDiff = Math.abs(diff)
        if (a.video.uri.startsWith("yt:") && absDiff >= 1200L && absDiff <= DRIFT_HARD_MS) {
            hardSync(p, expected)
            return
        }
        when {
            absDiff < DRIFT_SOFT_MS -> resetSpeed()
            absDiff <= DRIFT_HARD_MS -> {
                val desired = if (diff > 0) SPEED_CATCH_UP else SPEED_SLOW_DOWN
                if (corrSpeed != desired) setSpeed(desired)
            }
            else -> hardSync(p, expected)
        }
    }
    private fun hardSync(p: ExoPlayer, expected: Long) {
        val now = SystemClock.elapsedRealtime()
        while (true) {
            val first = seekTimes.peekFirst() ?: break
            if (now - first > SEEK_LIMIT_WINDOW_MS) seekTimes.pollFirst() else break
        }
        if (seekTimes.size >= SEEK_LIMIT_COUNT) return
        seekTimes.addLast(now)
        resetSpeed()
        p.seekTo(expected)
        showSyncStatus()
    }
    private fun setSpeed(speed: Float) {
        val p = a.player ?: return
        corrSpeed = speed
        p.setPlaybackParameters(PlaybackParameters(speed, 1.0f))
    }
    private fun resetSpeed() {
        if (corrSpeed != 1.0f) setSpeed(1.0f)
    }
    fun resetCorrection() {
        a.player?.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
        corrSpeed = 1.0f
        wasBuffering = false
        syncState = null
        seekTimes.clear()
        handler.removeCallbacks(hideSyncStatusRunnable)
        b.txtSyncStatus?.visibility = View.GONE
    }
    private fun showSyncStatus() {
        b.txtSyncStatus?.text = "Синхронизация…"
        b.txtSyncStatus?.visibility = View.VISIBLE
        handler.removeCallbacks(hideSyncStatusRunnable)
        handler.postDelayed(hideSyncStatusRunnable, SYNC_STATUS_MS)
    }
}
