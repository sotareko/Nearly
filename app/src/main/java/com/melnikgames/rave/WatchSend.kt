package com.melnikgames.rave
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
internal class WatchSend(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    private var sendDrawable: SendButtonDrawable? = null
    private var sendShown = false
    private var sendFlying = false
    private var sendPadEnd = 0
    private var sendPadEndShown = 0
    private val sendFlyEndRunnable = Runnable { sendFlying = false }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    fun setupTelegramSend() {
        val d = a.resources.displayMetrics.density
        val edit = b.editMessage
        val btn = b.btnSend
        val row = edit.parent as? ViewGroup ?: return
        if (btn.parent !== row) return
        val idx = row.indexOfChild(edit)
        val editLp = edit.layoutParams
        row.removeView(btn)
        row.removeView(edit)
        val wrap = FrameLayout(a)
        wrap.clipChildren = false
        wrap.clipToPadding = false
        row.addView(wrap, idx, editLp)
        wrap.addView(
            edit,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val size = (44 * d).toInt()
        val lp = FrameLayout.LayoutParams(size, size, Gravity.END or Gravity.CENTER_VERTICAL)
        lp.marginEnd = (2 * d).toInt()
        wrap.addView(btn, lp)
        val pb = a.wMedia.photoBtn
        if (pb != null) {
            val ps = (44 * d).toInt()
            val plp = FrameLayout.LayoutParams(ps, ps, Gravity.START or Gravity.CENTER_VERTICAL)
            plp.marginStart = (4 * d).toInt()
            (pb.parent as? ViewGroup)?.removeView(pb)
            wrap.addView(pb, plp)
            edit.setPaddingRelative((52 * d).toInt(), edit.paddingTop, edit.paddingEnd, edit.paddingBottom)
        }
        val drawable = SendButtonDrawable()
        sendDrawable = drawable
        btn.background = null
        btn.setPadding(0, 0, 0, 0)
        btn.scaleType = ImageView.ScaleType.FIT_XY
        btn.setImageDrawable(drawable)
        btn.visibility = View.INVISIBLE
        btn.alpha = 1f
        btn.scaleX = 0f
        btn.scaleY = 0f
        sendPadEnd = edit.paddingEnd
        sendPadEndShown = (52 * d).toInt()
        btn.setOnClickListener { a.wChat.sendMessage() }
        btn.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate().setStartDelay(0L).scaleX(0.86f).scaleY(0.86f).setDuration(90L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    if (sendShown) {
                        v.animate().cancel()
                        v.animate().setStartDelay(0L).scaleX(1f).scaleY(1f).setDuration(300L)
                            .setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
                    }
                }
            }
            false
        }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateSendButton(true)
            }
        })
        updateSendButton(false)
    }
    private fun updateSendButton(animate: Boolean) {
        val btn = b.btnSend
        val edit = b.editMessage
        val want = !edit.text.isNullOrBlank()
        if (want == sendShown) return
        sendShown = want
        edit.setPaddingRelative(
            edit.paddingStart, edit.paddingTop,
            if (want) sendPadEndShown else sendPadEnd, edit.paddingBottom
        )
        btn.animate().cancel()
        if (want) {
            sendDrawable?.reset()
            btn.visibility = View.VISIBLE
            btn.alpha = 1f
            if (animate) {
                btn.scaleX = 0.2f
                btn.scaleY = 0.2f
                btn.rotation = -35f
                btn.animate().setStartDelay(0L).scaleX(1f).scaleY(1f).rotation(0f)
                    .setDuration(340L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(2.4f))
                    .start()
            } else {
                btn.scaleX = 1f
                btn.scaleY = 1f
                btn.rotation = 0f
            }
        } else {
            btn.animate().setStartDelay(if (sendFlying) 200L else 0L)
                .scaleX(0f).scaleY(0f).alpha(0f)
                .setDuration(190L)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction { if (!sendShown) btn.visibility = View.INVISIBLE }
                .start()
        }
    }
    fun playSendFly() {
        sendFlying = true
        sendDrawable?.fly()
        b.btnSend.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        handler.removeCallbacks(sendFlyEndRunnable)
        handler.postDelayed(sendFlyEndRunnable, 600L)
    }
}
