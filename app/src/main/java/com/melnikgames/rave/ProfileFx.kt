package com.melnikgames.rave

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.melnikgames.rave.databinding.ActivityProfileBinding

/**
 * Эффекты профиля. Раньше здесь были «дыхание» баннера и аватара, переливающееся имя
 * и пульсирующая рамка. Теперь остаются только отклик на нажатие.
 */
class ProfileFx(
    private val b: ActivityProfileBinding,
    @Suppress("unused") private val isMine: Boolean
) {
    private var built = false

    fun start() {
        if (built) return
        built = true
        build()
    }

    fun stop() {}

    fun release() {}

    private fun build() {
        pressable(b.btnBack)
        pressable(b.btnChangeAvatar)
        pressable(b.btnRemoveAvatar)
        pressable(b.btnChangeBanner)
        pressable(b.btnRemoveBanner)
        pressable(b.btnSaveName)
        val hub = PressHub(b.root.context)
        hub.add(b.avatarWrap, 0.95f, 3f)
        hub.add(b.cardBanner, 0.985f, 0f)
        pressTap(b.cardAccount)
        b.cardAccount.rippleColor = ColorStateList.valueOf(0)
        b.root.post { b.cardAccount.setOnClickListener { } }
        hub.addList(b.recyclerPartners, 0.98f, 2f)
        hub.install()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate()
                    .scaleX(0.96f).scaleY(0.96f)
                    .setDuration(100)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(180)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
            }
            false
        }
    }
}
