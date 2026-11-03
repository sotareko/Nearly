package com.melnikgames.rave
import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi
import androidx.media3.common.Player
object PipHelper {
    private const val ACTION_PLAY_PAUSE = "com.melnikgames.rave.pip.PLAY_PAUSE"
    private const val ACTION_REWIND = "com.melnikgames.rave.pip.REWIND"
    private const val ACTION_FORWARD = "com.melnikgames.rave.pip.FORWARD"
    private const val RC_PLAY_PAUSE = 100
    private const val RC_REWIND = 101
    private const val RC_FORWARD = 102
    private const val SEEK_STEP_MS = 10000L
    private var receiver: BroadcastReceiver? = null
    private var receiverOwner: Activity? = null
    fun isSupported(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    fun isPlaying(player: Player?): Boolean {
        if (player == null) return false
        return player.playWhenReady &&
            player.playbackState != Player.STATE_ENDED &&
            player.playbackState != Player.STATE_IDLE
    }
    @RequiresApi(Build.VERSION_CODES.O)
    fun enter(activity: Activity, player: Player?, hint: android.graphics.Rect? = null): Boolean {
        if (!isSupported(activity)) return false
        if (activity.isInPictureInPictureMode) return false
        return try {
            activity.enterPictureInPictureMode(buildParams(activity, player, hint))
        } catch (e: Exception) {
            false
        }
    }
    @RequiresApi(Build.VERSION_CODES.O)
    fun buildParams(ctx: Context, player: Player?, hint: android.graphics.Rect? = null): PictureInPictureParams {
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (hint != null) {
            try {
                b.setSourceRectHint(hint)
            } catch (e: Exception) {
            }
        }
        try {
            b.setActions(buildActions(ctx, player))
        } catch (e: Exception) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                b.setAutoEnterEnabled(isPlaying(player))
                b.setSeamlessResizeEnabled(true)
            } catch (e: Exception) {
            }
        }
        return b.build()
    }
    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildActions(ctx: Context, player: Player?): List<RemoteAction> {
        val playing = isPlaying(player)
        val ppIcon = if (playing) R.drawable.ic_pip_pause else R.drawable.ic_pip_play
        val ppLabel = ctx.getString(if (playing) R.string.pip_pause else R.string.pip_play)
        val rewLabel = ctx.getString(R.string.pip_rewind)
        val fwdLabel = ctx.getString(R.string.pip_forward)
        val list = ArrayList<RemoteAction>(3)
        list.add(
            RemoteAction(
                Icon.createWithResource(ctx, R.drawable.ic_pip_replay10),
                rewLabel, rewLabel, pending(ctx, ACTION_REWIND, RC_REWIND)
            )
        )
        list.add(
            RemoteAction(
                Icon.createWithResource(ctx, ppIcon),
                ppLabel, ppLabel, pending(ctx, ACTION_PLAY_PAUSE, RC_PLAY_PAUSE)
            )
        )
        list.add(
            RemoteAction(
                Icon.createWithResource(ctx, R.drawable.ic_pip_forward10),
                fwdLabel, fwdLabel, pending(ctx, ACTION_FORWARD, RC_FORWARD)
            )
        )
        return list
    }
    private fun pending(ctx: Context, action: String, code: Int): PendingIntent {
        val i = Intent(action).setPackage(ctx.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        else
            PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getBroadcast(ctx, code, i, flags)
    }
    @RequiresApi(Build.VERSION_CODES.O)
    fun registerActionsReceiver(activity: Activity, onCommand: (String) -> Unit) {
        unregisterActionsReceiver(null)
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val a = intent?.action ?: return
                if (a == ACTION_PLAY_PAUSE || a == ACTION_REWIND || a == ACTION_FORWARD) {
                    onCommand(a)
                }
            }
        }
        val filter = IntentFilter()
        filter.addAction(ACTION_PLAY_PAUSE)
        filter.addAction(ACTION_REWIND)
        filter.addAction(ACTION_FORWARD)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                activity.registerReceiver(r, filter)
            }
            receiver = r
            receiverOwner = activity
        } catch (e: Exception) {
        }
    }
    fun unregisterActionsReceiver(owner: Activity?) {
        val r = receiver ?: return
        val o = receiverOwner ?: return
        if (owner != null && owner !== o) return
        receiver = null
        receiverOwner = null
        try {
            o.unregisterReceiver(r)
        } catch (e: Exception) {
        }
    }
    fun applyCommand(player: Player?, command: String) {
        val p = player ?: return
        when (command) {
            ACTION_PLAY_PAUSE -> {
                if (p.playbackState == Player.STATE_ENDED) {
                    p.seekTo(0L)
                    p.playWhenReady = true
                } else {
                    p.playWhenReady = !p.playWhenReady
                }
            }
            ACTION_REWIND -> {
                p.seekTo((p.currentPosition - SEEK_STEP_MS).coerceAtLeast(0L))
            }
            ACTION_FORWARD -> {
                val dur = p.duration
                val target = p.currentPosition + SEEK_STEP_MS
                p.seekTo(if (dur > 0L) target.coerceAtMost(dur) else target)
            }
            else -> {
            }
        }
    }
}
