package com.melnikgames.rave
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.widget.TextView
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.ImageView
import android.view.LayoutInflater
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
object Invites {
    private const val MAX_AGE_MS = 30 * 60 * 1000L
    private fun toast(a: Activity, msg: String) {
        Toast.makeText(a, msg, Toast.LENGTH_SHORT).show()
    }
    fun pick(a: Activity, store: Store, roomId: String, video: VideoInfo, myUid: String) {
        val list = store.partners()
            .filter { it.uid != myUid }
            .sortedByDescending { it.last }
        val builder = MaterialAlertDialogBuilder(a).setTitle(R.string.invite_title)
        if (list.isEmpty()) {
            builder.setMessage(R.string.invite_empty)
                .setPositiveButton(android.R.string.ok, null)
            builder.show()
            return
        }
        val container = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * a.resources.displayMetrics.density).toInt(); setPadding(pad, pad / 2, pad, pad / 2)
        }
        val inflater = LayoutInflater.from(a)
        var dialog: androidx.appcompat.app.AlertDialog? = null
        for (partner in list) {
            val itemView = inflater.inflate(R.layout.item_partner_invite, container, false)
            val img = itemView.findViewById<ImageView>(R.id.imgAvatar)
            val txt = itemView.findViewById<TextView>(R.id.txtLabel)
            Avatars.bind(img, partner.uid, partner.name)
            txt.text = a.getString(R.string.invite_partner_fmt, partner.name)
            itemView.setOnClickListener {
                dialog?.dismiss()
                send(a, store, roomId, video, partner)
            }
            container.addView(itemView)
        }
        val maxH = (a.resources.displayMetrics.heightPixels * 0.5f).toInt()
        val scrollView = object : ScrollView(a) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(
                    widthMeasureSpec,
                    android.view.View.MeasureSpec.makeMeasureSpec(maxH, android.view.View.MeasureSpec.AT_MOST)
                )
            }
        }
        scrollView.isVerticalScrollBarEnabled = true
        scrollView.overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scrollView.addView(container)
        dialog = builder
            .setView(scrollView)
            .setNegativeButton(R.string.back, null)
            .create()
        dialog.show()
    }
    private fun send(a: Activity, store: Store, roomId: String, video: VideoInfo, target: Partner) {
        Fb.withUid({ uid ->
            val ref = Fb.invitations(target.uid)
            val id = ref.push().key
            if (id == null) {
                toast(a, a.getString(R.string.invite_failed))
                return@withUid
            }
            val map = hashMapOf<String, Any>(
                "roomId" to roomId,
                "videoName" to video.name.take(250),
                "videoHash" to video.hash,
                "durationMs" to video.durationMs,
                "fromUid" to uid,
                "fromName" to store.userName.take(60),
                "ts" to ServerValue.TIMESTAMP,
                "status" to "pending"
            )
            ref.child(id).setValue(map)
                .addOnSuccessListener {
                    toast(a, a.getString(R.string.invite_sent_fmt, target.name))
                }
                .addOnFailureListener {
                    toast(a, a.getString(R.string.invite_failed))
                }
        }, { msg -> toast(a, msg) })
    }
    class Invite(
        val id: String,
        val roomId: String,
        val videoName: String,
        val videoHash: String,
        val durationMs: Long,
        val fromName: String
    )
    class Watcher {
        private var active = false
        private var act: Activity? = null
        private var ref: DatabaseReference? = null
        private var listener: ChildEventListener? = null
        private var myUid = ""
        private val queue = java.util.ArrayDeque<Invite>()
        private val shown = HashSet<String>()
        private var showing = false
        fun start(a: Activity) {
            stop()
            active = true
            act = a
            Fb.withUid({ uid ->
                if (!active) return@withUid
                myUid = uid
                val r = Fb.invitations(uid)
                val l = object : ChildEventListener {
                    override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                        handle(snapshot)
                    }
                    override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
                    override fun onChildRemoved(snapshot: DataSnapshot) {}
                    override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
                    override fun onCancelled(error: DatabaseError) {}
                }
                r.addChildEventListener(l)
                ref = r
                listener = l
            }, { })
        }
        fun stop() {
            active = false
            val l = listener
            if (l != null) ref?.removeEventListener(l)
            listener = null
            ref = null
            queue.clear()
            showing = false
            act = null
        }
        private fun handle(s: DataSnapshot) {
            val id = s.key ?: return
            val roomId = s.str("roomId")
            val ts = s.lng("ts")
            val stale = ts > 0 && System.currentTimeMillis() - ts > MAX_AGE_MS
            if (!Fb.isValidCode(roomId) || s.str("fromUid") == myUid || stale) {
                remove(id)
                return
            }
            if (!shown.add(id)) return
            if (queue.size >= 5) {
                remove(id)
                return
            }
            queue.add(
                Invite(
                    id, roomId,
                    s.str("videoName").take(250), s.str("videoHash").take(64),
                    s.lng("durationMs"), s.str("fromName").take(60)
                )
            )
            next()
        }
        private fun next() {
            val a = act ?: return
            if (showing || a.isFinishing || a.isDestroyed) return
            val inv = queue.poll() ?: return
            showing = true
            val who = if (inv.fromName.isNotEmpty()) inv.fromName else "Гость"
            MaterialAlertDialogBuilder(a)
                .setTitle(R.string.invite_received_title)
                .setMessage(a.getString(R.string.invite_received_fmt, who, inv.videoName))
                .setCancelable(false)
                .setPositiveButton(R.string.invite_go) { _, _ ->
                    showing = false
                    remove(inv.id)
                    go(a, inv)
                }
                .setNegativeButton(R.string.invite_decline) { _, _ ->
                    showing = false
                    remove(inv.id)
                    next()
                }
                .show()
        }
        private fun remove(id: String) {
            if (myUid.isEmpty()) return
            Fb.invitations(myUid).child(id).removeValue()
        }
        private fun go(a: Activity, inv: Invite) {
            a.openScreen(
                Intent(a, JoinActivity::class.java).setData(Uri.parse(Util.roomLink(inv.roomId))),
                R.anim.rave_fade_in,
                R.anim.rave_fade_out
            )
        }
    }
}
