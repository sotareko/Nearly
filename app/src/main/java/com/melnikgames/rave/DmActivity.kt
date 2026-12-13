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
import com.melnikgames.rave.databinding.ActivityDmBinding
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Личные сообщения. Каждое сообщение: объект dm/<uid1>_<uid2>/<ts>_<uid> в S3.
 * Запросов мало: один list на старте, потом list "после последнего" раз в 4-10 сек, только пока экран открыт.
 */
class DmActivity : AppCompatActivity() {
    companion object {
        private const val PAGE = 30
        fun intent(c: Context, uid: String, name: String): Intent =
            Intent(c, DmActivity::class.java).putExtra("uid", uid).putExtra("name", name)
    }

    private class Res(val key: String, val msg: ChatMessage?, val ok: Boolean)

    private lateinit var b: ActivityDmBinding
    private lateinit var adapter: ChatAdapter
    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(6)
    private val known: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val keys = ArrayList<String>()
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
        peer = intent.getStringExtra("uid") ?: ""
        peerName = intent.getStringExtra("name") ?: "Личные сообщения"
        me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: ""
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
        b.txtTitle.text = peerName
        b.btnBack.setOnClickListener { finish() }

        adapter = ChatAdapter(myUid = { me }, onReact = { _, _ -> })
        adapter.onQuoteClick = { id -> jumpTo(id) }
        adapter.onMessageMenu = { m -> showMenu(m) }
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
        b.editMessage.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEND) {
                send()
                true
            } else false
        }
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
            replyToId = j.optString("rId").takeIf { it.isNotEmpty() },
            replyToName = j.optString("rName").takeIf { it.isNotEmpty() },
            replyToText = j.optString("rText").takeIf { it.isNotEmpty() }
        )
    } catch (e: Exception) {
        null
    }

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

    private fun addMsg(m: ChatMessage) {
        known.add(m.id)
        adapter.add(m)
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
                val start = maxOf(0, all.size - PAGE)
                val res = fetch(all.subList(start, all.size))
                val pr = if (res.any { it.msg?.uid == me }) S3.get("dmr/$conv/$peer") else null
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    keys.clear()
                    keys.addAll(all)
                    oldestIdx = start
                    newest = all.lastOrNull()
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
                val res = fetch(fresh)
                val good = ArrayList<Res>()
                for (r in res) {
                    if (!r.ok) break
                    good.add(r)
                }
                val pr = if (lastOutId.isNotEmpty() && lastOutId > peerRead) S3.get("dmr/$conv/$peer") else null
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    for (r in good) {
                        newest = r.key
                        keys.add(r.key)
                        val m = r.msg ?: continue
                        if (adapter.contains(m.id)) continue
                        val stick = m.uid == me || isNearBottom()
                        addMsg(m)
                        lastActivity = System.currentTimeMillis()
                        if (stick) b.recyclerChat.scrollToPosition(adapter.itemCount - 1)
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
        val slice = ArrayList(keys.subList(start, end))
        Thread {
            val res = fetch(slice)
            runOnUiThread {
                loadingOlder = false
                if (destroyed) return@runOnUiThread
                oldestIdx = start
                val older = ArrayList<ChatMessage>()
                for (r in res) r.msg?.let { older.add(it) }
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

    // ---------- ответ / меню / отправка ----------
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

    private fun send() {
        val text = b.editMessage.text.toString().trim().take(1000)
        if (text.isEmpty() || !initialLoaded) return
        val ts = System.currentTimeMillis()
        val id = ts.toString().padStart(13, '0') + "_" + me
        val j = JSONObject().put("uid", me).put("name", myName.take(60)).put("text", text).put("ts", ts)
        val r = replyTarget
        if (r != null) j.put("rId", r.id).put("rName", r.name).put("rText", r.previewText(this))
        b.btnSend.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        b.editMessage.setText("")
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
                    b.editMessage.setText(text)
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
        ui.removeCallbacks(tick)
    }

    override fun onDestroy() {
        destroyed = true
        ui.removeCallbacks(tick)
        pool.shutdown()
        super.onDestroy()
    }
}
