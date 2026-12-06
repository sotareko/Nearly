package com.melnikgames.rave

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.Player

internal class WatchRestore(private val a: WatchActivity) {
    private val handler get() = a.handler
    private var restoreOverlay: RestoreOverlay? = null
    private var restoreStartedAt = 0L
    private var restoreSawVideo = false
    private val restoreMinMs = 1800L
    private val restoreMaxMs = 9000L
    var wasStopped = false
    private val restorePoll = object : Runnable {
        override fun run() {
            val ov = restoreOverlay ?: return
            if (a.isFinishing || a.isDestroyed) {
                restoreOverlay = null
                return
            }
            closeKeyboard()
            val elapsed = SystemClock.uptimeMillis() - restoreStartedAt
            val p = a.player
            if (p != null) {
                val st = p.playbackState
                if (st == Player.STATE_READY || st == Player.STATE_ENDED || p.playerError != null) {
                    restoreSawVideo = true
                }
            }
            val vOk = restoreSawVideo
            val pOk = !a.wSync.needInitialSync || (a.attached && elapsed > 3500L)
            val cOk = a.wChat.initialChatLoaded
            ov.setStep(0, vOk)
            ov.setStep(1, pOk)
            ov.setStep(2, cOk)
            if ((vOk && pOk && cOk && elapsed >= restoreMinMs) || elapsed >= restoreMaxMs) {
                finishRestore()
            } else {
                handler.postDelayed(this, 120L)
            }
        }
    }
    fun closeKeyboard() {
        try {
            val edit = a.b.editMessage
            val root = a.window.decorView
            val imeShown = ViewCompat.getRootWindowInsets(root)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (!imeShown && !edit.hasFocus()) return
            edit.clearFocus()
            a.b.chatArea.isFocusableInTouchMode = true
            a.b.chatArea.requestFocus()
            val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(root.windowToken, 0)
        } catch (e: Exception) {
        }
    }
    fun setupRestoreOverlay(saved: Bundle?) {
        val coldRecreate = saved != null && !WatchActivity.processHadRoom
        WatchActivity.processHadRoom = true
        if (saved != null && !coldRecreate) return
        if (!coldRecreate && !a.intent.getBooleanExtra(RoomRestore.EXTRA_RESTORE, false)) return
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        val ov = RestoreOverlay(a)
        content.addView(
            ov,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        restoreOverlay = ov
        restoreStartedAt = SystemClock.uptimeMillis()
        closeKeyboard()
        handler.postDelayed(restorePoll, 150L)
    }
    fun showBackgroundRestore() {
        wasStopped = false
        restoreSawVideo = false
        restoreStartedAt = SystemClock.uptimeMillis()
        if (restoreOverlay == null) {
            val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
            val ov = RestoreOverlay(a)
            content.addView(
                ov,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            restoreOverlay = ov
        }
        closeKeyboard()
        handler.removeCallbacks(restorePoll)
        handler.postDelayed(restorePoll, 150L)
    }
    private fun finishRestore() {
        val ov = restoreOverlay ?: return
        restoreOverlay = null
        handler.removeCallbacks(restorePoll)
        a.intent.removeExtra(RoomRestore.EXTRA_RESTORE)
        ov.dismiss { (ov.parent as? ViewGroup)?.removeView(ov) }
    }
}
