package com.melnikgames.rave
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.database.DatabaseReference
internal class WatchTypingRead(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    private val TYPING_IDLE_MS = 4000L
    private var iAmTyping = false
    private var typingIds: List<String> = emptyList()
    private val typingNames = HashMap<String, String>()
    private var lastReadSent = ""
    private val stopTypingRunnable = Runnable { stopTyping() }
    fun setupTypingAndRead() {
        b.editMessage.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (s == null || s.toString().isBlank()) stopTyping() else notifyTyping()
            }
        })
        b.recyclerChat.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) markReadIfVisible()
            }
        })
    }
    private fun notifyTyping() {
        if (!a.attached || a.uid.isEmpty()) return
        if (!iAmTyping) {
            iAmTyping = true
            Fb.room(a.roomId).child("typing").child(a.uid).setValue(true)
        }
        handler.removeCallbacks(stopTypingRunnable)
        handler.postDelayed(stopTypingRunnable, TYPING_IDLE_MS)
    }
    private fun stopTyping() {
        handler.removeCallbacks(stopTypingRunnable)
        if (!iAmTyping) return
        iAmTyping = false
        if (a.uid.isNotEmpty()) {
            Fb.room(a.roomId).child("typing").child(a.uid).removeValue()
        }
    }
    fun attachTypingAndRead(room: DatabaseReference) {
        val uid = a.uid
        iAmTyping = false
        lastReadSent = ""
        typingIds = emptyList()
        typingNames.clear()
        renderTyping()
        room.child("typing").child(uid).onDisconnect().removeValue()
        a.listen(room.child("typing"), a.wValueListener { s ->
            val ids = ArrayList<String>()
            for (c in s.children) {
                val k = c.key ?: continue
                if (k != uid && c.value == true) ids.add(k)
            }
            typingIds = ids
            for (id in ids) {
                if (!typingNames.containsKey(id)) {
                    Profiles.get(id) { prof ->
                        typingNames[id] = if (prof.name.isNotEmpty()) prof.name else "Гость"
                        if (a.attached) renderTyping()
                    }
                }
            }
            renderTyping()
        })
        a.listen(room.child("reads"), a.wValueListener { s ->
            var max = ""
            for (c in s.children) {
                val k = c.key ?: continue
                if (k == uid) continue
                val v = c.value as? String ?: continue
                if (v > max) max = v
            }
            a.adapter.setReadUpTo(max)
        })
    }
    fun detachTypingAndRead() {
        stopTyping()
        typingIds = emptyList()
        a.adapter.setTypers(emptyList())
    }
    private fun renderTyping() {
        if (!a.attached) {
            a.adapter.setTypers(emptyList())
            return
        }
        val list = ArrayList<ChatAdapter.Typer>()
        for (id in typingIds) {
            if (list.size >= 3) break
            list.add(ChatAdapter.Typer(id, typingNames[id] ?: "…"))
        }
        val stick = a.wChat.isNearBottom()
        a.adapter.setTypers(list)
        if (stick && list.isNotEmpty()) b.recyclerChat.scrollToPosition(a.adapter.itemCount - 1)
    }
    fun markReadIfVisible() {
        if (!a.attached || !a.started || a.uid.isEmpty() || !a.wChat.initialChatLoaded) return
        if (a.wPlayer.isFullscreen || b.chatArea.visibility != View.VISIBLE) return
        if (!a.wChat.isNearBottom()) return
        val id = a.adapter.lastMessageId() ?: return
        if (id <= lastReadSent) return
        lastReadSent = id
        Fb.room(a.roomId).child("reads").child(a.uid).setValue(id)
    }
}
