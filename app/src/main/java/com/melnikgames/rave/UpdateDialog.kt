package com.melnikgames.rave
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
object UpdateDialog {
    private const val PREFS = "rave_update"
    private const val KEY = "last_update_time"
    @Suppress("DEPRECATION")
    private fun currentStamp(ctx: Context): Long = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime
    } catch (e: Exception) {
        0L
    }
    fun showIfNeeded(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val stamp = currentStamp(activity)
        if (stamp == 0L) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY, -1L) == stamp) return
        prefs.edit().putLong(KEY, stamp).apply()
        show(activity)
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun show(activity: Activity) {
        val dialog = Dialog(activity, R.style.NearlyUpdateDialog)
        dialog.setContentView(R.layout.dialog_update)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        val d = activity.resources.displayMetrics.density
        val screenW = activity.resources.displayMetrics.widthPixels
        val w = minOf((screenW * 0.78f).toInt(), (300 * d).toInt())
        dialog.window?.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setDimAmount(0.55f)
        val card = dialog.findViewById<View>(R.id.updateCard)
        val title = dialog.findViewById<View>(R.id.txtUpdateTitle)
        val btn = dialog.findViewById<View>(R.id.btnUpdateOk)
        val confetti = dialog.findViewById<ConfettiView>(R.id.confetti)
        val clap = dialog.findViewById<Emoji3DView>(R.id.emojiClap)
        val corn = dialog.findViewById<Emoji3DView>(R.id.emojiCorn)
        clap.setup("🎬", spinY = 110f, spinX = 0f, tiltX = 16f, wobbleZ = 6f, phase = 0f)
        corn.setup("🍿", spinY = -80f, spinX = 55f, tiltX = 0f, wobbleZ = 10f, phase = 1.7f)
        card.alpha = 0f
        card.scaleX = 0.7f
        card.scaleY = 0.7f
        for (v in listOf(title, btn)) {
            v.alpha = 0f
            v.translationY = 16f * d
        }
        for (v in listOf(clap, corn)) {
            v.scaleX = 0f
            v.scaleY = 0f
        }
        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.scaleX = 0.95f
                    v.scaleY = 0.95f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(300)
                        .setInterpolator(OvershootInterpolator(3f)).start()
            }
            false
        }
        btn.setOnClickListener {
            btn.isEnabled = false
            card.animate()
                .alpha(0f)
                .scaleX(0.9f)
                .scaleY(0.9f)
                .setDuration(180)
                .withEndAction { if (dialog.isShowing) dialog.dismiss() }
                .start()
        }
        dialog.show()
        dialog.window?.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        card.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(480)
            .setInterpolator(OvershootInterpolator(1.8f))
            .start()
        clap.animate().scaleX(1f).scaleY(1f)
            .setStartDelay(160).setDuration(520)
            .setInterpolator(OvershootInterpolator(2.2f)).start()
        corn.animate().scaleX(1f).scaleY(1f)
            .setStartDelay(260).setDuration(520)
            .setInterpolator(OvershootInterpolator(2.2f)).start()
        title.animate().alpha(1f).translationY(0f)
            .setStartDelay(300).setDuration(400)
            .setInterpolator(DecelerateInterpolator()).start()
        btn.animate().alpha(1f).translationY(0f)
            .setStartDelay(420).setDuration(400)
            .setInterpolator(DecelerateInterpolator()).start()
        confetti.start()
    }
}
