package com.melnikgames.rave
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
object Invites {
    private const val MAX_AGE_MS = 30 * 60 * 1000L
    private val TEXT = 0xFFECEAE4.toInt()
    private val DIM = 0xFF959AA1.toInt()
    private val ACCENT = 0xFF4CC2A1.toInt()
    private val LINE = 0xFF272C31.toInt()
    private fun toast(a: Activity, msg: String) {
        Toast.makeText(a, msg, Toast.LENGTH_SHORT).show()
    }
    private fun selectable(a: Activity): Int {
        val tv = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        return tv.resourceId
    }
    fun pick(a: Activity, store: Store, roomId: String, video: VideoInfo, myUid: String) {
        val list = store.partners()
            .filter { it.uid != myUid }
            .sortedByDescending { it.last }
        val title = a.getString(R.string.invite_title)
        if (list.isEmpty()) {
            NearlyDialog.show(
                a, title, a.getString(R.string.invite_empty), null,
                listOf(NearlyDialog.Action("Понятно"))
            )
            return
        }
        val d = a.resources.displayMetrics.density
        val rippleRes = selectable(a)
        val container = LinearLayout(a)
        container.orientation = LinearLayout.VERTICAL
        var dlg: android.app.Dialog? = null
        for ((i, partner) in list.withIndex()) {
            val row = LinearLayout(a)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.minimumHeight = (60 * d).toInt()
            if (rippleRes != 0) row.setBackgroundResource(rippleRes)
            row.isClickable = true
            row.isFocusable = true
            val img = ImageView(a)
            img.scaleType = ImageView.ScaleType.CENTER_CROP
            img.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            Avatars.bind(img, partner.uid, partner.name)
            row.addView(img, LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))
            val name = TextView(a)
            name.text = partner.name
            name.setTextColor(TEXT)
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            name.maxLines = 1
            name.ellipsize = android.text.TextUtils.TruncateAt.END
            val nlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            nlp.marginStart = (14 * d).toInt()
            row.addView(name, nlp)
            val go = TextView(a)
            go.text = "Позвать"
            go.setTextColor(ACCENT)
            go.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            go.setTypeface(go.typeface, Typeface.BOLD)
            val glp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            glp.marginStart = (12 * d).toInt()
            row.addView(go, glp)
            row.setOnClickListener {
                dlg?.dismiss()
                send(a, store, roomId, video, partner)
            }
            container.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            if (i < list.size - 1) {
                val line = View(a)
                line.setBackgroundColor(LINE)
                val llp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                llp.marginStart = (54 * d).toInt()
                container.addView(line, llp)
            }
        }
        val maxH = (a.resources.displayMetrics.heightPixels * 0.45f).toInt()
        val scroll = object : ScrollView(a) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(
                    widthMeasureSpec,
                    View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
                )
            }
        }
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scroll.addView(container)
        dlg = NearlyDialog.show(
            a, title, "Кого позвать смотреть вместе", scroll,
            listOf(NearlyDialog.Action(a.getString(R.string.back)))
        )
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
            val dlg = NearlyDialog.show(
                a,
                a.getString(R.string.invite_received_title),
                a.getString(R.string.invite_received_fmt, who, inv.videoName),
                null,
                listOf(
                    NearlyDialog.Action(a.getString(R.string.invite_decline)) {
                        showing = false
                        remove(inv.id)
                        next()
                    },
                    NearlyDialog.Action(a.getString(R.string.invite_go)) {
                        showing = false
                        remove(inv.id)
                        go(a, inv)
                    }
                )
            )
            dlg.setCancelable(false)
            dlg.setCanceledOnTouchOutside(false)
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


