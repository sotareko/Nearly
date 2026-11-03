package com.melnikgames.rave
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.lang.ref.WeakReference
object Fb {
    const val AUTH_REQUIRED = "AUTH_REQUIRED"
    private val CODE_RE = Regex("[A-HJ-NP-Z2-9]{6}")
    val db: FirebaseDatabase
        get() = FirebaseDatabase.getInstance()
    fun isValidCode(code: String?): Boolean = code != null && CODE_RE.matches(code)
    fun room(id: String): DatabaseReference {
        require(isValidCode(id)) { "bad room code" }
        return db.getReference("rooms").child(id)
    }
    fun invitations(uid: String): DatabaseReference =
        db.getReference("invitations").child(uid)
    fun userRooms(uid: String): DatabaseReference =
        db.getReference("userRooms").child(uid)
    fun pruneMyRoom(code: String) {
        if (!isValidCode(code)) return
        val me = FirebaseAuth.getInstance().currentUser?.uid ?: return
        userRooms(me).child(code).removeValue()
    }
    fun isSignedIn(): Boolean = try {
        val u = FirebaseAuth.getInstance().currentUser
        u != null && !u.isAnonymous
    } catch (e: Exception) {
        false
    }
    @Volatile
    var authPending = false
    @Volatile
    private var top: WeakReference<Activity>? = null
    private var tracking = false
    @Synchronized
    fun track(app: Application) {
        if (tracking) return
        tracking = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, s: Bundle?) {
                top = WeakReference(a)
            }
            override fun onActivityStarted(a: Activity) {
                top = WeakReference(a)
            }
            override fun onActivityResumed(a: Activity) {
                Blocked.onResume(a)
                top = WeakReference(a)
            }
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {
                if (top?.get() === a) top = null
            }
        })
    }
    fun goAuth(a: Activity) {
        if (a is AuthActivity) return
        if (authPending) return
        authPending = true
        a.startActivity(Intent(a, AuthActivity::class.java))
        a.finishAffinity()
    }
    private fun redirectToAuth() {
        Handler(Looper.getMainLooper()).post {
            if (authPending) return@post
            val act = top?.get()
            if (act != null && !act.isFinishing && !act.isDestroyed) {
                goAuth(act)
            } else {
                try {
                    val ctx: Context = FirebaseApp.getInstance().applicationContext
                    authPending = true
                    ctx.startActivity(
                        Intent(ctx, AuthActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                } catch (e: Exception) {
                    authPending = false
                }
            }
        }
    }
    fun withUid(onOk: (String) -> Unit, onFail: (String) -> Unit) {
        try {
            (FirebaseApp.getInstance().applicationContext as? Application)?.let { track(it) }
        } catch (e: Exception) {
        }
        val user = FirebaseAuth.getInstance().currentUser
        if (user != null && !user.isAnonymous) {
            onOk(user.uid)
            return
        }
        redirectToAuth()
        onFail(AUTH_REQUIRED)
    }
}
fun DataSnapshot.str(key: String): String = (child(key).value as? String) ?: ""
fun DataSnapshot.lng(key: String): Long = (child(key).value as? Number)?.toLong() ?: 0L
fun valueListener(
    onError: (DatabaseError) -> Unit = {},
    onData: (DataSnapshot) -> Unit
): ValueEventListener = object : ValueEventListener {
    override fun onDataChange(snapshot: DataSnapshot) {
        onData(snapshot)
    }
    override fun onCancelled(error: DatabaseError) {
        onError(error)
    }
}
