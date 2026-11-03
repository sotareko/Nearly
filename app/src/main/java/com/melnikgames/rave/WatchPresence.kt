package com.melnikgames.rave
import com.google.firebase.database.DatabaseReference
import com.melnikgames.rave.WatchActivity.Companion.PRESENCE_LEAVE_DELAY_MS
internal class WatchPresence(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    var onlineOthers: List<String> = emptyList()
    private val knownOthers = HashSet<String>()
    private val pendingLeaves = HashMap<String, Runnable>()
    private var presenceInitialized = false
    fun resetForAttach() {
        presenceInitialized = false
        knownOthers.clear()
    }
    fun attach(room: DatabaseReference) {
        val myPresence = room.child("presence").child(a.uid)
        OnlineTotal.enter(a, a.uid)
        a.listen(Fb.db.getReference(".info/connected"), a.wValueListener { s ->
            if (s.value == true) {
                myPresence.onDisconnect().removeValue()
                myPresence.setValue(true)
            }
        })
        a.listen(room.child("presence"), a.wValueListener { s ->
            b.txtOnlineCount?.text = s.childrenCount.toString()
            val others = ArrayList<String>()
            for (c in s.children) {
                val k = c.key
                if (k != null && k != a.uid) others.add(k)
            }
            onlineOthers = others
            handlePresence(others)
        })
    }
    fun detach() {
        for (r in pendingLeaves.values) handler.removeCallbacks(r)
        pendingLeaves.clear()
        knownOthers.clear()
        presenceInitialized = false
    }
    fun clearOthers() {
        onlineOthers = emptyList()
    }
    private fun handlePresence(others: List<String>) {
        val current = HashSet<String>(others)
        if (!presenceInitialized) {
            presenceInitialized = true
            knownOthers.clear()
            knownOthers.addAll(current)
            return
        }
        for (id in current) {
            if (knownOthers.add(id)) {
                val pendingLeave = pendingLeaves.remove(id)
                if (pendingLeave != null) {
                    handler.removeCallbacks(pendingLeave)
                } else {
                    announce(id, R.string.user_joined)
                }
            }
        }
        val gone = ArrayList<String>()
        for (id in knownOthers) if (!current.contains(id)) gone.add(id)
        for (id in gone) {
            knownOthers.remove(id)
            if (pendingLeaves.containsKey(id)) continue
            val r = Runnable {
                pendingLeaves.remove(id)
                if (a.attached) announce(id, R.string.user_left)
            }
            pendingLeaves[id] = r
            handler.postDelayed(r, PRESENCE_LEAVE_DELAY_MS)
        }
    }
    private fun announce(id: String, formatRes: Int) {
        Profiles.get(id) { prof ->
            val name = if (prof.name.isNotEmpty()) prof.name else "Гость"
            a.adapter.addSystem(a.getString(formatRes, name))
            b.recyclerChat.scrollToPosition(a.adapter.itemCount - 1)
        }
    }
}
