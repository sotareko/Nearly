package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener
import java.lang.ref.WeakReference
import java.util.UUID
object Blocked {
    private const val PREFS = "rave_device"
    private var current: WeakReference<Activity>? = null
    private var watchRef: DatabaseReference? = null
    private var watchListener: ValueEventListener? = null
    private var authHooked = false
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun deviceId(ctx: Context): String {
        val sp = prefs(ctx)
        sp.getString("id", null)?.let { return it }
        var id = try {
            Settings.Secure.getString(ctx.applicationContext.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (e: Exception) {
            null
        }
        if (id.isNullOrBlank() || id == "9774d56d682e549c") {
            id = "g" + UUID.randomUUID().toString().replace("-", "")
        }
        id = id.replace(Regex("[^A-Za-z0-9_-]"), "")
        sp.edit().putString("id", id).apply()
        return id
    }
    fun flagged(ctx: Context): Boolean = prefs(ctx).getBoolean("blocked", false)
    fun setFlag(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean("blocked", v).apply()
    }
    fun check(ctx: Context, cb: (Boolean?) -> Unit) {
        try {
            Fb.db.getReference("blocked").child(deviceId(ctx)).addListenerForSingleValueEvent(
                valueListener(onError = { _ -> cb(null) }) { snap -> cb(snap.exists()) }
            )
        } catch (e: Exception) {
            cb(null)
        }
    }
    fun open(a: Activity) {
        if (a is BlockedActivity || a.isFinishing) return
        a.startActivity(Intent(a, BlockedActivity::class.java))
        a.finishAffinity()
    }
    private fun openCurrent() {
        val a = current?.get() ?: return
        if (!a.isFinishing && !a.isDestroyed) open(a)
    }
    private fun startWatch(ctx: Context) {
        if (watchListener != null) return
        val app = ctx.applicationContext
        val user = try {
            FirebaseAuth.getInstance().currentUser
        } catch (e: Exception) {
            null
        }
        if (user == null) {
            if (!authHooked) {
                authHooked = true
                try {
                    FirebaseAuth.getInstance().addAuthStateListener { auth ->
                        if (auth.currentUser != null) startWatch(app)
                    }
                } catch (e: Exception) {
                    authHooked = false
                }
            }
            return
        }
        try {
            val r = Fb.db.getReference("blocked").child(deviceId(app))
            val l = valueListener(onError = { _ ->
                stopWatch()
            }) { snap ->
                if (snap.exists()) {
                    setFlag(app, true)
                    openCurrent()
                } else {
                    setFlag(app, false)
                }
            }
            watchRef = r
            watchListener = l
            r.addValueEventListener(l)
        } catch (e: Exception) {
            watchRef = null
            watchListener = null
        }
    }
    private fun stopWatch() {
        try {
            watchListener?.let { watchRef?.removeEventListener(it) }
        } catch (e: Exception) {
        }
        watchRef = null
        watchListener = null
    }
    fun onResume(a: Activity) {
        if (a is BlockedActivity) return
        current = WeakReference(a)
        if (flagged(a)) {
            open(a)
            return
        }
        startWatch(a)
    }
}
