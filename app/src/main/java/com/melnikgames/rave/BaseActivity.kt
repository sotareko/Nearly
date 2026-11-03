package com.melnikgames.rave
import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
open class BaseActivity : AppCompatActivity() {
    // NY-THEME-BEGIN
    protected open val newYearScreen: Boolean
        get() = false

    override fun onPostCreate(savedInstanceState: android.os.Bundle?) {
        super.onPostCreate(savedInstanceState)
        if (newYearScreen) NewYearTheme.applyScreen(this)
        if (newYearScreen) HalloweenTheme.applyScreen(this)
    }
    // NY-THEME-END
    protected open val closeEnter: Int
        get() = R.anim.rave_fade_in
    protected open val closeExit: Int
        get() = R.anim.rave_fade_out
    override fun onStart() {
        super.onStart()
        NetGuard.start(this)
    }
    override fun onStop() {
        NetGuard.stop(this)
        super.onStop()
    }
    override fun finish() {
        super.finish()
        overridePendingTransition(closeEnter, closeExit)
    }
    protected fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
fun Activity.openScreen(
    intent: Intent,
    enter: Int = R.anim.rave_fade_in,
    exit: Int = R.anim.rave_fade_out
) {
    startActivity(intent)
    overridePendingTransition(enter, exit)
}
