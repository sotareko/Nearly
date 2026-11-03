package com.melnikgames.rave
import android.content.Context
import com.google.firebase.database.ValueEventListener
object Deleted {
    private val ids = HashSet<String>()
    private var started = false
    private var listener: ValueEventListener? = null
    fun has(uid: String): Boolean = synchronized(ids) { uid in ids }
    fun start(ctx: Context) {
        if (started) return
        val app = ctx.applicationContext
        Fb.withUid({ me ->
            if (started) return@withUid
            started = true
            val l = valueListener { snap ->
                val list = snap.children.mapNotNull { it.key }
                synchronized(ids) {
                    ids.clear()
                    ids.addAll(list)
                }
                if (me in list) Fb.db.getReference("deleted").child(me).removeValue()
                prune(app, list.filter { it != me })
            }
            listener = l
            Fb.db.getReference("deleted").addValueEventListener(l)
        }, { _ -> })
    }
    private fun prune(app: Context, list: List<String>) {
        if (Store(app).applyDeleted(list)) Profiles.publishStats(app)
    }
}
