package com.melnikgames.rave

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** Кнопка микрофона в верхней панели комнаты и полоса с участниками голоса под ней. */
internal class WatchVoice(private val a: WatchActivity) {
    private class Chip(
        val root: LinearLayout,
        val ring: GradientDrawable,
        val avatar: ImageView,
        val letter: TextView,
        val name: TextView
    ) {
        var baseName = ""
        var state = -1
    }

    private val green = 0xFF4ADE80.toInt()
    private val purple = 0xFF8B5CF6.toInt()
    private val lilac = 0xFFC4B5FD.toInt()
    private val pink = 0xFFEC4899.toInt()
    private val dim = 0x55FFFFFF

    private var density = 1f
    private var bound = false
    private var topBtn: ImageButton? = null
    private var strip: LinearLayout? = null
    private var chipsHost: LinearLayout? = null
    private var btnMute: ImageButton? = null
    private var btnSpeaker: ImageButton? = null
    private val chips = LinkedHashMap<String, Chip>()
    private val listener: () -> Unit = { refresh() }

    private val perm = a.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val micOk = res[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micOk) doJoin() else a.wToast(a.getString(R.string.voice_mic_denied))
    }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    private fun selectable(): Int {
        val t = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, t, true)
        return t.resourceId
    }

    private fun iconButton(res: Int, desc: Int, size: Int = 40): ImageButton {
        val ib = ImageButton(a)
        ib.setImageResource(res)
        val bg = selectable()
        if (bg != 0) ib.setBackgroundResource(bg) else ib.background = null
        ib.scaleType = ImageView.ScaleType.CENTER_INSIDE
        ib.setPadding(dp(9), dp(9), dp(9), dp(9))
        ib.contentDescription = a.getString(desc)
        ib.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        return ib
    }

    fun bind() {
        if (!VoiceConfig.ENABLED) return
        if (bound) return
        val invite = a.findViewById<View>(R.id.btnInvite) ?: return
        val bar = invite.parent as? ViewGroup ?: return
        val topBar = a.findViewById<View>(R.id.topBar) ?: return
        val host = topBar.parent as? LinearLayout ?: return
        density = a.resources.displayMetrics.density
        bound = true

        val tb = iconButton(R.drawable.ic_mic, R.string.voice_btn)
        tb.setColorFilter(lilac)
        tb.setOnClickListener { onTopClick() }
        bar.addView(tb, bar.indexOfChild(invite))
        topBtn = tb

        val s = LinearLayout(a)
        s.orientation = LinearLayout.HORIZONTAL
        s.gravity = Gravity.CENTER_VERTICAL
        s.setBackgroundResource(R.drawable.bg_top_bar)
        s.setPadding(dp(10), dp(6), dp(4), dp(6))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(12), 0, dp(12), dp(10))
        s.layoutParams = lp
        s.visibility = View.GONE

        val scroll = HorizontalScrollView(a)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val ch = LinearLayout(a)
        ch.orientation = LinearLayout.HORIZONTAL
        ch.gravity = Gravity.CENTER_VERTICAL
        scroll.addView(ch, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        chipsHost = ch
        s.addView(scroll)

        val mute = iconButton(R.drawable.ic_mic, R.string.voice_mute)
        mute.setOnClickListener { Voice.setMuted(!Voice.muted) }
        s.addView(mute)
        btnMute = mute

        val spk = iconButton(R.drawable.ic_speaker, R.string.voice_speaker)
        spk.setOnClickListener { Voice.setSpeaker(!Voice.speaker) }
        s.addView(spk)
        btnSpeaker = spk

        val end = iconButton(R.drawable.ic_call_end, R.string.voice_leave)
        end.setColorFilter(pink)
        end.setOnClickListener { leave() }
        s.addView(end)

        host.addView(s, host.indexOfChild(topBar) + 1)
        strip = s

        Voice.addListener(listener)
        a.lifecycle.addObserver(LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) Voice.setUiActive(true)
            else if (e == Lifecycle.Event.ON_STOP) Voice.setUiActive(false)
        })
        refresh()
    }

    fun leave() {
        if (bound && Voice.roomId == a.roomId) Voice.leave()
    }

    fun onDestroy(finishing: Boolean) {
        if (!bound) return
        Voice.removeListener(listener)
        if (finishing) leave()
    }

    private fun inThisRoom(): Boolean = Voice.joined && Voice.roomId == a.roomId

    private fun onTopClick() {
        if (inThisRoom()) {
            Voice.setMuted(!Voice.muted)
            return
        }
        if (Voice.starting) return
        val need = ArrayList<String>()
        if (ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(a, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            val prefs = a.getSharedPreferences("voice_prefs", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("notif_asked", false)) {
                prefs.edit().putBoolean("notif_asked", true).apply()
                need.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (need.isEmpty()) doJoin() else perm.launch(need.toTypedArray())
    }

    private fun doJoin() {
        if (a.uid.isEmpty()) return
        Voice.join(a, a.roomId, a.uid) { msg -> a.runOnUiThread { a.wToast(msg) } }
    }

    fun refresh() {
        val s = strip ?: return
        val inRoom = inThisRoom()

        topBtn?.let { t ->
            when {
                !inRoom -> { t.setImageResource(R.drawable.ic_mic); t.setColorFilter(lilac) }
                Voice.muted -> { t.setImageResource(R.drawable.ic_mic_off); t.setColorFilter(pink) }
                else -> { t.setImageResource(R.drawable.ic_mic); t.setColorFilter(green) }
            }
        }
        s.visibility = if (inRoom && !a.wPlayer.isFullscreen) View.VISIBLE else View.GONE
        if (!inRoom) {
            chipsHost?.removeAllViews()
            chips.clear()
            return
        }

        btnMute?.let {
            it.setImageResource(if (Voice.muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
            it.setColorFilter(if (Voice.muted) pink else green)
            it.contentDescription = a.getString(if (Voice.muted) R.string.voice_unmute else R.string.voice_mute)
        }
        btnSpeaker?.setColorFilter(if (Voice.speaker) lilac else dim)

        val ids = ArrayList<String>()
        ids.add(a.uid)
        ids.addAll(Voice.peers.keys)
        val host = chipsHost ?: return

        val itr = chips.entries.iterator()
        while (itr.hasNext()) {
            val e = itr.next()
            if (!ids.contains(e.key)) {
                host.removeView(e.value.root)
                itr.remove()
            }
        }
        for (id in ids) {
            val c = chips[id] ?: newChip(id)
            val me = id == a.uid
            val p = Voice.peers[id]
            val muted = if (me) Voice.muted else p?.muted == true
            val connected = me || p?.connected == true
            val speaking = if (me) Voice.isMeSpeaking() else p != null && Voice.isSpeaking(p)
            val st = (if (muted) 1 else 0) + (if (connected) 2 else 0) + (if (speaking) 4 else 0)
            if (st != c.state) {
                c.state = st
                val color = when {
                    muted -> pink and 0x99FFFFFF.toInt()
                    speaking -> green
                    connected -> purple
                    else -> dim
                }
                c.ring.setStroke(dp(2), color)
                c.root.alpha = if (connected) 1f else 0.55f
                c.avatar.animate().cancel()
                c.avatar.animate().scaleX(if (speaking) 1.08f else 1f).scaleY(if (speaking) 1.08f else 1f).setDuration(120).start()
                c.name.text = (if (muted) "\uD83D\uDD07 " else "") + c.baseName
            }
        }
    }

    private fun newChip(uid: String): Chip {
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER_HORIZONTAL
        val rlp = LinearLayout.LayoutParams(dp(60), ViewGroup.LayoutParams.WRAP_CONTENT)
        root.layoutParams = rlp

        val frame = FrameLayout(a)
        val ring = GradientDrawable()
        ring.shape = GradientDrawable.OVAL
        ring.setColor(0x00000000)
        ring.setStroke(dp(2), dim)
        frame.background = ring
        frame.setPadding(dp(3), dp(3), dp(3), dp(3))
        frame.layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))

        val img = ImageView(a)
        val face = GradientDrawable()
        face.shape = GradientDrawable.OVAL
        face.setColor(0xFF2A2150.toInt())
        img.background = face
        img.clipToOutline = true
        img.outlineProvider = ViewOutlineProvider.BACKGROUND
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        frame.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val letter = TextView(a)
        letter.gravity = Gravity.CENTER
        letter.setTextColor(lilac)
        letter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        letter.setTypeface(letter.typeface, android.graphics.Typeface.BOLD)
        frame.addView(letter, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame)

        val name = TextView(a)
        name.setTextColor(0xFFA8A1C7.toInt())
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        name.gravity = Gravity.CENTER
        name.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(name)

        val chip = Chip(root, ring, img, letter, name)
        chips[uid] = chip
        chipsHost?.addView(root)
        val me = uid == a.uid
        chip.baseName = if (me) a.getString(R.string.voice_you) else a.getString(R.string.voice_guest)
        name.text = chip.baseName
        letter.text = chip.baseName.take(1).uppercase()
        Profiles.get(uid) { prof ->
            val c = chips[uid] ?: return@get
            c.baseName = if (me) a.getString(R.string.voice_you) else (if (prof.name.isNotEmpty()) prof.name else a.getString(R.string.voice_guest))
            c.state = -1
            val bmp = prof.avatar
            if (bmp != null) {
                c.avatar.setImageBitmap(bmp)
                c.letter.visibility = View.GONE
            } else {
                c.letter.text = (if (prof.name.isNotEmpty()) prof.name else c.baseName).take(1).uppercase()
            }
            refresh()
        }
        return chip
    }
}
