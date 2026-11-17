package com.melnikgames.ravechat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_PEER = "peer"
        const val EXTRA_NAME = "name"
        private const val REQ_PHOTO = 4001
        private const val BIG_BYTES = 380 * 1024
        private const val SMALL_BYTES = 110 * 1024
    }

    private val list = ArrayList<Msg>()
    private lateinit var adapter: MsgAdapter
    private lateinit var rv: RecyclerView
    private lateinit var et: EditText
    private lateinit var busy: View
    private var me = ""
    private var peer = ""
    private var peerName = ""
    private var chatId = ""
    private var query: Query? = null
    private var listener: ChildEventListener? = null
    private var resumed = false
    private var maxTs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = Fb.uid()
        peer = intent.getStringExtra(EXTRA_PEER) ?: ""
        peerName = intent.getStringExtra(EXTRA_NAME) ?: "?"
        if (uid == null || peer.isEmpty() || uid == peer) {
            finish()
            return
        }
        me = uid
        chatId = Fb.chatId(me, peer)
        ImageLoader.init(cacheDir)
        setContentView(R.layout.activity_chat)
        findViewById<TextView>(R.id.title).text = peerName
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        busy = findViewById(R.id.busy)
        et = findViewById(R.id.etMsg)
        rv = findViewById(R.id.list)

        adapter = MsgAdapter(list, me) { m ->
            startActivity(
                Intent(this, PhotoViewerActivity::class.java)
                    .putExtra("url", m.photoUrl)
                    .putExtra("b64", m.photoB64)
            )
        }
        val lm = LinearLayoutManager(this)
        lm.stackFromEnd = true
        rv.layoutManager = lm
        rv.adapter = adapter

        findViewById<View>(R.id.btnSend).setOnClickListener { sendText() }
        findViewById<View>(R.id.btnPhoto).setOnClickListener {
            Photos.pick(this, REQ_PHOTO, getString(R.string.photo_pick_title))
        }
    }

    override fun onStart() {
        super.onStart()
        if (me.isEmpty() || listener != null) return
        val q = Fb.messages(chatId).limitToLast(300)
        val l = object : ChildEventListener {
            override fun onChildAdded(s: DataSnapshot, prev: String?) {
                val m = parse(s) ?: return
                if (list.any { it.id == m.id }) return
                list.add(m)
                adapter.notifyItemInserted(list.size - 1)
                onNew(m)
            }

            override fun onChildChanged(s: DataSnapshot, prev: String?) {
                val m = parse(s) ?: return
                val i = list.indexOfFirst { it.id == m.id }
                if (i >= 0) {
                    list[i] = m
                    adapter.notifyItemChanged(i)
                    if (m.ts > maxTs) maxTs = m.ts
                }
            }

            override fun onChildRemoved(s: DataSnapshot) {}
            override fun onChildMoved(s: DataSnapshot, prev: String?) {}
            override fun onCancelled(e: DatabaseError) {}
        }
        q.addChildEventListener(l)
        query = q
        listener = l
    }

    override fun onStop() {
        super.onStop()
        listener?.let { query?.removeEventListener(it) }
        query = null
        listener = null
        list.clear()
        adapter.notifyDataSetChanged()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (me.isNotEmpty()) Fb.markSeen(this, peer, maxTs)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
    }

    private fun parse(s: DataSnapshot): Msg? {
        val id = s.key ?: return null
        val uid = s.child("uid").getValue(String::class.java) ?: return null
        return Msg(
            id,
            uid,
            s.child("text").getValue(String::class.java) ?: "",
            (s.child("ts").value as? Number)?.toLong() ?: System.currentTimeMillis(),
            s.child("photoUrl").getValue(String::class.java)?.takeIf { it.isNotEmpty() },
            s.child("photoBase64").getValue(String::class.java)?.takeIf { it.isNotEmpty() }
        )
    }

    private fun onNew(m: Msg) {
        if (m.ts > maxTs) maxTs = m.ts
        val lm = rv.layoutManager as LinearLayoutManager
        val nearEnd = lm.findLastVisibleItemPosition() >= list.size - 3
        if (m.uid == me || nearEnd) rv.scrollToPosition(list.size - 1)
        if (resumed) Fb.markSeen(this, peer, maxTs)
    }

    private fun sendText() {
        val t = et.text.toString().trim()
        if (t.isEmpty()) return
        et.setText("")
        push(hashMapOf<String, Any>("text" to t), t)
    }

    private fun push(extra: HashMap<String, Any>, preview: String) {
        val msg = HashMap<String, Any>(extra)
        msg["uid"] = me
        msg["ts"] = ServerValue.TIMESTAMP
        Fb.messages(chatId).push().setValue(msg).addOnFailureListener {
            Toast.makeText(applicationContext, R.string.send_failed, Toast.LENGTH_SHORT).show()
        }
        val last = preview.take(80)
        Fb.inbox(me).child(peer).setValue(
            hashMapOf<String, Any>("name" to peerName, "last" to last, "ts" to ServerValue.TIMESTAMP, "from" to me)
        )
        Fb.inbox(peer).child(me).setValue(
            hashMapOf<String, Any>("name" to Fb.displayName(), "last" to last, "ts" to ServerValue.TIMESTAMP, "from" to me)
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        sendPhoto(uri)
    }

    private fun setBusy(v: Boolean) {
        busy.visibility = if (v) View.VISIBLE else View.GONE
    }

    /** Сначала загрузка в облако (ссылка в сообщении); если не вышло — маленькое фото прямо в базу. */
    private fun sendPhoto(uri: Uri) {
        val app = applicationContext
        setBusy(true)
        Toast.makeText(app, R.string.photo_processing, Toast.LENGTH_SHORT).show()
        Thread {
            val big = Photos.encode(app, uri, BIG_BYTES)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (big == null) {
                    setBusy(false)
                    Toast.makeText(app, R.string.photo_failed, Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                Uploader.upload(big) { url, _ ->
                    if (isFinishing || isDestroyed) return@upload
                    if (url != null) {
                        setBusy(false)
                        push(hashMapOf<String, Any>("photoUrl" to url), getString(R.string.photo_label))
                    } else {
                        sendPhotoInline(uri)
                    }
                }
            }
        }.start()
    }

    private fun sendPhotoInline(uri: Uri) {
        val app = applicationContext
        Thread {
            val small = Photos.encode(app, uri, SMALL_BYTES)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBusy(false)
                if (small == null) {
                    Toast.makeText(app, R.string.photo_failed, Toast.LENGTH_SHORT).show()
                } else {
                    val b64 = Base64.encodeToString(small, Base64.NO_WRAP)
                    push(hashMapOf<String, Any>("photoBase64" to b64), getString(R.string.photo_label))
                }
            }
        }.start()
    }
}

class MsgAdapter(
    private val list: List<Msg>,
    private val me: String,
    private val onPhoto: (Msg) -> Unit
) : RecyclerView.Adapter<MsgAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val photo: ImageView = v.findViewById(R.id.msgPhoto)
        val text: TextView = v.findViewById(R.id.msgText)
        val time: TextView = v.findViewById(R.id.msgTime)
    }

    private val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    override fun getItemViewType(position: Int) = if (list[position].uid == me) 1 else 0

    override fun onCreateViewHolder(p: ViewGroup, type: Int): VH {
        val res = if (type == 1) R.layout.item_msg_out else R.layout.item_msg_in
        return VH(LayoutInflater.from(p.context).inflate(res, p, false))
    }

    override fun getItemCount() = list.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val m = list[pos]
        if (m.hasPhoto) {
            h.photo.visibility = View.VISIBLE
            ImageLoader.load(h.photo, m.photoUrl, m.photoB64, 800)
            h.photo.setOnClickListener { onPhoto(m) }
        } else {
            h.photo.visibility = View.GONE
            h.photo.tag = null
            h.photo.setImageDrawable(null)
            h.photo.setOnClickListener(null)
        }
        if (m.text.isEmpty()) {
            h.text.visibility = View.GONE
        } else {
            h.text.visibility = View.VISIBLE
            h.text.text = m.text
        }
        h.time.text = fmt.format(Date(m.ts))
    }
}
