package com.melnikgames.rave
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.melnikgames.rave.WatchActivity.Companion.PAGE_SIZE
internal class WatchChat(private val a: WatchActivity) {
    private val b get() = a.b
    lateinit var adapter: ChatAdapter
    var initialChatLoaded = false
    private var chatSession = 0
    private var oldestKey: String? = null
    private var hasMore = true
    private var loadingOlder = false
    private var replyTarget: ChatMessage? = null
    private val lastReactionCounts = HashMap<String, Map<String, Long>>()
    private val REACTION_FX_WIDTH_FRACTION = 0.25f
    fun bind() {
        adapter = ChatAdapter(
            myUid = { a.uid },
            onReact = { msgId, emoji -> addReaction(msgId, emoji) }
        )
        adapter.onQuoteClick = { id -> jumpTo(id) }
        adapter.onReport = { m -> Reports.report(a, a.roomId, m) }
        adapter.onAvatar = { m -> UserCard.show(a, m.uid, m.name) }
        adapter.onMessageMenu = { m -> showMessageMenu(m) }
        b.recyclerChat.layoutManager = LinearLayoutManager(a).apply { stackFromEnd = true }
        b.recyclerChat.adapter = adapter
        ItemTouchHelper(
            ReplySwipeCallback(
                a,
                canReply = { pos -> adapter.canReply(pos) },
                onReply = { pos -> adapter.getItem(pos)?.let { startReply(it) } }
            )
        ).attachToRecyclerView(b.recyclerChat)
        b.recyclerChat.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy >= 0) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                if (lm.findFirstVisibleItemPosition() <= 2) loadOlder()
            }
        })
        b.btnReplyClose.setOnClickListener { cancelReply() }
    }
    fun attach(room: DatabaseReference) {
        adapter.clear()
        lastReactionCounts.clear()
        a.wTicker.clearTicker()
        cancelReply()
        initialChatLoaded = false
        oldestKey = null
        hasMore = true
        loadingOlder = false
        chatSession++
        val session = chatSession
        if (!a.joinedMessageShown) {
            a.joinedMessageShown = true
            adapter.addSystem(a.getString(R.string.you_joined))
            b.recyclerChat.scrollToPosition(adapter.itemCount - 1)
        }
        loadInitialMessages(room, session)
    }
    private fun loadInitialMessages(room: DatabaseReference, session: Int) {
        val messages = room.child("messages")
        messages.orderByKey().limitToLast(PAGE_SIZE)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(s: DataSnapshot) {
                    if (session != chatSession || !a.attached) return
                    oldestKey = s.children.firstOrNull()?.key
                    hasMore = s.childrenCount >= PAGE_SIZE
                    attachLiveMessages(messages, session, oldestKey, false)
                }
                override fun onCancelled(error: DatabaseError) {
                    if (session != chatSession || !a.attached) return
                    hasMore = false
                    attachLiveMessages(messages, session, null, true)
                }
            })
    }
    private fun attachLiveMessages(
        messages: DatabaseReference,
        session: Int,
        fromKey: String?,
        fallback: Boolean
    ) {
        val q: Query = when {
            fromKey != null -> messages.orderByKey().startAt(fromKey)
            fallback -> messages.orderByKey().limitToLast(PAGE_SIZE)
            else -> messages.orderByKey()   // комната пуста: придут только новые
        }
        val listener: ChildEventListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val m = parseMessage(snapshot)
                lastReactionCounts[m.id] = parseReactions(snapshot)
                if (adapter.contains(m.id)) return
                if (oldestKey == null) oldestKey = m.id
                val stick = !initialChatLoaded || m.uid == a.uid || isNearBottom()
                adapter.add(m)
                if (stick) b.recyclerChat.scrollToPosition(adapter.itemCount - 1)
                b.recyclerChat.post { a.wTyping.markReadIfVisible() }
                if (initialChatLoaded && m.uid != a.uid &&
                    m.text.isNotEmpty() && m.stickerBase64 == null
                ) {
                    a.wTicker.enqueueTicker("\uD83D\uDCAD " + m.name + ": " + m.text)
                }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                handleReactionsChanged(key, snapshot)
                handleEdited(key, snapshot)
            }
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        q.addChildEventListener(listener)
        a.removers.add { q.removeEventListener(listener) }
        q.addListenerForSingleValueEvent(a.wValueListener {
            if (session == chatSession) {
                initialChatLoaded = true
                b.recyclerChat.post { a.wTyping.markReadIfVisible() }
                fillScreenIfNeeded()
            }
        })
    }
    private fun loadOlder(onDone: (() -> Unit)? = null) {
        val end = oldestKey ?: return
        if (!hasMore || loadingOlder || !a.attached) return
        loadingOlder = true
        val session = chatSession
        val q = Fb.room(a.roomId).child("messages").orderByKey().endAt(end).limitToLast(PAGE_SIZE + 1)
        q.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (session != chatSession || !a.attached) return
                loadingOlder = false
                val older = ArrayList<ChatMessage>()
                for (c in s.children) {
                    if (c.key == end) continue
                    lastReactionCounts[c.key ?: ""] = parseReactions(c)
                    older.add(parseMessage(c))
                }
                hasMore = older.size >= PAGE_SIZE
                if (older.isEmpty()) {
                    onDone?.invoke()
                    return
                }
                oldestKey = older.first().id
                val lm = b.recyclerChat.layoutManager as LinearLayoutManager
                val first = lm.findFirstVisibleItemPosition()
                val top = lm.findViewByPosition(first)?.top ?: 0
                val added = adapter.prepend(older)
                if (first >= 0 && added > 0) lm.scrollToPositionWithOffset(first + added, top)
                val l: ChildEventListener = object : ChildEventListener {
                    override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {}
                    override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                        val key = snapshot.key ?: return
                        handleReactionsChanged(key, snapshot)
                        handleEdited(key, snapshot)
                    }
                    override fun onChildRemoved(snapshot: DataSnapshot) {}
                    override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
                    override fun onCancelled(error: DatabaseError) {}
                }
                q.addChildEventListener(l)
                a.removers.add { q.removeEventListener(l) }
                onDone?.invoke()
                fillScreenIfNeeded()
            }
            override fun onCancelled(error: DatabaseError) {
                if (session == chatSession) loadingOlder = false
            }
        })
    }
    private fun fillScreenIfNeeded() {
        b.recyclerChat.postDelayed({
            val rv = b.recyclerChat
            if (a.attached && hasMore && !loadingOlder && rv.isShown && rv.height > 0 &&
                !rv.canScrollVertically(-1)
            ) {
                loadOlder()
            }
        }, 250)
    }
    fun isNearBottom(): Boolean {
        val lm = b.recyclerChat.layoutManager as? LinearLayoutManager ?: return true
        return lm.findLastVisibleItemPosition() >= adapter.itemCount - 2
    }
    private fun jumpTo(id: String) {
        val idx = adapter.indexOf(id)
        if (idx >= 0) {
            val lm = b.recyclerChat.layoutManager as LinearLayoutManager
            lm.scrollToPositionWithOffset(idx, b.recyclerChat.height / 3)
            b.recyclerChat.post { adapter.flash(id) }
            return
        }
        if (hasMore) loadOlder { jumpTo(id) }
    }
    private fun parseMessage(snapshot: DataSnapshot): ChatMessage {
        val sticker = (snapshot.child("sticker").value as? String)
            ?.takeIf { it.isNotEmpty() }
        val photo = (snapshot.child("photo").value as? String)
            ?.takeIf { it.isNotEmpty() }
        return ChatMessage(
            snapshot.key ?: "",
            a.wStr(snapshot, "uid"),
            a.wStr(snapshot, "name"),
            a.wStr(snapshot, "text"),
            a.wLng(snapshot, "ts"),
            sticker,
            parseReactions(snapshot),
            photoBase64 = photo,
            replyToId = (snapshot.child("replyToId").value as? String)?.takeIf { it.isNotEmpty() },
            replyToName = snapshot.child("replyToName").value as? String,
            replyToText = snapshot.child("replyToText").value as? String,
            photoUrl = (snapshot.child("photoUrl").value as? String)?.takeIf { it.isNotEmpty() },
            stickerUrl = (snapshot.child("stickerUrl").value as? String)?.takeIf { it.isNotEmpty() },
            edited = a.wLng(snapshot, "edited")
        )
    }
    private fun startReply(m: ChatMessage) {
        replyTarget = m
        b.txtReplyBarName.text = m.name
        b.txtReplyBarText.text = m.previewText(a)
        b.replyBar.visibility = View.VISIBLE
        b.editMessage.requestFocus()
        val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(b.editMessage, InputMethodManager.SHOW_IMPLICIT)
    }
    fun cancelReply() {
        replyTarget = null
        b.replyBar.visibility = View.GONE
    }
    fun putReply(msg: HashMap<String, Any>) {
        val r = replyTarget ?: return
        msg["replyToId"] = r.id
        msg["replyToName"] = r.name
        msg["replyToText"] = r.previewText(a)
    }
    private fun handleEdited(key: String, snapshot: DataSnapshot) {
        adapter.updateText(key, a.wStr(snapshot, "text"), a.wLng(snapshot, "edited"))
    }
    private fun canEdit(m: ChatMessage): Boolean =
        m.id.isNotEmpty() && !m.system && a.uid.isNotEmpty() && m.uid == a.uid && m.text.isNotEmpty() &&
            m.photoUrl == null && m.photoBase64 == null && m.stickerUrl == null && m.stickerBase64 == null
    fun showMessageMenu(m: ChatMessage) {
        if (m.id.isEmpty() || m.system || a.isFinishing || a.isDestroyed) return
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(Pair("Ответить", { startReply(m) }))
        if (m.uid.isNotEmpty() && m.uid != a.uid) items.add(Pair("Написать лично", { a.startActivity(DmActivity.intent(a, m.uid, m.name)) }))
        if (m.text.isNotEmpty()) items.add(Pair("Скопировать текст", { copyText(m.text) }))
        if (canEdit(m)) items.add(Pair("Изменить", { showEditDialog(m) }))
        NearlyDialog.list(a, "Сообщение", m.previewText(a), items)
    }
    private fun copyText(text: String) {
        val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Nearly", text))
        a.wToast("Скопировано")
    }
    private fun showEditDialog(m: ChatMessage) {
        val et = android.widget.EditText(a)
        et.setText(m.text)
        et.setSelection(et.text.length)
        et.setTextColor(0xFFECEAE4.toInt())
        et.setHintTextColor(androidx.core.content.ContextCompat.getColor(a, R.color.nm_text_dim))
        et.hint = "Сообщение"
        et.backgroundTintList = android.content.res.ColorStateList.valueOf(
            androidx.core.content.ContextCompat.getColor(a, R.color.nm_accent)
        )
        et.filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(1000))
        et.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        et.maxLines = 6
        val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        var dlg: android.app.Dialog? = null
        dlg = NearlyDialog.show(
            a, "Изменить сообщение", null, et,
            listOf(
                NearlyDialog.Action("Отмена"),
                NearlyDialog.Action("Сохранить", true) {
                    val t = et.text.toString().trim().take(1000)
                    if (t.isEmpty()) {
                        a.wToast("Сообщение не может быть пустым")
                    } else {
                        imm.hideSoftInputFromWindow(et.windowToken, 0)
                        dlg?.dismiss()
                        if (t != m.text) saveEdit(m, t)
                    }
                }
            )
        )
        dlg?.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        et.requestFocus()
        et.post { imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT) }
    }
    private fun saveEdit(m: ChatMessage, t: String) {
        if (a.uid.isEmpty() || m.id.isEmpty()) return
        val ref = Fb.room(a.roomId).child("messages").child(m.id)
        val upd = hashMapOf<String, Any>("text" to t, "edited" to ServerValue.TIMESTAMP)
        ref.updateChildren(upd).addOnFailureListener {
            ref.child("text").setValue(t).addOnFailureListener {
                a.wToast("Не удалось изменить: правила базы не разрешают")
            }
        }
    }
    private fun handleReactionsChanged(key: String, snapshot: DataSnapshot) {
        val now = parseReactions(snapshot)
        val prev = lastReactionCounts[key] ?: emptyMap()
        lastReactionCounts[key] = now
        adapter.updateReactions(key, now)
        for ((emoji, c) in now) {
            val delta = c - (prev[emoji] ?: 0L)
            if (delta > 0L) playReactionFx(emoji, delta)
        }
    }
    private fun parseReactions(s: DataSnapshot): Map<String, Long> {
        val r = HashMap<String, Long>()
        for (c in s.child("reactions").children) {
            val k = c.key ?: continue
            val num = c.value as? Number
            val count: Long = if (num != null) {
                num.toLong()
            } else {
                var n = 0L
                for (u in c.children) {
                    val vv = u.value
                    n += if (vv is Number) vv.toLong() else 1L
                }
                n
            }
            if (count > 0) r[k] = count
        }
        return r
    }
    private fun playReactionFx(emoji: String, delta: Long) {
        if (CustomReactions.isCustom(emoji)) {
            val strength = delta.coerceIn(1L, 3L).toInt()
            CustomReactions.load(emoji) { bmp ->
                if (bmp != null && !a.isDestroyed && !a.isFinishing) b.reactionFx.burstBitmap(bmp, strength)
            }
            return
        }
        RfxLog.d("2 activity " + emoji + " vis=" + b.reactionFx.visibility + " size=" + b.reactionFx.width + "x" + b.reactionFx.height)
        b.reactionFx.burst(emoji, delta.coerceIn(1L, 3L).toInt())
    }
    fun setupReactionFxStrip() {
        val fx = b.reactionFx
        val container = b.playerContainer
        fun fit() {
            val w = container.width
            if (w <= 0) return
            val lp = fx.layoutParams as? FrameLayout.LayoutParams ?: return
            val want = (w * REACTION_FX_WIDTH_FRACTION).toInt()
            if (lp.width != want || lp.gravity != Gravity.END) {
                lp.width = want
                lp.gravity = Gravity.END
                fx.layoutParams = lp
            }
        }
        container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
        container.post { fit() }
    }
    private fun addReaction(msgId: String, emoji: String) {
        if (a.uid.isEmpty() || msgId.isEmpty()) return
        val ref = Fb.room(a.roomId).child("messages").child(msgId).child("reactions").child(emoji)
        ref.setValue(ServerValue.increment(1))
    }
    fun sendMessage() {
        val text = b.editMessage.text.toString().trim().take(1000)
        if (text.isEmpty() || a.uid.isEmpty()) return
        a.wSend.playSendFly()
        val msg = hashMapOf<String, Any>(
            "uid" to a.uid,
            "name" to a.store.userName.take(60),
            "text" to text,
            "ts" to ServerValue.TIMESTAMP
        )
        putReply(msg)
        Fb.room(a.roomId).child("messages").push().setValue(msg)
        b.editMessage.setText("")
        cancelReply()
    }
    fun migrateOldReactions() {
        val prefs = a.getSharedPreferences("rave_migr", Context.MODE_PRIVATE)
        val flagKey = "reactions_v2_" + a.roomId
        if (prefs.getBoolean(flagKey, false)) return
        Fb.room(a.roomId).child("messages").get()
            .addOnSuccessListener { snap ->
                if (a.isDestroyed || a.isFinishing) return@addOnSuccessListener
                val updates = HashMap<String, Any?>()
                for (msg in snap.children) {
                    val mid = msg.key ?: continue
                    val reactions = msg.child("reactions")
                    if (!reactions.exists()) continue
                    for (r in reactions.children) {
                        val emoji = r.key ?: continue
                        val v = r.value
                        if (v is Map<*, *>) {
                            var n = 0L
                            for (x in v.values) {
                                n += if (x is Number) x.toLong() else 1L
                            }
                            if (n > 0) {
                                updates["messages/$mid/reactions/$emoji"] = n
                            }
                        }
                    }
                }
                if (updates.isEmpty()) {
                    prefs.edit().putBoolean(flagKey, true).apply()
                    return@addOnSuccessListener
                }
                Fb.room(a.roomId).updateChildren(updates)
                    .addOnCompleteListener {
                        prefs.edit().putBoolean(flagKey, true).apply()
                    }
            }
    }
}
