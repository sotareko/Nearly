package com.melnikgames.rave

import android.view.View
import android.widget.FrameLayout

object StreakCardStyle {
    // Колонка с огоньком лежит на общей поверхности статистики: своей рамки и фона у неё нет.
    fun stroke(card: FrameLayout) {}

    fun apply(root: View, alive: Boolean) {
        root.background = null
    }
}
