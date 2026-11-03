package com.melnikgames.rave
import android.animation.ArgbEvaluator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import com.melnikgames.rave.databinding.ActivityProfileBinding
class ProfileFx(
    private val b: ActivityProfileBinding,
    private val isMine: Boolean
) {
    private val d = b.root.resources.displayMetrics.density
    private val animators = ArrayList<ValueAnimator>()
    private var built = false
    fun start() {
        if (!built) {
            built = true
            build()
        } else {
            for (a in animators) a.resume()
        }
    }
    fun stop() {
        for (a in animators) a.pause()
    }
    fun release() {
        for (a in animators) a.cancel()
        animators.clear()
    }
    private fun loop(
        duration: Long,
        reverse: Boolean,
        interp: TimeInterpolator,
        onFrame: (Float) -> Unit
    ) {
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = duration
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = if (reverse) ValueAnimator.REVERSE else ValueAnimator.RESTART
        a.interpolator = interp
        a.addUpdateListener { onFrame(it.animatedValue as Float) }
        animators.add(a)
        a.start()
    }
    private fun build() {
        loop(16000L, true, AccelerateDecelerateInterpolator()) { t ->
            val s = 1.07f + 0.05f * t
            b.imgBanner.scaleX = s
            b.imgBanner.scaleY = s
            b.imgBanner.translationX = (t - 0.5f) * 14f * d
            b.imgBanner.translationY = (0.5f - t) * 5f * d
        }
        loop(2600L, true, AccelerateDecelerateInterpolator()) { t ->
            val s = 1f + 0.025f * t
            b.imgAvatar.scaleX = s
            b.imgAvatar.scaleY = s
        }
        val w = 150f * d
        val shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(
                0xFFFFFFFF.toInt(),
                0xFFD8B4FE.toInt(),
                0xFFF9A8D4.toInt(),
                0xFFFFFFFF.toInt()
            ),
            floatArrayOf(0f, 0.4f, 0.7f, 1f),
            Shader.TileMode.MIRROR
        )
        b.txtProfileName.paint.shader = shader
        val m = Matrix()
        loop(3600L, false, LinearInterpolator()) { t ->
            m.setTranslate(t * 2f * w, 0f)
            shader.setLocalMatrix(m)
            b.txtProfileName.invalidate()
        }
        if (isMine) {
            val ev = ArgbEvaluator()
            val from = 0x33FFFFFF
            val to = 0xAA8B5CF6.toInt()
            loop(2400L, true, AccelerateDecelerateInterpolator()) { t ->
                b.cardName.strokeColor = ev.evaluate(t, from, to) as Int
            }
        }
        pressable(b.btnBack)
        pressable(b.btnChangeAvatar)
        pressable(b.btnRemoveAvatar)
        pressable(b.btnChangeBanner)
        pressable(b.btnRemoveBanner)
        pressable(b.btnSaveName)
        val hub = PressHub(b.root.context)
        hub.add(b.avatarWrap, 0.90f, 10f)
        hub.add(b.cardBanner, 0.96f, 5f)
        pressTap(b.cardAccount)
        b.cardAccount.rippleColor = android.content.res.ColorStateList.valueOf(0)
        b.root.post { b.cardAccount.setOnClickListener { } }
        hub.addList(b.recyclerPartners, 0.97f, 4f)
        hub.install()
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate()
                    .scaleX(0.93f).scaleY(0.93f)
                    .setDuration(110)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(280)
                    .setInterpolator(OvershootInterpolator(2.4f))
                    .start()
            }
            false
        }
    }
}
