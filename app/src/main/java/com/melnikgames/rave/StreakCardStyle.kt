package com.melnikgames.rave

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.FrameLayout
import com.google.android.material.card.MaterialCardView

object StreakCardStyle {
    fun stroke(card: FrameLayout) {
        (card as? MaterialCardView)?.strokeColor = 0x66B794F6.toInt()
    }

    fun apply(root: View, alive: Boolean) {
        val d = root.resources.displayMetrics.density
        val card = root.parent as? MaterialCardView
        val r = card?.radius ?: (22f * d)
        val base = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (alive) intArrayOf(0xFF2E1170.toInt(), 0xFF120826.toInt())
            else intArrayOf(0xFF1D1830.toInt(), 0xFF0E0B17.toInt())
        ).apply { cornerRadius = r }
        val glow = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 120f * d
            setGradientCenter(0.8f, 0.3f)
            colors = if (alive) intArrayOf(0x73FF8A2B, 0x00FF8A2B) else intArrayOf(0x1FFFFFFF, 0x00FFFFFF)
            cornerRadius = r
        }
        root.background = LayerDrawable(arrayOf(base, glow))
    }
}
