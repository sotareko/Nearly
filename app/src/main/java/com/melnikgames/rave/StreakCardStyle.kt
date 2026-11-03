package com.melnikgames.rave
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import com.google.android.material.card.MaterialCardView
object StreakCardStyle {
    fun stroke(card: FrameLayout) {
        (card as? MaterialCardView)?.strokeColor = 0x80FFC77A.toInt()
    }
    fun apply(root: View, alive: Boolean) {
        val colors = if (alive)
            intArrayOf(0xFFFFA62E.toInt(), 0xFFF0561F.toInt())
        else
            intArrayOf(0xFFC9772A.toInt(), 0xFF8E4318.toInt())
        val card = root.parent as? MaterialCardView
        val r = card?.radius ?: (20f * root.resources.displayMetrics.density)
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = r
        }
    }
}
