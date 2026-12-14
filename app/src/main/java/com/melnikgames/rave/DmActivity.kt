package com.melnikgames.rave

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.melnikgames.rave.databinding.ActivityDmBinding
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Личные сообщения. Всё лежит в S3 под префиксом dm/<uid1>_<uid2>/:
 *  - сообщение: <ts>_<uid>  (JSON: текст, стикер-ссылка или фото base64)
 *  - реакция:   <ts>_r/<id сообщения>/<uid>/<эмодзи>  (пустой объект, вся информация в ключе)
 * Один list приносит и сообщения, и реакции.
 */
class DmActivity : AppCompatActivity() {
    companion object {
        private const val PAGE = 30
        private const val REQ_PHOTO = 7101
        fun intent(c: Context, uid: String, name: String): Intent =
            Intent(c, DmActivity::class.java).putExtra("uid", uid).putExtra("name", name)
    }

    private class Res(val key: String, val msg: ChatMessage?, val ok: Boolean)

    private lateinit var b: ActivityDmBinding
    private lateinit var adapter: ChatAdapter
    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(6)
    private val known: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val msgKeys = ArrayList<String>()
    private val reacts = HashMap<String, HashMap<String, Long>>()
    private val seenReact = HashSet<String>()
    private var oldestIdx = 0
    private var newest: String? = null
    private var busy = false
    private var loadingOlder = false
    private var initialLoaded = false
    private var started = false
    private var destroyed = false
    private var replyTarget: ChatMessage? = null
    private var lastActivity = 0L
    private var lastInId = ""
    private var lastReadSent = ""
    @Volatile private var lastOutId = ""
    @Volatile private var peerRead = ""
    private var me = ""
    private var myName = ""
    private var peer = ""
    private var peerName = ""
    private var prefix = ""
    private var conv = ""

    private val tick = object : Runnable {
        override fun run() {
            if (destroyed) return
            if (!initialLoaded) loadInitial() else poll()
            val fast = System.currentTimeMillis() - lastActivity < 60000L
            ui.postDelayed(this, if (fast) 4000L else 10000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SelectionMenu.attach(this)
        peer = intent.getStringExtra("uid") ?: ""
        peerName = intent.getStringExtra("name") ?: "Личные сообщения"
        me = FirebaseAuth.getInstance().currentUser?.uid ?: ""
        if (peer.isEmpty() || me.isEmpty() || peer == me) {
            Toast.makeText(this, "Нужно войти в аккаунт", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        myName = Store(this).userName
        conv = listOf(me, peer).sorted().joinToString("_")
        prefix = "dm/$conv/"
        DmRecents.add(this, peer, peerName)
        lastActivity = System.currentTimeMillis()

        b = ActivityDmBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.setBackgroundColor(NearlyDialog.BG_COLOR)
        b.btnBack.setOnClickListener { finish() }
        setupHeader()

        adapter = ChatAdapter(myUid = { me }, onReact = { id, e -> react(id, e) })
        adapter.onQuoteClick = { id -> jumpTo(id) }
        adapter.onMessageMenu = { m -> showMenu(m) }
        adapter.onAvatar = { openProfile() }
        b.recyclerChat.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        b.recyclerChat.adapter = adapter
        ItemTouchHelper(
            ReplySwipeCallback(
                this,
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

            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) markRead()
            }
        })
        b.btnReplyClose.setOnClickListener { cancelReply() }
        b.btnSend.setOnClickListener { send() }
        b.btnPhoto.setOnClickListener { pickPhoto() }
        b.btnSticker.setOnClickListener { DmStickers.show(this, me) { url -> sendSticker(url) } }
        b.editMessage.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEND) {
                send()
                true
            } else false
        }
    }

    // ---------- шапка: баннер и аватарка собеседника ----------
    private fun setupHeader() {
        b.txtTitle.text = peerName
        b.imgAvatar.setImageDrawable(Avatars.initials(this, peerName, peer))
        b.header.setOnClickListener { openProfile() }
        Profiles.get(peer) { prof ->
            if (destroyed || isDestroyed) return@get
            if (prof.name.isNotEmpty()) {
                peerName = prof.name
                AdminCrown.set(b.txtTitle, prof.name, peer)
                DmRecents.add(this, peer, prof.name)
            }
            if (prof.avatar != null) {
                b.imgAvatar.setImageDrawable(Avatars.circle(this, prof.avatar))
            } else {
                b.imgAvatar.setImageDrawable(Avatars.initials(this, peerName, peer))
            }
            if (prof.banner != null) b.imgBanner.setImageBitmap(prof.banner)
        }
    }

    private fun openProfile() {
        startActivity(Intent(this, ProfileActivity::class.java).putExtra(ProfileActivity.EXTRA_UID, peer))
    }

    // ---------- разбор / загрузка ----------
    private fun parse(id: String, text: String): ChatMessage? = try {
        val j = JSONObject(text)
        ChatMessage(
            id = id,
            uid = j.optString("uid"),
            name = j.optString("name"),
            text = j.optString("text"),
            ts = j.optLong("ts"),
            photoBase64 = j.optString("photo").takeIf { it.isNotEmpty() },
            stickerUrl = j.optString("stickerUrl").takeIf { it.isNotEmpty() },
            replyToId = j.optString("rId").takeIf { it.isNotEmpty() },
            replyToName = j.optString("rName").takeIf { it.isNotEmpty() },
            replyToText = j.optString("rText").takeIf { it.isNotEmpty() }
        )
    } catch (e: Exception) {
        null
    }

    private fun isMsgKey(k: String) = !k.removePrefix(prefix).contains('/')

    private fun fetch(list: List<String>): List<Res> {
        val tasks = list.map { k ->
            Callable<Res> {
                val id = k.substringAfterLast('/')
                if (known.contains(id)) {
                    Res(k, null, true)
                } else {
                    val t = S3.get(k)
                    if (t == null) Res(k, null, false) else Res(k, parse(id, t), true)
                }
            }
        }
        return pool.invokeAll(tasks).map { it.get() }
    }

    /** Учесть ключ реакции. Возвращает id сообщения, если счётчик изменился. */
    private fun addReaction(k: String): String? {
        if (!seenReact.add(k)) return null
        val p = k.removePrefix(prefix).split("/", limit = 4)
        if (p.size < 4 || p[1].isEmpty() || p[3].isEmpty()) return null
        val m = reacts.getOrPut(p[1]) { HashMap() }
        m[p[3]] = (m[p[3]] ?: 0L) + 1L
        return p[1]
    }

    private fun withReactions(m: ChatMessage): ChatMessage {
        val r = reacts[m.id] ?: return m
        return m.copy(reactions = HashMap(r))
    }

    private fun addMsg(m: ChatMessage) {
        known.add(m.id)
        adapter.add(withReactions(m))
        if (m.uid == me) {
            if (m.id > lastOutId) lastOutId = m.id
        } else if (m.id > lastInId) {
            lastInId = m.id
        }
    }

    private fun loadInitial() {
        if (busy) return
        busy = true
        Thread {
            try {
                val all = S3.list(prefix, null)
                if (all == null) {
                    runOnUiThread { if (!destroyed) Toast.makeText(this, "Нет связи с хранилищем", Toast.LENGTH_SHORT).show() }
                    return@Thread
                }
                val mk = all.filter { isMsgKey(it) }
                val start = maxOf(0, mk.size - PAGE)
                val res = fetch(mk.subList(start, mk.size))
                val pr = if (res.any { it.msg?.uid == me }) S3.get("dmr/$conv/$peer") else null
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    msgKeys.clear()
                    msgKeys.addAll(mk)
                    oldestIdx = start
                    newest = all.lastOrNull()
                    for (k in all) if (!isMsgKey(k)) addReaction(k)
                    for (r in res) r.msg?.let { addMsg(it) }
                    initialLoaded = true
                    if (pr != null) {
                        peerRead = pr
                        adapter.setReadUpTo(pr)
                    }
                    b.recyclerChat.scrollToPosition(adapter.itemCount - 1)
                    markRead()
                }
            } finally {
                busy = false
            }
        }.start()
    }

    private fun poll() {
        if (busy) return
        busy = true
        val after = newest
        Thread {
            try {
                val fresh = S3.list(prefix, after) ?: return@Thread
                val byKey = fetch(fresh.filter { isMsgKey(it) }).associateBy { it.key }
                val good = ArrayList<String>()
                for (k in fresh) {
                    val r = byKey[k]
                    if (r != null && !r.ok) break
                    good.add(k)
                }
                val pr = if (lastOutId.isNotEmpty() && lastOutId > peerRead) S3.get("dmr/$conv/$peer") else null
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    for (k in good) {
                        newest = k
                        if (isMsgKey(k)) {
                            msgKeys.add(k)
                            val m = byKey[k]?.msg ?: continue
                            if (adapter.contains(m.id)) continue
                            val stick = m.uid == me || isNearBottom()
                            addMsg(m)
                            lastActivity = System.currentTimeMillis()
                            if (stick) b.recyclerChat.scrollToPosition(adapter.itemCount - 1)
                        } else {
                            val id = addReaction(k) ?: continue
                            reacts[id]?.let { adapter.updateReactions(id, HashMap(it)) }
                            lastActivity = System.currentTimeMillis()
                        }
                    }
                    if (pr != null && pr > peerRead) {
                        peerRead = pr
                        adapter.setReadUpTo(pr)
                    }
                    if (good.isNotEmpty()) b.recyclerChat.post { markRead() }
                }
            } finally {
                busy = false
            }
        }.start()
    }

    private fun loadOlder() {
        if (loadingOlder || oldestIdx <= 0 || !initialLoaded) return
        loadingOlder = true
        val end = oldestIdx
        val start = maxOf(0, end - PAGE)
        val slice = ArrayList(msgKeys.subList(start, end))
        Thread {
            val res = fetch(slice)
            runOnUiThread {
                loadingOlder = false
                if (destroyed) return@runOnUiThread
                oldestIdx = start
                val older = ArrayList<ChatMessage>()
                for (r in res) r.msg?.let { older.add(withReactions(it)) }
                if (older.isEmpty()) return@runOnUiThread
                for (m in older) known.add(m.id)
                val lm = b.recyclerChat.layoutManager as LinearLayoutManager
                val first = lm.findFirstVisibleItemPosition()
                val top = lm.findViewByPosition(first)?.top ?: 0
                val added = adapter.prepend(older)
                if (first >= 0 && added > 0) lm.scrollToPositionWithOffset(first + added, top)
            }
        }.start()
    }

    private fun isNearBottom(): Boolean {
        val lm = b.recyclerChat.layoutManager as? LinearLayoutManager ?: return true
        return lm.findLastVisibleItemPosition() >= adapter.itemCount - 2
    }

    private fun jumpTo(id: String) {
        val i = adapter.indexOf(id)
        if (i < 0) return
        val lm = b.recyclerChat.layoutManager as LinearLayoutManager
        lm.scrollToPositionWithOffset(i, b.recyclerChat.height / 3)
        b.recyclerChat.post { adapter.flash(id) }
    }

    /** Отметка «прочитано»: один маленький объект, только когда пришло что-то новое от собеседника. */
    private fun markRead() {
        if (!started || !initialLoaded || lastInId.isEmpty() || lastInId <= lastReadSent) return
        if (!isNearBottom()) return
        val id = adapter.lastMessageId() ?: return
        lastReadSent = lastInId
        Thread { S3.put("dmr/$conv/$me", id) }.start()
    }

    // ---------- ответ / меню ----------
    private fun startReply(m: ChatMessage) {
        replyTarget = m
        b.txtReplyBarName.text = m.name
        b.txtReplyBarText.text = m.previewText(this)
        b.replyBar.visibility = View.VISIBLE
        b.editMessage.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(b.editMessage, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun cancelReply() {
        replyTarget = null
        b.replyBar.visibility = View.GONE
    }

    private fun showMenu(m: ChatMessage) {
        if (m.id.isEmpty() || m.system || isFinishing || isDestroyed) return
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(Pair("Ответить", { startReply(m) }))
        if (m.text.isNotEmpty()) items.add(Pair("Скопировать текст", {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Nearly", m.text))
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
        }))
        NearlyDialog.list(this, "Сообщение", m.previewText(this), items)
    }

    // ---------- отправка ----------
    private fun newId(): Pair<String, Long> {
        val ts = System.currentTimeMillis()
        return Pair(ts.toString().padStart(13, '0') + "_" + me, ts)
    }

    private fun sendJson(fill: (JSONObject) -> Unit, restore: String?) {
        val (id, ts) = newId()
        val j = JSONObject().put("uid", me).put("name", myName.take(60)).put("text", "").put("ts", ts)
        fill(j)
        val r = replyTarget
        if (r != null) j.put("rId", r.id).put("rName", r.name).put("rText", r.previewText(this))
        b.btnSend.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        cancelReply()
        val body = j.toString()
        // мгновенно у себя
        val shown = parse(id, body)
        if (shown != null && !adapter.contains(id)) {
            addMsg(shown)
            lastActivity = System.currentTimeMillis()
            b.recyclerChat.scrollToPosition(adapter.itemCount - 1)
        }
        // в хранилище уходит в фоне, с повторами при сбое сети
        Thread {
            var ok = false
            var n = 0
            while (!ok && n < 4) {
                ok = S3.put(prefix + id, body)
                if (ok) DmNotice.send(me, peer, myName, j)
                if (!ok) {
                    n++
                    try { Thread.sleep(1500L * n) } catch (e: InterruptedException) { break }
                }
            }
            if (!ok) runOnUiThread {
                if (destroyed) return@runOnUiThread
                Toast.makeText(this, "Не доставлено: нет связи", Toast.LENGTH_LONG).show()
                if (restore != null && b.editMessage.text.isNullOrEmpty()) b.editMessage.setText(restore)
            }
        }.start()
    }

    private fun sendJsonOld(fill: (JSONObject) -> Unit, restore: String?) {
        val (id, ts) = newId()
        val j = JSONObject().put("uid", me).put("name", myName.take(60)).put("text", "").put("ts", ts)
        fill(j)
        val r = replyTarget
        if (r != null) j.put("rId", r.id).put("rName", r.name).put("rText", r.previewText(this))
        b.btnSend.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        cancelReply()
        Thread {
            val ok = S3.put(prefix + id, j.toString())
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                if (ok) {
                    lastActivity = System.currentTimeMillis()
                    val m = parse(id, j.toString())
                    if (m != null && !adapter.contains(id)) {
                        addMsg(m)
                        b.recyclerChat.scrollToPosition(adapter.itemCount - 1)
                    }
                } else {
                    Toast.makeText(this, "Не отправилось", Toast.LENGTH_SHORT).show()
                    if (restore != null) b.editMessage.setText(restore)
                }
            }
        }.start()
    }

    private fun send() {
        val text = b.editMessage.text.toString().trim().take(1000)
        if (text.isEmpty() || !initialLoaded) return
        b.editMessage.setText("")
        sendJson({ it.put("text", text) }, text)
    }

    private fun sendSticker(url: String) {
        if (!initialLoaded) return
        sendJson({ it.put("stickerUrl", url) }, null)
    }

    private fun pickPhoto() {
        try {
            Photos.pick(this, REQ_PHOTO, getString(R.string.photo_pick_title))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.photo_failed), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Toast.makeText(this, getString(R.string.photo_processing), Toast.LENGTH_SHORT).show()
        Photos.encodeAsync(this, uri) { base64 ->
            if (destroyed || isFinishing) return@encodeAsync
            if (base64 == null || base64.isEmpty() || !initialLoaded) {
                Toast.makeText(this, getString(R.string.photo_failed), Toast.LENGTH_SHORT).show()
            } else {
                sendJson({ it.put("photo", base64) }, null)
            }
        }
    }

    // ---------- реакции ----------
    private fun react(msgId: String, emoji: String) {
        val e = emoji.replace("/", "")
        if (msgId.isEmpty() || e.isEmpty() || !initialLoaded) return
        val ts = System.currentTimeMillis().toString().padStart(13, '0')
        val key = prefix + ts + "_r/" + msgId + "/" + me + "/" + e
        // мгновенно у себя
        val rid = addReaction(key)
        if (rid != null) reacts[rid]?.let { adapter.updateReactions(rid, HashMap(it)) }
        lastActivity = System.currentTimeMillis()
        // в хранилище в фоне; если совсем не ушло, откатываем
        Thread {
            var ok = false
            var n = 0
            while (!ok && n < 4) {
                ok = S3.put(key, "1")
                if (ok) DmNotice.react(me, peer, myName, e)
                if (!ok) {
                    n++
                    try { Thread.sleep(1500L * n) } catch (ex: InterruptedException) { break }
                }
            }
            if (!ok) runOnUiThread {
                if (destroyed) return@runOnUiThread
                seenReact.remove(key)
                reacts[msgId]?.let { m ->
                    val c = (m[e] ?: 0L) - 1L
                    if (c <= 0L) m.remove(e) else m[e] = c
                    adapter.updateReactions(msgId, HashMap(m))
                }
                Toast.makeText(this, "Реакция не отправилась", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun reactOld(msgId: String, emoji: String) {
        val e = emoji.replace("/", "")
        if (msgId.isEmpty() || e.isEmpty() || !initialLoaded) return
        val ts = System.currentTimeMillis().toString().padStart(13, '0')
        val key = prefix + ts + "_r/" + msgId + "/" + me + "/" + e
        Thread {
            val ok = S3.put(key, "1")
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                if (ok) {
                    lastActivity = System.currentTimeMillis()
                    val id = addReaction(key)
                    if (id != null) reacts[id]?.let { adapter.updateReactions(id, HashMap(it)) }
                } else {
                    Toast.makeText(this, "Не отправилось", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        started = true
        lastActivity = System.currentTimeMillis()
        ui.removeCallbacks(tick)
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        started = false
        DmNotice.readPeer(this, peer)
        ui.removeCallbacks(tick)
    }

    override fun onDestroy() {
        destroyed = true
        ui.removeCallbacks(tick)
        pool.shutdown()
        super.onDestroy()
    }
}
