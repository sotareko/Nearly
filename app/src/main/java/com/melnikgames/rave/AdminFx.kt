package com.melnikgames.rave
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.hypot
import kotlin.math.max
object AdminFx {
    const val HIDE_BARS = false
    const val EXTRA_X = "fx_x"
    const val EXTRA_Y = "fx_y"
    fun open(from: Activity, origin: View? = null) {
        val i = Intent(from, AdminActivity::class.java)
        if (origin != null) {
            val l = IntArray(2)
            origin.getLocationOnScreen(l)
            i.putExtra(EXTRA_X, l[0] + origin.width / 2)
            i.putExtra(EXTRA_Y, l[1] + origin.height / 2)
        }
        from.startActivity(i)
    }
    @Suppress("DEPRECATION")
    fun prepare(a: Activity) {
        a.overridePendingTransition(R.anim.rave_admin_in, R.anim.rave_admin_menu_out)
        val w = a.window
        WindowCompat.setDecorFitsSystemWindows(w, false)
        w.statusBarColor = Color.TRANSPARENT
        w.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = w.attributes
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            w.attributes = lp
        }
    }
    fun setup(a: Activity, frame: FrameLayout, root: LinearLayout, list: LinearLayout) {
        val d = a.resources.displayMetrics.density
        val w = a.window
        val ctl = WindowInsetsControllerCompat(w, frame)
        ctl.isAppearanceLightStatusBars = false
        ctl.isAppearanceLightNavigationBars = false
        if (HIDE_BARS) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, ins ->
            val b = ins.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            root.setPadding(b.left, b.top, b.right, 0)
            list.setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (24 * d).toInt() + b.bottom)
            ins
        }
        ViewCompat.requestApplyInsets(frame)
        for (i in 0 until minOf(2, root.childCount)) {
            val v = root.getChildAt(i)
            v.alpha = 0f
            v.translationY = -18f * d
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(260L + i * 80L).setDuration(400)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        frame.visibility = View.INVISIBLE
        frame.post { reveal(a, frame) }
    }
    private fun reveal(a: Activity, v: View) {
        val w = v.width
        val h = v.height
        if (w == 0 || h == 0) { v.visibility = View.VISIBLE; return }
        try {
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            val it = a.intent
            val cx = ((it?.getIntExtra(EXTRA_X, loc[0] + w / 2) ?: (loc[0] + w / 2)) - loc[0]).coerceIn(0, w)
            val cy = ((it?.getIntExtra(EXTRA_Y, loc[1] + h / 2) ?: (loc[1] + h / 2)) - loc[1]).coerceIn(0, h)
            val r = hypot(max(cx, w - cx).toFloat(), max(cy, h - cy).toFloat())
            v.scaleX = 1.07f
            v.scaleY = 1.07f
            v.visibility = View.VISIBLE
            v.animate().scaleX(1f).scaleY(1f).setDuration(650)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()
            ViewAnimationUtils.createCircularReveal(v, cx, cy, 0f, r).apply {
                duration = 560
                interpolator = DecelerateInterpolator(1.3f)
                start()
            }
        } catch (e: Exception) {
            v.visibility = View.VISIBLE
        }
    }
    @Suppress("DEPRECATION")
    fun exit(a: Activity) {
        a.overridePendingTransition(R.anim.rave_admin_menu_in, R.anim.rave_admin_out)
    }
    fun touch(a: Activity, ev: MotionEvent) {
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        val frame = content.getChildAt(0) as? ViewGroup ?: return
        val pb = frame.getChildAt(0) as? ParticleBackground ?: return
        pb.pointer(ev.rawX, ev.rawY, ev.actionMasked)
    }
}
