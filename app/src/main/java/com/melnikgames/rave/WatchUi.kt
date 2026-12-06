package com.melnikgames.rave
import android.graphics.Color
import android.view.View
import androidx.media3.common.Player
internal class WatchUi(private val a: WatchActivity) {
    private val b get() = a.b
    val ppDrawable = PlayPauseDrawable(0xFF08201A.toInt())
    private var ppShown: Boolean? = null
    fun bounceView(v: View) {
        v.animate().cancel()
        v.scaleX = 0.8f
        v.scaleY = 0.8f
        v.animate().scaleX(1f).scaleY(1f).setDuration(340L)
            .setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
    }
    fun updateUi() {
        val p = a.player ?: return
        val dur = p.duration
        if (dur > 0) {
            b.seekBar.max = dur.toInt()
            b.txtTotal.text = Util.formatTime(dur)
        }
        if (!a.wPlayer.userSeeking) {
            b.seekBar.progress = p.currentPosition.toInt()
            b.txtCurrent.text = Util.formatTime(p.currentPosition)
        }
        val showPause = p.playWhenReady && p.playbackState != Player.STATE_ENDED
        if (ppShown != showPause) {
            val first = ppShown == null
            ppShown = showPause
            ppDrawable.setPlaying(showPause, !first)
        }
    }
}
