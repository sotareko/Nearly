package com.melnikgames.rave
import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
object OnlineTotal {
    private fun ref(): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("roomOnline")
    fun enter(act: Activity, uid: String) {
        try {
            val me = ref().child(uid)
            val conn = FirebaseDatabase.getInstance().getReference(".info/connected")
            val l = object : ValueEventListener {
                override fun onDataChange(s: DataSnapshot) {
                    if (s.value == true) {
                        me.onDisconnect().removeValue()
                        me.setValue(true)
                    }
                }
                override fun onCancelled(error: DatabaseError) {}
            }
            conn.addValueEventListener(l)
            val app = act.application
            val cb = object : Application.ActivityLifecycleCallbacks {
                override fun onActivityDestroyed(a: Activity) {
                    if (a === act) {
                        try {
                            conn.removeEventListener(l)
                            me.removeValue()
                        } catch (e: Exception) {
                        }
                        app.unregisterActivityLifecycleCallbacks(this)
                    }
                }
                override fun onActivityCreated(a: Activity, s: Bundle?) {}
                override fun onActivityStarted(a: Activity) {}
                override fun onActivityResumed(a: Activity) {}
                override fun onActivityPaused(a: Activity) {}
                override fun onActivityStopped(a: Activity) {}
                override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
            }
            app.registerActivityLifecycleCallbacks(cb)
        } catch (e: Exception) {
        }
    }
    class Watcher {
        private var r: DatabaseReference? = null
        private var l: ValueEventListener? = null
        fun start(onCount: (Int) -> Unit) {
            if (l != null) return
            try {
                val ref = ref()
                val listener = object : ValueEventListener {
                    override fun onDataChange(s: DataSnapshot) {
                        onCount(s.childrenCount.toInt())
                    }
                    override fun onCancelled(error: DatabaseError) {}
                }
                ref.addValueEventListener(listener)
                r = ref
                l = listener
            } catch (e: Exception) {
            }
        }
        fun stop() {
            try {
                l?.let { r?.removeEventListener(it) }
            } catch (e: Exception) {
            }
            l = null
            r = null
        }
    }
}
