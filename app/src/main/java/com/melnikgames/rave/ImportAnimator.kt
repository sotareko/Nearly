package com.melnikgames.rave

import android.view.View
import android.view.animation.DecelerateInterpolator
import com.melnikgames.rave.databinding.ActivityImportBinding

/**
 * Экран импорта теперь без свечения, искр, колец и конфетти: элементы просто плавно появляются.
 */
class ImportAnimator(private val b: ActivityImportBinding) {
    private val d = b.root.context.resources.displayMetrics.density

    fun onStart() {}

    fun onStop() {}

    fun release() {}

    fun playIntro() {
        var delay = 0L
        for (v in listOf<View>(b.headerRow, b.txtHint, b.cardPick, b.btnNext)) {
            rise(v, delay)
            delay += 40L
        }
    }

    fun onVideoSelected(celebrate: Boolean) {}

    private fun rise(v: View, delay: Long) {
        v.alpha = 0f
        v.translationY = 12f * d
        v.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delay)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }
}
