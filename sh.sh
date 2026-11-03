#!/usr/bin/env bash
# Nearly — голосовой чат в комнатах (WebRTC + Firebase RTDB) + автосборка на GitHub.
# Запуск из корня проекта:  bash nearly_voice_chat.sh
# Токен: GH_TOKEN=ghp_... bash nearly_voice_chat.sh   (или скрипт спросит его сам)
set -u

# ───────────── НАСТРОЙКИ ─────────────
GH_USER="sotareko"
GH_REPO="Nearly"
GH_TOKEN="${GH_TOKEN:-}"   # токен НЕ хранится в файле: передай через переменную или введи при запуске
COMMIT_MSG="Голосовой чат в комнатах (WebRTC) + автосборка"
# ─────────────────────────────────────

if [ -t 1 ]; then B=$'\033[1m'; G=$'\033[32m'; Y=$'\033[33m'; R=$'\033[31m'; C=$'\033[36m'; N=$'\033[0m'; else B=""; G=""; Y=""; R=""; C=""; N=""; fi
step() { echo; echo "${B}${C}[$1]${N} ${B}$2${N}"; }
note() { echo "    ${G}•${N} $1"; }
warn() { echo "    ${Y}!${N} $1"; }
die()  { echo "${R}✗ $1${N}"; exit 1; }

PKG_DIR="app/src/main/java/com/melnikgames/rave"
RES="app/src/main/res"
MANIFEST="app/src/main/AndroidManifest.xml"
WA="$PKG_DIR/WatchActivity.kt"

[ -f "$WA" ] && [ -f "$MANIFEST" ] && [ -f app/build.gradle ] || die "Запусти скрипт из корня проекта Nearly (там, где лежит папка app/)."

echo "${B}Nearly · голосовой чат в комнатах${N}"
echo "Что будет сделано:"
echo "  1) зависимость WebRTC и репозитории в Gradle"
echo "  2) разрешения микрофона и фоновый сервис в манифесте"
echo "  3) движок голоса: Opus 48 кбит/с, эхо- и шумоподавление, сигналинг через Firebase"
echo "  4) кнопка микрофона и панель участников в комнате"
echo "  5) GitHub Actions: сборка APK при каждом пуше + письмо о результате"
echo "  6) коммит и пуш в github.com/$GH_USER/$GH_REPO"

# ───────────── 1. Gradle ─────────────
step "1/6" "Gradle: библиотека WebRTC"
if grep -q "google-webrtc" app/build.gradle; then
  note "app/build.gradle уже содержит WebRTC — пропускаю"
else
  if grep -q "androidx.core:core:" app/build.gradle; then
    sed -i "/implementation 'androidx.core:core:/a\\    implementation 'org.webrtc:google-webrtc:1.0.32006'" app/build.gradle
  else
    sed -i "/^dependencies {/a\\    implementation 'org.webrtc:google-webrtc:1.0.32006'" app/build.gradle
  fi
  grep -q "google-webrtc" app/build.gradle && note "добавлено: org.webrtc:google-webrtc:1.0.32006 (Opus, AEC3, шумодав, jitter buffer)" || warn "не удалось добавить зависимость, добавь вручную в dependencies"
fi
if grep -q "compileSdkVersion 30" app/build.gradle; then
  sed -i 's/compileSdkVersion 30/compileSdkVersion 34/' app/build.gradle
  note "compileSdkVersion возвращён на 34 (ресурсы проекта используют API 31+)"
fi
if grep -q "material:1.4.0" app/build.gradle; then
  sed -i "s/com.google.android.material:material:1.4.0/com.google.android.material:material:1.6.1/" app/build.gradle
  note "Material возвращён на 1.6.1 (темы используют colorPrimaryContainer и др.)"
fi
if [ -f build.gradle ] && ! grep -q "mavenCentral()" build.gradle; then
  sed -i "/maven.aliyun.com\/repository\/google/a\\        google()\n        mavenCentral()" build.gradle
  note "build.gradle: google() и mavenCentral() добавлены после зеркал Aliyun (запасные источники для GitHub)"
else
  note "репозитории в build.gradle уже в порядке"
fi

# ───────────── 2. Manifest ─────────────
step "2/6" "AndroidManifest: микрофон и сервис"
if grep -q "RECORD_AUDIO" "$MANIFEST"; then
  note "разрешения уже есть — пропускаю"
else
  sed -i '/android.permission.ACCESS_NETWORK_STATE/a\    <uses-permission android:name="android.permission.RECORD_AUDIO" />\n    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />\n    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />\n    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />\n    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />\n    <uses-feature android:name="android.hardware.microphone" android:required="false" />' "$MANIFEST"
  note "добавлены: RECORD_AUDIO, MODIFY_AUDIO_SETTINGS, FOREGROUND_SERVICE(+MICROPHONE), POST_NOTIFICATIONS"
fi
if grep -q "VoiceService" "$MANIFEST"; then
  note "сервис уже объявлен"
else
  sed -i 's#^    </application>#        <service\n            android:name=".VoiceService"\n            android:exported="false"\n            android:foregroundServiceType="microphone" />\n    </application>#' "$MANIFEST"
  grep -q "VoiceService" "$MANIFEST" && note "объявлен VoiceService (микрофон работает при свёрнутом приложении, в шторке кнопка «Выйти»)" || warn "не удалось объявить сервис — добавь <service android:name=\".VoiceService\" android:foregroundServiceType=\"microphone\" android:exported=\"false\"/> вручную"
fi

# ───────────── 3. Движок ─────────────
step "3/6" "Движок голоса (Voice.kt, VoiceService.kt)"
mkdir -p "$PKG_DIR" "$RES/drawable" "$RES/values"

cat > "$PKG_DIR/Voice.kt" <<'EOF'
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
EOF
note "Voice.kt: сетка P2P, сигналинг через Firebase, Opus 48 кбит/с + FEC, AEC/шумодав/АРУ, авто-переподключение"

cat > "$PKG_DIR/VoiceService.kt" <<'EOF'
package com.melnikgames.rave

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** Держит микрофон живым, когда приложение свёрнуто (нужен foreground-сервис типа microphone). */
class VoiceService : Service() {
    companion object {
        private const val CHANNEL = "voice"
        private const val NOTIF_ID = 7101
        private const val ACTION_STOP = "com.melnikgames.rave.VOICE_STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, VoiceService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Throwable) {
            }
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, VoiceService::class.java))
            } catch (e: Throwable) {
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Voice.leave()
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.voice_notif_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val imm = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val stop = PendingIntent.getService(
            this, 1, Intent(this, VoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or imm
        )
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val open = if (launch != null) PendingIntent.getActivity(this, 2, launch, PendingIntent.FLAG_UPDATE_CURRENT or imm) else null
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.voice_notif_title))
            .setContentText(getString(R.string.voice_notif_text, Voice.roomId ?: ""))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.voice_notif_stop), stop)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Throwable) {
            Voice.leave()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Voice.leave()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (Voice.joined) Voice.leave()
        super.onDestroy()
    }
}
EOF
note "VoiceService.kt: уведомление с кнопкой «Выйти», голос не обрывается при сворачивании"

# ───────────── 4. UI ─────────────
step "4/6" "Интерфейс комнаты (WatchVoice.kt, иконки, строки)"

cat > "$PKG_DIR/WatchVoice.kt" <<'EOF'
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
EOF
note "WatchVoice.kt: кнопка микрофона в шапке комнаты, полоса «кто в голосе» с подсветкой говорящих, мут, громкая связь, выход"

cat > "$RES/drawable/ic_mic.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z" />
</vector>
EOF
cat > "$RES/drawable/ic_mic_off.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M19,11h-1.7c0,0.74 -0.16,1.43 -0.43,2.05l1.23,1.23c0.56,-0.98 0.9,-2.09 0.9,-3.28zM14.98,11.17c0,-0.06 0.02,-0.11 0.02,-0.17V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v0.18l5.98,5.99zM4.27,3L3,4.27l6.01,6.01V11c0,1.66 1.33,3 2.99,3 0.22,0 0.44,-0.03 0.65,-0.08l1.66,1.66c-0.71,0.33 -1.5,0.52 -2.31,0.52 -2.76,0 -5.3,-2.1 -5.3,-5.1H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c0.91,-0.13 1.77,-0.45 2.54,-0.9L19.73,21 21,19.73 4.27,3z" />
</vector>
EOF
cat > "$RES/drawable/ic_speaker.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M3,9v6h4l5,5V4L7,9H3zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z" />
</vector>
EOF
cat > "$RES/drawable/ic_call_end.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M12,9c-1.6,0 -3.15,0.25 -4.6,0.72v3.1c0,0.39 -0.23,0.74 -0.56,0.9 -0.98,0.49 -1.87,1.12 -2.66,1.85 -0.18,0.18 -0.43,0.28 -0.7,0.28 -0.28,0 -0.53,-0.11 -0.71,-0.29L0.29,13.08c-0.18,-0.17 -0.29,-0.42 -0.29,-0.7 0,-0.28 0.11,-0.53 0.29,-0.71C3.34,8.78 7.46,7 12,7s8.66,1.78 11.71,4.67c0.18,0.18 0.29,0.43 0.29,0.71 0,0.28 -0.11,0.53 -0.29,0.71l-2.48,2.48c-0.18,0.18 -0.43,0.29 -0.71,0.29 -0.27,0 -0.52,-0.11 -0.7,-0.28 -0.79,-0.74 -1.69,-1.36 -2.67,-1.85 -0.33,-0.16 -0.56,-0.5 -0.56,-0.9v-3.1C15.15,9.25 13.6,9 12,9z" />
</vector>
EOF
note "иконки: ic_mic, ic_mic_off, ic_speaker, ic_call_end"

cat > "$RES/values/strings_voice.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="voice_btn">Голосовой чат</string>
    <string name="voice_you">Вы</string>
    <string name="voice_guest">Гость</string>
    <string name="voice_mute">Выключить микрофон</string>
    <string name="voice_unmute">Включить микрофон</string>
    <string name="voice_speaker">Громкая связь</string>
    <string name="voice_leave">Выйти из голоса</string>
    <string name="voice_mic_denied">Нужен доступ к микрофону, чтобы говорить в комнате</string>
    <string name="voice_full">В голосовом чате уже максимум участников (%1$d)</string>
    <string name="voice_denied_db">Нет доступа к голосовому чату. Обнови правила Firebase (ветка voice)</string>
    <string name="voice_error">Голос: %1$s</string>
    <string name="voice_notif_channel">Голосовой чат</string>
    <string name="voice_notif_title">Голосовой чат Nearly</string>
    <string name="voice_notif_text">Микрофон включён в комнате %1$s</string>
    <string name="voice_notif_stop">Выйти</string>
</resources>
EOF
note "строки: values/strings_voice.xml"

# ───────────── патч WatchActivity ─────────────
if grep -q "wVoice" "$WA"; then
  note "WatchActivity.kt уже подключён к голосу — пропускаю"
else
  sed -i 's/^    internal val wSend = WatchSend(this)$/&\n    internal val wVoice = WatchVoice(this)/' "$WA"
  sed -i 's/^        wMedia.setupPhotoButton()$/&\n        wVoice.bind()/' "$WA"
  sed -i 's/^    private fun leaveRoom() {$/&\n        wVoice.leave()/' "$WA"
  sed -i '/^    override fun onDestroy() {$/,/^    }$/ s/^        super.onDestroy()$/&\n        if (::b.isInitialized) wVoice.onDestroy(isFinishing)/' "$WA"
  CNT=$(grep -c "wVoice" "$WA")
  if [ "$CNT" -ge 4 ]; then
    note "WatchActivity.kt: подключено 4 точки (создание, bind, выход из комнаты, onDestroy)"
  else
    warn "WatchActivity.kt пропатчен частично ($CNT из 4). Проверь вручную строки с wVoice."
  fi
fi

# ───────────── 5. GitHub Actions ─────────────
step "5/6" "GitHub Actions: сборка и письмо"
mkdir -p .github/workflows
cat > .github/workflows/build.yml <<'EOF'
name: Build APK

on:
  push:
  workflow_dispatch:

permissions:
  contents: write

concurrency:
  group: build-${{ github.ref }}
  cancel-in-progress: true

jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 45
    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Pick JDK for this Gradle
        id: jdk
        run: |
          jdk=11
          if [ -f gradle/wrapper/gradle-wrapper.properties ]; then
            major=$(grep -o 'gradle-[0-9]*' gradle/wrapper/gradle-wrapper.properties | head -1 | grep -o '[0-9]*')
            if [ "${major:-0}" -ge 8 ]; then jdk=17; fi
          fi
          echo "version=$jdk" >> "$GITHUB_OUTPUT"

      # sdkmanager из cmdline-tools 16+ требует JDK 17, поэтому SDK ставим под 17,
      # а саму сборку потом запускаем под JDK, подходящей для Gradle проекта.
      - name: Set up JDK 17 (для sdkmanager)
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 17

      - name: Set up Android SDK
        uses: android-actions/setup-android@v3
        with:
          packages: ""

      - name: Set up JDK for build
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: ${{ steps.jdk.outputs.version }}

      - name: Set up Gradle (если в проекте нет gradlew)
        if: ${{ hashFiles('gradlew') == '' }}
        uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: 6.7.1

      - name: Fixed debug keystore (если лежит debug.keystore в корне)
        run: |
          if [ -f debug.keystore ]; then
            mkdir -p ~/.android
            cp debug.keystore ~/.android/debug.keystore
            echo "Используется debug.keystore из репозитория"
          fi

      - name: Use newer aapt2 (AGP 3.6.4 не читает android.jar API 34)
        run: |
          AAPT2="$ANDROID_HOME/build-tools/34.0.0/aapt2"
          if [ ! -x "$AAPT2" ]; then
            AAPT2=$(ls -d "$ANDROID_HOME"/build-tools/*/aapt2 | sort -V | tail -1)
          fi
          echo "Using $AAPT2"
          "$AAPT2" version
          printf '\nandroid.aapt2FromMavenOverride=%s\n' "$AAPT2" >> gradle.properties

      - name: Build debug APK
        run: |
          set -o pipefail
          if [ -f ./gradlew ]; then
            chmod +x ./gradlew
            ./gradlew --no-daemon --stacktrace assembleDebug 2>&1 | tee build.log
          else
            gradle --no-daemon --stacktrace assembleDebug 2>&1 | tee build.log
          fi

      - name: Show errors
        if: failure()
        run: |
          grep -n -E "What went wrong|AAPT: error|error:|Caused by|Could not|Failed to|Unresolved|e: " -A2 build.log | head -80

      - name: Upload APK
        if: success()
        uses: actions/upload-artifact@v4
        with:
          name: Nearly-debug-apk
          path: app/build/outputs/apk/debug/*.apk
          if-no-files-found: error

      - name: Publish APK to branch apk (raw/apk/rave.apk)
        if: success()
        run: |
          APK=$(ls app/build/outputs/apk/debug/*.apk | head -1)
          cp "$APK" /tmp/rave.apk
          git config user.name "github-actions"
          git config user.email "github-actions@users.noreply.github.com"
          git checkout --orphan apk-publish
          git rm -rf . >/dev/null 2>&1 || true
          cp /tmp/rave.apk rave.apk
          git add rave.apk
          git commit -m "rave.apk from ${GITHUB_SHA::7}"
          git push -f origin HEAD:refs/heads/apk

      - name: Email me the result (comment with @mention)
        if: always()
        env:
          GH_TOKEN: ${{ github.token }}
        run: |
          if [ "${{ job.status }}" = "success" ]; then
            ICON="✅"; TXT="сборка прошла успешно, APK лежит в Artifacts"
          elif [ "${{ job.status }}" = "cancelled" ]; then
            ICON="⚠️"; TXT="сборка отменена"
          else
            ICON="❌"; TXT="сборка упала, смотри лог"
          fi
          URL="${{ github.server_url }}/${{ github.repository }}/actions/runs/${{ github.run_id }}"
          gh api "repos/${{ github.repository }}/commits/${{ github.sha }}/comments" \
            -f body="@${{ github.actor }} ${ICON} Nearly: ${TXT}. ${URL}" >/dev/null || echo "не удалось оставить комментарий"
EOF
note ".github/workflows/build.yml: сборка на каждый пуш, APK попадает в Artifacts и в ветку apk (rave.apk)"
note "JDK 17 ставится первой для sdkmanager, затем JDK под твой Gradle (11 для старого AGP, 17 для Gradle 8+)"
note "письмо: после сборки бот пишет комментарий к коммиту с @$GH_USER — GitHub шлёт его на твою почту (и при успехе, и при ошибке)"
note "если gradlew нет — ставится Gradle 6.7.1 под AGP 3.6.4"

if [ ! -f .gitignore ]; then touch .gitignore; fi
for pat in "build/" ".gradle/" "local.properties" ".idea/" "*.iml" "captures/" ".cxx/"; do
  grep -qxF "$pat" .gitignore || echo "$pat" >> .gitignore
done
note ".gitignore: build/, .gradle/, local.properties (в нём admin.uid — в репозиторий не попадёт)"
[ -f app/google-services.json ] || warn "нет app/google-services.json — без него Firebase-сборка на GitHub упадёт. Положи файл и запусти скрипт снова."
grep -q "google-services.json" .gitignore && warn "google-services.json в .gitignore — на GitHub его не будет, сборка упадёт. Убери строку."

# ───────────── 6. Git ─────────────
step "6/6" "Коммит и пуш в github.com/$GH_USER/$GH_REPO"
command -v git >/dev/null 2>&1 || die "git не установлен (pkg install git)"

if [ "${NEARLY_NO_PUSH:-0}" = "1" ]; then
  warn "NEARLY_NO_PUSH=1 — git пропущен"
else
  if [ -z "$GH_TOKEN" ]; then
    printf "    Вставь GitHub-токен (ghp_..., ввод скрыт): "
    read -rs GH_TOKEN
    echo
  fi
  case "$GH_TOKEN" in
    ghp_*|github_pat_*) ;;
    *) warn "токен не похож на GitHub-токен (должен начинаться с ghp_ или github_pat_) — пуш, скорее всего, не пройдёт" ;;
  esac

  REPO_URL="https://github.com/${GH_USER}/${GH_REPO}.git"
  AUTH_URL="https://${GH_USER}:${GH_TOKEN}@github.com/${GH_USER}/${GH_REPO}.git"
  mask() { sed "s/${GH_TOKEN}/***/g"; }

  BRANCH=""
  if [ ! -d .git ]; then
    note "папка ещё не git-репозиторий — подключаю к удалённому"
    DEF=$(git ls-remote --symref "$AUTH_URL" HEAD 2>/dev/null | awk '/^ref:/{sub("refs/heads/","",$2); print $2; exit}')
    BRANCH="${DEF:-main}"
    git init -q
    git checkout -q -b "$BRANCH" 2>/dev/null || git branch -M "$BRANCH"
    git remote add origin "$REPO_URL" 2>/dev/null
    if git fetch -q "$AUTH_URL" "$BRANCH" 2>/dev/null; then
      git reset -q FETCH_HEAD
      note "история с GitHub подтянута, твои файлы остались как есть"
    else
      note "удалённый репозиторий пуст — будет первый коммит"
    fi
  else
    BRANCH=$(git rev-parse --abbrev-ref HEAD 2>/dev/null)
    if [ -z "$BRANCH" ] || [ "$BRANCH" = "HEAD" ]; then BRANCH="main"; fi
    git remote get-url origin >/dev/null 2>&1 || git remote add origin "$REPO_URL"
  fi
  git config user.name  >/dev/null 2>&1 || git config user.name  "$GH_USER"
  git config user.email >/dev/null 2>&1 || git config user.email "${GH_USER}@users.noreply.github.com"

  git add -A
  if git diff --cached --quiet; then
    warn "изменений для коммита нет"
  else
    git commit -q -m "$COMMIT_MSG" && note "коммит создан: $COMMIT_MSG"
  fi
  OUT=$(git push "$AUTH_URL" "HEAD:refs/heads/$BRANCH" 2>&1); RC=$?
  echo "$OUT" | mask | sed 's/^/      /'
  if [ $RC -ne 0 ]; then
    echo
    die "Пуш не удался. Проверь токен (права repo + workflow) и что ветка $BRANCH не опережает локальную."
  fi
  note "запушено в ветку $BRANCH — сборка стартовала сама"
  echo "    Ход сборки: https://github.com/${GH_USER}/${GH_REPO}/actions"
fi

# ───────────── итог ─────────────
echo
echo "${B}${G}Готово.${N} Что осталось сделать руками:"
echo
echo "${B}1) Правила Firebase RTDB${N} — добавь внутрь rooms/\$room (рядом с presence/chat), иначе голос не подключится:"
cat <<'RULES'

  "voice": {
    "members": {
      ".read": "auth != null",
      "$uid": {
        ".write": "auth != null && auth.uid === $uid",
        ".validate": "newData.hasChild('t') || !newData.exists()"
      }
    },
    "sig": {
      "$to": {
        ".read": "auth != null && auth.uid === $to",
        "$sigId": {
          ".write": "auth != null && (auth.uid === $to || newData.child('f').val() === auth.uid)",
          ".validate": "!newData.exists() || newData.hasChildren(['f','s','t','d'])"
        }
      }
    }
  }

RULES
echo "${B}2) Токен${N}: старый токен, который был в чате, отзови (GitHub → Settings → Developer settings → Personal access tokens), создай новый и передавай так: GH_TOKEN=ghp_... bash nearly_voice_chat.sh"
echo "${B}3) Письма${N}: GitHub → Settings → Notifications → Actions: включи почту; письмо с @-упоминанием придёт и так."
echo "${B}4) TURN${N}: в Voice.kt (VoiceConfig) стоит публичный бесплатный TURN. Для надёжности через мобильный интернет поставь свой."
echo "${B}5) Эхо${N}: если смотрите видео с динамика, звук видео попадёт в микрофон — лучше в наушниках."
