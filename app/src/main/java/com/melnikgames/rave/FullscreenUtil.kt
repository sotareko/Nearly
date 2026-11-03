package com.melnikgames.rave
import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.max
private fun Activity.applyBars() {
    val w = window
    WindowCompat.setDecorFitsSystemWindows(w, false)
    w.statusBarColor = Color.TRANSPARENT
    w.navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 29) {
        w.isStatusBarContrastEnforced = false
        w.isNavigationBarContrastEnforced = false
    }
    if (Build.VERSION.SDK_INT >= 28) {
        val lp = w.attributes
        lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        w.attributes = lp
    }
    val controller = WindowInsetsControllerCompat(w, w.decorView)
    controller.show(WindowInsetsCompat.Type.systemBars())
    controller.isAppearanceLightStatusBars = false
    controller.isAppearanceLightNavigationBars = false
}
fun Activity.enterEdgeToEdge(root: View) {
    window.setBackgroundDrawableResource(R.drawable.bg_screen)
    applyBars()
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val bottom = max(bars.bottom, ime.bottom)
        v.setPadding(bars.left, bars.top, bars.right, bottom)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val ch = v.getChildAt(i)
                if (ch is FireworksView || ch is HwBackView || ch is HwFxView || ch is NewYearBackView) {
                    val lp = ch.layoutParams as? ViewGroup.MarginLayoutParams
                    if (lp != null) {
                        lp.setMargins(-bars.left, -bars.top, -bars.right, -bottom)
                        ch.layoutParams = lp
                    }
                }
            }
        }
        insets
    }
    ViewCompat.requestApplyInsets(root)
    val act = this
    (this as? LifecycleOwner)?.lifecycle?.addObserver(LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
            act.applyBars()
            ViewCompat.requestApplyInsets(root)
        }
    })
    root.postDelayed({
        act.applyBars()
        ViewCompat.requestApplyInsets(root)
    }, 500)
}
fun Activity.enterEdgeToEdge() {
    val content = findViewById<ViewGroup>(android.R.id.content)
    val root = content.getChildAt(0) ?: content
    enterEdgeToEdge(root)
}
fun Activity.enterFullscreen(root: View) = enterEdgeToEdge(root)
