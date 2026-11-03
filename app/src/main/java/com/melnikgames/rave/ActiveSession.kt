package com.melnikgames.rave
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import java.lang.ref.WeakReference
object ActiveSession {
    private const val NODE = "activeSession"
    private const val CLAIM_WINDOW_MS = 60000L
    private var started = false
    private var app: Application? = null
    private var ref: DatabaseReference? = null
    private var listener: ValueEventListener? = null
    private var watchedUid: String? = null
    private var top: WeakReference<Activity>? = null
    private var pendingRedirect = false
    private var claimUntil = 0L
    @Synchronized
    fun start(application: Application) {
        if (started) return
        started = true
        app = application
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {
                top = WeakReference(a)
                if (pendingRedirect) {
                    pendingRedirect = false
                    if (a !is AuthActivity) Fb.goAuth(a)
                }
            }
            override fun onActivityPaused(a: Activity) {
                if (top?.get() === a) top = null
            }
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        FirebaseAuth.getInstance().addAuthStateListener(FirebaseAuth.AuthStateListener { fa ->
            watch(fa.currentUser?.uid)
        })
    }
    fun beginClaim() {
        claimUntil = System.currentTimeMillis() + CLAIM_WINDOW_MS
    }
    fun claim(ctx: Context, uid: String) {
        try {
            val m = HashMap<String, Any>()
            m["device"] = Blocked.deviceId(ctx)
            m["model"] = (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).take(80)
            m["ts"] = ServerValue.TIMESTAMP
            claimUntil = System.currentTimeMillis() + CLAIM_WINDOW_MS
            Fb.db.getReference(NODE).child(uid).setValue(m).addOnCompleteListener {
                claimUntil = 0L
            }
        } catch (e: Exception) {
            claimUntil = 0L
        }
    }
    fun release(uid: String) {
        try {
            val a = app ?: return
            val mine = Blocked.deviceId(a)
            Fb.db.getReference(NODE).child(uid).runTransaction(object : Transaction.Handler {
                override fun doTransaction(d: MutableData): Transaction.Result {
                    val dev = d.child("device").getValue(String::class.java)
                    if (dev == mine) {
                        d.value = null
                        return Transaction.success(d)
                    }
                    return Transaction.abort()
                }
                override fun onComplete(e: DatabaseError?, committed: Boolean, s: DataSnapshot?) {}
            })
        } catch (e: Exception) {
        }
    }
    @Synchronized
    private fun watch(uid: String?) {
        if (uid == watchedUid) return
        detach()
        watchedUid = uid
        if (uid == null) return
        val r = Fb.db.getReference(NODE).child(uid)
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                onSession(uid, s)
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref = r
        listener = l
        r.addValueEventListener(l)
    }
    private fun detach() {
        val r = ref
        val l = listener
        if (r != null && l != null) r.removeEventListener(l)
        ref = null
        listener = null
    }
    private fun onSession(uid: String, s: DataSnapshot) {
        val a = app ?: return
        if (!s.exists()) return
        val dev = s.child("device").getValue(String::class.java) ?: return
        if (dev == Blocked.deviceId(a)) return
        if (System.currentTimeMillis() < claimUntil) return
        if (FirebaseAuth.getInstance().currentUser?.uid != uid) return
        kick(a, uid)
    }
    private fun kick(a: Application, oldUid: String) {
        detach()
        watchedUid = null
        try {
            GoogleSignIn.getClient(a, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()).signOut()
        } catch (e: Exception) {
        }
        FirebaseAuth.getInstance().signOut()
        try { Avatars.deleteMine(a) } catch (e: Exception) {}
        try { Banners.deleteMine(a) } catch (e: Exception) {}
        a.getSharedPreferences("rave_media", Context.MODE_PRIVATE).edit().clear().apply()
        try { Store(a).resetProfile() } catch (e: Exception) {}
        Profiles.invalidate(oldUid)
        Toast.makeText(a, R.string.account_signed_out_other_device, Toast.LENGTH_LONG).show()
        val t = top?.get()
        if (t != null) Fb.goAuth(t) else pendingRedirect = true
    }
}
