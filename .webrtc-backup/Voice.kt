package com.melnikgames.rave

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsCollectorCallback
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.math.max
import kotlin.math.sqrt

/** Все настройки голоса в одном месте. */
object VoiceConfig {
    const val MAX_USERS = 6                 // сетка «каждый с каждым»: до 6 человек в голосе
    const val OPUS_BITRATE = 48000          // бит/с на собеседника, моно — это уже «студийная» речь
    const val CONNECT_TIMEOUT_MS = 20000L
    const val DISCONNECT_GRACE_MS = 6000L
    const val SPEAK_LEVEL = 0.015
    const val SPEAK_HOLD_MS = 450L

    // Публичный бесплатный TURN. Для стабильности замени на свой (Metered, Cloudflare Calls, coturn).
    const val TURN_USER = "openrelayproject"
    const val TURN_PASS = "openrelayproject"

    fun iceServers(): List<PeerConnection.IceServer> {
        val l = ArrayList<PeerConnection.IceServer>()
        l.add(
            PeerConnection.IceServer.builder(
                listOf(
                    "stun:stun.l.google.com:19302",
                    "stun:stun1.l.google.com:19302",
                    "stun:stun.cloudflare.com:3478"
                )
            ).createIceServer()
        )
        l.add(
            PeerConnection.IceServer.builder(
                listOf(
                    "turn:openrelay.metered.ca:80",
                    "turn:openrelay.metered.ca:443",
                    "turn:openrelay.metered.ca:443?transport=tcp",
                    "turns:openrelay.metered.ca:443?transport=tcp"
                )
            ).setUsername(TURN_USER).setPassword(TURN_PASS).createIceServer()
        )
        return l
    }
}

/**
 * Голосовой чат комнаты. Звук идёт напрямую между телефонами (WebRTC, Opus),
 * через Firebase проходит только крошечный сигналинг (SDP/ICE, пара КБ на соединение).
 *
 * Firebase:  rooms/{код}/voice/members/{uid} = {t, m}
 *            rooms/{код}/voice/sig/{кому}/{push} = {f, s, t, d}
 */
object Voice {
    class Peer(val uid: String) {
        var pc: PeerConnection? = null
        var gen = 0
        var sid = ""
        var remoteSet = false
        val pendingIce = ArrayList<IceCandidate>()
        var connected = false
        var everConnected = false
        var badSince = 0L
        val created = SystemClock.elapsedRealtime()
        var listed = false
        var muted = false
        var lastSpeak = 0L
        var restarts = 0
    }

    open class Sdp : SdpObserver {
        override fun onCreateSuccess(d: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(e: String?) {}
        override fun onSetFailure(e: String?) {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<() -> Unit>()
    val peers = LinkedHashMap<String, Peer>()

    var roomId: String? = null
        private set
    var joined = false
        private set
    var starting = false
        private set
    var muted = false
        private set
    var speaker = true
        private set
    @Volatile
    private var lastMySpeak = 0L

    private var app: Context? = null
    private var me = ""
    private var errCb: ((String) -> Unit)? = null
    private var factory: PeerConnectionFactory? = null
    private var adm: JavaAudioDeviceModule? = null
    private var source: AudioSource? = null
    private var track: AudioTrack? = null
    private var membersRef: DatabaseReference? = null
    private var sigRef: DatabaseReference? = null
    private var connRef: DatabaseReference? = null
    private var membersL: ChildEventListener? = null
    private var sigL: ChildEventListener? = null
    private var connL: ValueEventListener? = null
    private var prevMode = AudioManager.MODE_NORMAL
    private var prevSpeaker = false
    private var joinToken = 0
    private var fast = false
    private var factoryReady = false

    fun addListener(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun notifyChanged() {
        for (l in ArrayList(listeners)) l()
    }

    fun isSpeaking(p: Peer): Boolean =
        p.connected && !p.muted && SystemClock.elapsedRealtime() - p.lastSpeak < VoiceConfig.SPEAK_HOLD_MS

    fun isMeSpeaking(): Boolean =
        joined && !muted && SystemClock.elapsedRealtime() - lastMySpeak < VoiceConfig.SPEAK_HOLD_MS

    /** Экран виден — опрашиваем уровни громкости чаще, чтобы подсвечивать говорящих. */
    fun setUiActive(on: Boolean) {
        fast = on
        if (joined) {
            main.removeCallbacks(tick)
            main.post(tick)
        }
    }

    // ───────────── вход / выход ─────────────

    fun join(ctx: Context, room: String, uid: String, onError: (String) -> Unit) {
        if (joined || starting) {
            if (roomId == room) return
            leave()
        }
        if (!Fb.isValidCode(room) || uid.isEmpty()) return
        val appCtx = ctx.applicationContext
        starting = true
        val token = ++joinToken
        Fb.room(room).child("voice").child("members").get()
            .addOnSuccessListener { snap ->
                if (token != joinToken || !starting) return@addOnSuccessListener
                if (!snap.hasChild(uid) && snap.childrenCount >= VoiceConfig.MAX_USERS) {
                    starting = false
                    onError(appCtx.getString(R.string.voice_full, VoiceConfig.MAX_USERS))
                    return@addOnSuccessListener
                }
                try {
                    begin(appCtx, room, uid, onError)
                } catch (e: Throwable) {
                    errCb = onError
                    fatal(appCtx.getString(R.string.voice_error, e.message ?: e.javaClass.simpleName))
                }
            }
            .addOnFailureListener {
                if (token != joinToken) return@addOnFailureListener
                starting = false
                onError(appCtx.getString(R.string.voice_denied_db))
            }
    }

    private fun begin(appCtx: Context, room: String, uid: String, onError: (String) -> Unit) {
        app = appCtx
        me = uid
        roomId = room
        errCb = onError
        muted = false

        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        prevMode = am.mode
        @Suppress("DEPRECATION")
        prevSpeaker = am.isSpeakerphoneOn
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        speaker = !headsetConnected(am)
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = speaker

        if (!factoryReady) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appCtx).createInitializationOptions()
            )
            factoryReady = true
        }
        val module = JavaAudioDeviceModule.builder(appCtx)
            .setSamplesReadyCallback(JavaAudioDeviceModule.SamplesReadyCallback { s ->
                val d = s.data
                var sum = 0.0
                var i = 0
                val n = d.size / 2
                while (i + 1 < d.size) {
                    val v = (d[i + 1].toInt() shl 8) or (d[i].toInt() and 0xFF)
                    sum += v.toDouble() * v
                    i += 2
                }
                if (n > 0 && sqrt(sum / n) / 32768.0 > VoiceConfig.SPEAK_LEVEL) {
                    lastMySpeak = SystemClock.elapsedRealtime()
                }
            })
            .createAudioDeviceModule()
        adm = module
        val f = PeerConnectionFactory.builder().setAudioDeviceModule(module).createPeerConnectionFactory()
        factory = f

        val c = MediaConstraints()
        c.optional.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
        c.optional.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
        c.optional.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
        c.optional.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        val src = f.createAudioSource(c)
        source = src
        val t = f.createAudioTrack("mic0", src)
        t.setEnabled(true)
        track = t

        val voice = Fb.room(room).child("voice")
        membersRef = voice.child("members")
        sigRef = voice.child("sig").child(uid)
        connRef = Fb.db.getReference(".info/connected")

        joined = true
        starting = false
        VoiceService.start(appCtx)
        main.removeCallbacks(tick)
        main.post(tick)
        notifyChanged()

        val token = joinToken
        // Сначала чистим свой «почтовый ящик» от старых сообщений, потом слушаем.
        sigRef?.removeValue()?.addOnCompleteListener {
            if (joined && token == joinToken) attach()
        }
    }

    private fun attach() {
        val members = membersRef ?: return
        val sig = sigRef ?: return
        val conn = connRef ?: return

        sigL = object : ChildEventListener {
            override fun onChildAdded(s: DataSnapshot, prev: String?) {
                try {
                    onSignal(s)
                } finally {
                    s.ref.removeValue()
                }
            }
            override fun onChildChanged(s: DataSnapshot, prev: String?) {}
            override fun onChildRemoved(s: DataSnapshot) {}
            override fun onChildMoved(s: DataSnapshot, prev: String?) {}
            override fun onCancelled(e: DatabaseError) {
                fatal(app?.getString(R.string.voice_denied_db) ?: "denied")
            }
        }
        sig.addChildEventListener(sigL!!)

        membersL = object : ChildEventListener {
            override fun onChildAdded(s: DataSnapshot, prev: String?) {
                val uid = s.key ?: return
                if (uid == me) return
                val p = peers.getOrPut(uid) { Peer(uid) }
                p.listed = true
                p.muted = s.child("m").getValue(Boolean::class.java) == true
                if (p.pc == null && me > uid) startOffer(p)
                notifyChanged()
            }
            override fun onChildChanged(s: DataSnapshot, prev: String?) {
                val uid = s.key ?: return
                if (uid == me) return
                peers[uid]?.muted = s.child("m").getValue(Boolean::class.java) == true
                notifyChanged()
            }
            override fun onChildRemoved(s: DataSnapshot) {
                val uid = s.key ?: return
                if (uid == me) return
                peers.remove(uid)?.let { closePc(it) }
                notifyChanged()
            }
            override fun onChildMoved(s: DataSnapshot, prev: String?) {}
            override fun onCancelled(e: DatabaseError) {
                fatal(app?.getString(R.string.voice_denied_db) ?: "denied")
            }
        }
        members.addChildEventListener(membersL!!)

        connL = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (s.getValue(Boolean::class.java) == true) publishMe()
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        conn.addValueEventListener(connL!!)
    }

    private fun publishMe() {
        val mine = membersRef?.child(me) ?: return
        mine.onDisconnect().removeValue()
        mine.setValue(hashMapOf<String, Any>("t" to ServerValue.TIMESTAMP, "m" to muted))
            .addOnFailureListener {
                fatal(app?.getString(R.string.voice_denied_db) ?: "denied")
            }
    }

    fun leave() {
        starting = false
        joinToken++
        if (!joined && roomId == null) return
        joined = false
        main.removeCallbacks(tick)
        try { membersL?.let { membersRef?.removeEventListener(it) } } catch (e: Throwable) {}
        try { sigL?.let { sigRef?.removeEventListener(it) } } catch (e: Throwable) {}
        try { connL?.let { connRef?.removeEventListener(it) } } catch (e: Throwable) {}
        membersL = null; sigL = null; connL = null
        try {
            membersRef?.child(me)?.onDisconnect()?.cancel()
            membersRef?.child(me)?.removeValue()
            sigRef?.removeValue()
        } catch (e: Throwable) {}
        for (p in ArrayList(peers.values)) closePc(p)
        peers.clear()
        try { track?.setEnabled(false) } catch (e: Throwable) {}
        try { track?.dispose() } catch (e: Throwable) {}
        try { source?.dispose() } catch (e: Throwable) {}
        try { factory?.dispose() } catch (e: Throwable) {}
        try { adm?.release() } catch (e: Throwable) {}
        track = null; source = null; factory = null; adm = null
        val ctx = app
        if (ctx != null) {
            try {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = prevSpeaker
                am.mode = prevMode
            } catch (e: Throwable) {}
            VoiceService.stop(ctx)
        }
        roomId = null
        membersRef = null; sigRef = null; connRef = null
        notifyChanged()
    }

    private fun fatal(msg: String) {
        val cb = errCb
        leave()
        cb?.invoke(msg)
    }

    // ───────────── управление ─────────────

    fun setMuted(m: Boolean) {
        muted = m
        track?.setEnabled(!m)
        membersRef?.child(me)?.child("m")?.setValue(m)
        notifyChanged()
    }

    fun setSpeaker(on: Boolean) {
        speaker = on
        val ctx = app ?: return
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = on
        } catch (e: Throwable) {}
        notifyChanged()
    }

    private fun headsetConnected(am: AudioManager): Boolean {
        return try {
            for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                when (d.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    22, // TYPE_USB_HEADSET
                    26 -> return true // TYPE_BLE_HEADSET
                }
            }
            false
        } catch (e: Throwable) {
            false
        }
    }

    // ───────────── сигналинг ─────────────

    private fun send(to: String, type: String, sid: String, data: String) {
        val room = roomId ?: return
        val r = Fb.room(room).child("voice").child("sig").child(to).push()
        r.setValue(hashMapOf<String, Any>("f" to me, "s" to sid, "t" to type, "d" to data))
    }

    private fun onSignal(s: DataSnapshot) {
        if (!joined) return
        val from = s.child("f").getValue(String::class.java) ?: return
        val type = s.child("t").getValue(String::class.java) ?: return
        val sid = s.child("s").getValue(String::class.java) ?: ""
        val d = s.child("d").getValue(String::class.java) ?: ""
        if (from == me) return
        val p = peers.getOrPut(from) { Peer(from) }
        when (type) {
            "offer" -> onOffer(p, sid, d)
            "answer" -> onAnswer(p, sid, d)
            "ice" -> onIce(p, sid, d)
            "restart" -> {
                if (me > from && p.sid == sid && p.pc != null) {
                    closePc(p)
                    main.postDelayed({
                        if (joined && peers[from] === p && p.pc == null) startOffer(p)
                    }, 300)
                }
            }
        }
    }

    private fun obs(p: Peer, token: Int): PeerConnection.Observer = object : PeerConnection.Observer {
        override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
            main.post {
                if (token != p.gen) return@post
                when (s) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        p.connected = true
                        p.everConnected = true
                        p.restarts = 0
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        p.connected = false
                        p.badSince = SystemClock.elapsedRealtime()
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        p.connected = false
                        restart(p)
                    }
                    else -> {}
                }
                notifyChanged()
            }
        }
        override fun onIceConnectionReceivingChange(b: Boolean) {}
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(c: IceCandidate?) {
            if (c == null) return
            main.post {
                if (token == p.gen && p.pc != null) {
                    send(p.uid, "ice", p.sid, "${c.sdpMid}\n${c.sdpMLineIndex}\n${c.sdp}")
                }
            }
        }
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
        override fun onAddStream(s: MediaStream?) {}
        override fun onRemoveStream(s: MediaStream?) {}
        override fun onDataChannel(d: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(r: RtpReceiver?, s: Array<out MediaStream>?) {}
    }

    private fun createPc(p: Peer): PeerConnection? {
        val f = factory ?: return null
        val cfg = PeerConnection.RTCConfiguration(VoiceConfig.iceServers())
        cfg.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        cfg.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        cfg.rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        cfg.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        val pc = f.createPeerConnection(cfg, obs(p, p.gen)) ?: return null
        track?.let { pc.addTrack(it, listOf("voice")) }
        p.pc = pc
        p.remoteSet = false
        p.connected = false
        p.badSince = SystemClock.elapsedRealtime()
        p.pendingIce.clear()
        return pc
    }

    private fun closePc(p: Peer) {
        p.gen++
        val pc = p.pc
        p.pc = null
        p.remoteSet = false
        p.connected = false
        p.pendingIce.clear()
        if (pc != null) {
            try { pc.close() } catch (e: Throwable) {}
            try { pc.dispose() } catch (e: Throwable) {}
        }
    }

    private fun startOffer(p: Peer) {
        if (!joined) return
        closePc(p)
        p.sid = System.currentTimeMillis().toString(36) + (Math.random() * 1000).toInt()
        val pc = createPc(p) ?: return
        pc.createOffer(object : Sdp() {
            override fun onCreateSuccess(d: SessionDescription) {
                val tuned = SessionDescription(d.type, tuneOpus(d.description))
                pc.setLocalDescription(object : Sdp() {
                    override fun onSetSuccess() {
                        main.post { if (p.pc === pc) send(p.uid, "offer", p.sid, tuned.description) }
                    }
                    override fun onSetFailure(e: String?) {
                        main.post { if (p.pc === pc) restart(p) }
                    }
                }, tuned)
            }
            override fun onCreateFailure(e: String?) {
                main.post { if (p.pc === pc) restart(p) }
            }
        }, MediaConstraints())
    }

    private fun onOffer(p: Peer, sid: String, sdp: String) {
        closePc(p)
        p.sid = sid
        val pc = createPc(p) ?: return
        pc.setRemoteDescription(object : Sdp() {
            override fun onSetSuccess() {
                main.post {
                    if (p.pc !== pc) return@post
                    p.remoteSet = true
                    drainIce(p)
                    pc.createAnswer(object : Sdp() {
                        override fun onCreateSuccess(d: SessionDescription) {
                            val tuned = SessionDescription(d.type, tuneOpus(d.description))
                            pc.setLocalDescription(object : Sdp() {
                                override fun onSetSuccess() {
                                    main.post { if (p.pc === pc) send(p.uid, "answer", sid, tuned.description) }
                                }
                                override fun onSetFailure(e: String?) {
                                    main.post { if (p.pc === pc) restart(p) }
                                }
                            }, tuned)
                        }
                        override fun onCreateFailure(e: String?) {
                            main.post { if (p.pc === pc) restart(p) }
                        }
                    }, MediaConstraints())
                }
            }
            override fun onSetFailure(e: String?) {
                main.post { if (p.pc === pc) restart(p) }
            }
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    private fun onAnswer(p: Peer, sid: String, sdp: String) {
        val pc = p.pc ?: return
        if (p.sid != sid || p.remoteSet) return
        pc.setRemoteDescription(object : Sdp() {
            override fun onSetSuccess() {
                main.post {
                    if (p.pc !== pc) return@post
                    p.remoteSet = true
                    drainIce(p)
                }
            }
            override fun onSetFailure(e: String?) {
                main.post { if (p.pc === pc) restart(p) }
            }
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    private fun onIce(p: Peer, sid: String, data: String) {
        val pc = p.pc ?: return
        if (p.sid != sid) return
        val parts = data.split("\n", limit = 3)
        if (parts.size < 3) return
        val c = IceCandidate(parts[0], parts[1].toIntOrNull() ?: 0, parts[2])
        if (p.remoteSet) pc.addIceCandidate(c) else p.pendingIce.add(c)
    }

    private fun drainIce(p: Peer) {
        val pc = p.pc ?: return
        for (c in ArrayList(p.pendingIce)) pc.addIceCandidate(c)
        p.pendingIce.clear()
    }

    private fun restart(p: Peer) {
        if (!joined) return
        val oldSid = p.sid
        closePc(p)
        if (p.restarts++ > 6) return
        if (me > p.uid) {
            main.postDelayed({
                if (joined && peers[p.uid] === p && p.pc == null) startOffer(p)
            }, 700)
        } else {
            send(p.uid, "restart", oldSid, "")
        }
    }

    /** Opus: 48 кГц, моно, FEC (восстановление потерь), заданный битрейт. */
    private fun tuneOpus(sdp: String): String {
        val lines = sdp.split("\r\n").toMutableList()
        var pt: String? = null
        for (l in lines) {
            if (l.startsWith("a=rtpmap:") && l.contains("opus/48000")) {
                pt = l.substring(9).substringBefore(' ')
                break
            }
        }
        if (pt == null) return sdp
        val params = "minptime=10;useinbandfec=1;usedtx=0;stereo=0;sprop-stereo=0;" +
            "maxaveragebitrate=${VoiceConfig.OPUS_BITRATE};maxplaybackrate=48000;cbr=0"
        val idx = lines.indexOfFirst { it.startsWith("a=fmtp:$pt ") }
        if (idx >= 0) {
            lines[idx] = "a=fmtp:$pt $params"
        } else {
            val r = lines.indexOfFirst { it.startsWith("a=rtpmap:$pt ") }
            if (r >= 0) lines.add(r + 1, "a=fmtp:$pt $params")
        }
        return lines.joinToString("\r\n")
    }

    // ───────────── сторожок и уровни громкости ─────────────

    private val tick = object : Runnable {
        override fun run() {
            if (!joined) return
            val now = SystemClock.elapsedRealtime()
            for (p in ArrayList(peers.values)) {
                if (!p.listed && now - p.created > 8000L && !p.connected) {
                    peers.remove(p.uid)
                    closePc(p)
                    continue
                }
                if (p.pc != null && !p.connected) {
                    val limit = if (p.everConnected) VoiceConfig.DISCONNECT_GRACE_MS else VoiceConfig.CONNECT_TIMEOUT_MS
                    if (now - p.badSince > limit) restart(p)
                }
            }
            if (fast) {
                pollLevels(now)
                notifyChanged()
            }
            main.postDelayed(this, if (fast) 300L else 3000L)
        }
    }

    private fun pollLevels(now: Long) {
        for (p in peers.values) {
            val pc = p.pc ?: continue
            if (!p.connected) continue
            val gen = p.gen
            try {
                pc.getStats(RTCStatsCollectorCallback { report ->
                    var lvl = 0.0
                    for (st in report.statsMap.values) {
                        val m = st.members
                        val v = m["audioLevel"] as? Number ?: continue
                        val remote = st.type == "inbound-rtp" || (st.type == "track" && m["remoteSource"] == true)
                        if (remote) lvl = max(lvl, v.toDouble())
                    }
                    if (lvl > VoiceConfig.SPEAK_LEVEL) {
                        main.post { if (p.gen == gen) p.lastSpeak = SystemClock.elapsedRealtime() }
                    }
                })
            } catch (e: Throwable) {
            }
        }
    }
}
