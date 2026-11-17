package com.melnikgames.ravechat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HomeActivity : AppCompatActivity() {
    private val items = ArrayList<ChatItem>()
    private lateinit var adapter: HomeAdapter
    private lateinit var myCode: TextView
    private lateinit var empty: TextView
    private lateinit var etCode: EditText
    private var me = ""
    private var code = ""
    private var ref: DatabaseReference? = null
    private var listener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = Fb.uid()
        if (uid == null || !Fb.signedIn()) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }
        me = uid
        ImageLoader.init(cacheDir)
        setContentView(R.layout.activity_home)
        myCode = findViewById(R.id.myCode)
        empty = findViewById(R.id.empty)
        etCode = findViewById(R.id.etCode)
        val list = findViewById<RecyclerView>(R.id.list)

        code = Fb.prefs(this).getString("code", "") ?: ""
        myCode.text = if (code.isEmpty()) "······" else code
        Fb.ensureProfile(this) { c ->
            if (isFinishing || isDestroyed) return@ensureProfile
            if (c == null) {
                Toast.makeText(this, R.string.err_profile, Toast.LENGTH_LONG).show()
            } else {
                code = c
                myCode.text = c
            }
        }

        adapter = HomeAdapter(items, me, this) { openChat(it.uid, it.name) }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        findViewById<View>(R.id.btnCopy).setOnClickListener {
            if (code.isEmpty()) return@setOnClickListener
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("code", code))
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btnShare).setOnClickListener {
            if (code.isEmpty()) return@setOnClickListener
            val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, getString(R.string.share_text, code))
            startActivity(Intent.createChooser(i, getString(R.string.share)))
        }
        findViewById<View>(R.id.btnOut).setOnClickListener {
            FirebaseAuth.getInstance().signOut()
            Fb.prefs(this).edit().remove("code").apply()
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
        }
        findViewById<View>(R.id.btnOpen).setOnClickListener { openByCode() }
        etCode.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                openByCode()
                true
            } else false
        }
    }

    override fun onStart() {
        super.onStart()
        if (me.isEmpty()) return
        val r = Fb.inbox(me)
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                items.clear()
                for (c in s.children) {
                    val k = c.key ?: continue
                    items.add(
                        ChatItem(
                            k,
                            c.child("name").getValue(String::class.java) ?: "?",
                            c.child("last").getValue(String::class.java) ?: "",
                            (c.child("ts").value as? Number)?.toLong() ?: 0L,
                            c.child("from").getValue(String::class.java) ?: ""
                        )
                    )
                }
                items.sortByDescending { it.ts }
                adapter.notifyDataSetChanged()
                empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            }

            override fun onCancelled(e: DatabaseError) {}
        }
        r.addValueEventListener(l)
        ref = r
        listener = l
    }

    override fun onStop() {
        super.onStop()
        listener?.let { ref?.removeEventListener(it) }
        ref = null
        listener = null
    }

    override fun onResume() {
        super.onResume()
        if (me.isNotEmpty()) adapter.notifyDataSetChanged()
    }

    private fun openChat(peer: String, name: String) {
        startActivity(
            Intent(this, ChatActivity::class.java)
                .putExtra(ChatActivity.EXTRA_PEER, peer)
                .putExtra(ChatActivity.EXTRA_NAME, name)
        )
    }

    private fun openByCode() {
        val c = etCode.text.toString().trim().uppercase(Locale.ROOT)
        if (c.length != 6) {
            Toast.makeText(this, R.string.err_code_bad, Toast.LENGTH_SHORT).show()
            return
        }
        Fb.codes().child(c).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                val peer = s.getValue(String::class.java)
                if (peer.isNullOrEmpty()) {
                    Toast.makeText(this@HomeActivity, R.string.err_code_not_found, Toast.LENGTH_SHORT).show()
                    return
                }
                if (peer == me) {
                    Toast.makeText(this@HomeActivity, R.string.err_code_mine, Toast.LENGTH_SHORT).show()
                    return
                }
                Fb.users().child(peer).child("name").addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(n: DataSnapshot) {
                        if (isFinishing || isDestroyed) return
                        etCode.setText("")
                        openChat(peer, n.getValue(String::class.java) ?: "?")
                    }

                    override fun onCancelled(e: DatabaseError) {
                        Toast.makeText(this@HomeActivity, R.string.err_network, Toast.LENGTH_SHORT).show()
                    }
                })
            }

            override fun onCancelled(e: DatabaseError) {
                Toast.makeText(this@HomeActivity, R.string.err_network, Toast.LENGTH_SHORT).show()
            }
        })
    }
}

class HomeAdapter(
    private val items: List<ChatItem>,
    private val me: String,
    private val ctx: Context,
    private val onClick: (ChatItem) -> Unit
) : RecyclerView.Adapter<HomeAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: TextView = v.findViewById(R.id.avatar)
        val name: TextView = v.findViewById(R.id.name)
        val last: TextView = v.findViewById(R.id.last)
        val time: TextView = v.findViewById(R.id.time)
        val dot: View = v.findViewById(R.id.dot)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int) =
        VH(LayoutInflater.from(p.context).inflate(R.layout.item_chat, p, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val it = items[pos]
        h.avatar.text = it.name.trim().take(1).uppercase(Locale.ROOT)
        h.name.text = it.name
        h.last.text = if (it.from == me) "Вы: " + it.last else it.last
        h.time.text = fmt(it.ts)
        h.dot.visibility = if (it.from != me && it.from.isNotEmpty() && it.ts > Fb.seen(ctx, it.uid)) View.VISIBLE else View.INVISIBLE
        h.itemView.setOnClickListener { _ -> onClick(it) }
    }

    private fun fmt(ts: Long): String {
        if (ts <= 0L) return ""
        val a = Calendar.getInstance().apply { timeInMillis = ts }
        val b = Calendar.getInstance()
        val same = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        return SimpleDateFormat(if (same) "HH:mm" else "dd.MM", Locale.getDefault()).format(Date(ts))
    }
}
