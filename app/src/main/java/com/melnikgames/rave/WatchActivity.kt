package com.melnikgames.rave
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.exoplayer.ExoPlayer
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.melnikgames.rave.databinding.ActivityWatchBinding
class WatchActivity : BaseActivity() {
    companion object {
        const val TICKER_SPEED_DP_PER_SEC = 60f
        const val TICKER_GAP_DP = 48f
        const val STICKER_MAX_BASE64 = ChatEditText.MAX_BASE64_CHARS
        const val PRESENCE_LEAVE_DELAY_MS = 3000L
        const val PAGE_SIZE = 10
        const val REQUEST_PHOTO = 4101
        const val REQUEST_PHOTO_CROPPED = 4103
        const val PHOTO_PICK_TIMEOUT_MS = 90000L
        const val DRIFT_INTERVAL_MS = 3000L      // период проверки
        const val DRIFT_SOFT_MS = 500L           // ниже — ничего не делаем
        const val DRIFT_HARD_MS = 3000L          // выше — seekTo
        const val SPEED_CATCH_UP = 1.05f         // отстаю
        const val SPEED_SLOW_DOWN = 0.95f        // убежал
        const val SEEK_LIMIT_COUNT = 2           // не больше 2 seekTo
        const val SEEK_LIMIT_WINDOW_MS = 10000L  // за 10 секунд
        const val SYNC_STATUS_MS = 1500L         // сколько показывать «Синхронизация…»
        @Volatile var processHadRoom = false
    }
    override val closeEnter: Int get() = R.anim.fade_in
    override val closeExit: Int get() = R.anim.slide_down
    internal lateinit var b: ActivityWatchBinding
    internal lateinit var store: Store
    internal lateinit var video: VideoInfo
    internal lateinit var roomId: String
    internal var uid: String = ""
    internal var started = false
    internal var attached = false
    internal var joinedMessageShown = false
    internal val handler = Handler(Looper.getMainLooper())
    internal val removers = ArrayList<() -> Unit>()
    internal val wUi = WatchUi(this)
    internal val wPlayer = WatchPlayer(this)
    internal val wSync = WatchSync(this)
    internal val wPresence = WatchPresence(this)
    internal val wStats = WatchStats(this)
    internal val wChat = WatchChat(this)
    internal val wTyping = WatchTypingRead(this)
    internal val wStyle = WatchChatStyle(this)
    internal val wMedia = WatchMedia(this)
    internal val wTicker = WatchTicker(this)
    internal val wTap = WatchDoubleTap(this)
    internal val wPip = WatchPip(this)
    internal val wRestore = WatchRestore(this)
    internal val wSend = WatchSend(this)
    internal val wVoice = WatchVoice(this)
    internal var videoPortrait: Boolean? = null
    init {
        lifecycle.addObserver(wPip.observer)
    }
    internal val player: ExoPlayer? get() = wPlayer.player
    internal val adapter: ChatAdapter get() = wChat.adapter
    internal fun wToast(msg: String) {
        toast(msg)
    }
    internal fun wValueListener(block: (DataSnapshot) -> Unit) = valueListener { s -> block(s) }
    internal fun wLng(s: DataSnapshot, key: String) = s.lng(key)
    internal fun wStr(s: DataSnapshot, key: String) = s.str(key)
    internal fun listen(ref: DatabaseReference, l: ValueEventListener) {
        ref.addValueEventListener(l)
        removers.add { ref.removeEventListener(l) }
    }
    private val tick = object : Runnable {
        override fun run() {
            wUi.updateUi()
            wStats.accumulateStats()
            checkVideoOrientation()
            handler.postDelayed(this, 500)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SelectionMenu.attach(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b = ActivityWatchBinding.inflate(layoutInflater)
        setContentView(b.root)
        store = Store(this)
        joinedMessageShown = savedInstanceState?.getBoolean("joined") == true
        if (savedInstanceState != null && savedInstanceState.containsKey("vp")) {
            videoPortrait = savedInstanceState.getBoolean("vp")
        }
        val v = intent.getVideo()
        val room = intent.getStringExtra("room")
        if (v == null || room == null || !Fb.isValidCode(room)) {
            finish()
            return
        }
        video = v
        roomId = room
        RoomRestore.save(this, intent)
        wRestore.setupRestoreOverlay(savedInstanceState)
        b.txtRoomCode.text = roomId
        b.txtOnlineCount?.text = "1"
        b.txtRoomCode.setOnClickListener {
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Room Code", roomId))
            toast("Код скопирован")
        }
        b.btnInvite.setOnClickListener {
            Invites.pick(this, store, roomId, video, uid)
        }
        wChat.bind()
        b.btnLeave.setOnClickListener { leaveRoom() }
        wPlayer.bindControls()
        b.btnSend.setOnClickListener { wChat.sendMessage() }
        b.btnSend.setOnLongClickListener { StickerLog.show(this@WatchActivity); true }
        wMedia.setupPhotoButton()
        wVoice.bind()
        wTyping.setupTypingAndRead()
        wSend.setupTelegramSend()
        b.editMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) { wChat.sendMessage(); true } else false
        }
        CharCounter.attachChat(b.editMessage, 1000)
        b.editMessage.onStickerReceived = { base64 -> wMedia.sendSticker(base64) }
        b.editMessage.onStickerError = { resId -> toast(getString(resId)) }
        b.btnFullscreen.setOnClickListener { wPlayer.changeFullscreen(!wPlayer.isFullscreen) }
        wStyle.setupChatStyle()
        wTap.setupDoubleTapSeek()
        wPlayer.showControlsInFullscreen()
        wChat.setupReactionFxStrip()
        if (savedInstanceState?.getBoolean("fs") == true) {
            wPlayer.changeFullscreen(true)
        }
        Fb.withUid({ id ->
            uid = id
            if (started) attach()
        }, { msg -> toast(msg) })
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("fs", wPlayer.isFullscreen)
        outState.putBoolean("joined", joinedMessageShown)
        videoPortrait?.let { outState.putBoolean("vp", it) }
    }
    /**
     * Вертикальное видео (тикток/шортс/сторис) открываем на весь экран в портрете.
     * Любой запрос ландшафта от полноэкранного режима превращаем в портрет.
     */
    override fun setRequestedOrientation(requestedOrientation: Int) {
        var o = requestedOrientation
        if (videoPortrait == true) {
            o = when (o) {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                else -> o
            }
        }
        super.setRequestedOrientation(o)
    }
    private fun checkVideoOrientation() {
        val s = player?.videoSize ?: return
        if (s.width <= 0 || s.height <= 0) return
        val swap = s.unappliedRotationDegrees == 90 || s.unappliedRotationDegrees == 270
        val w = if (swap) s.height else s.width
        val h = if (swap) s.width else s.height
        val portrait = h > w
        if (videoPortrait == portrait) return
        videoPortrait = portrait
        // размер стал известен уже после входа в полный экран (или после пересоздания) — поворачиваем в портрет
        if (portrait && wPlayer.isFullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        }
    }
    override fun onStart() {
        super.onStart()
        if (!::video.isInitialized) return
        started = true
        if (wPlayer.isFullscreen) {
            WindowInsetsControllerCompat(window, window.decorView)
                .hide(WindowInsetsCompat.Type.systemBars())
        }
        if (wRestore.wasStopped && !attached) wRestore.showBackgroundRestore()
        if (uid.isNotEmpty()) attach()
    }
    override fun onStop() {
        super.onStop()
        started = false
        if (!wMedia.pickingPhoto && !isInPictureInPictureMode) {
            detach()
            wRestore.wasStopped = true
            wRestore.closeKeyboard()
        }
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (wMedia.cropOverlay != null) {
            wMedia.cropOverlay?.dismiss()
            wMedia.cropOverlay = null
        } else if (wMedia.stickerPanel?.isOpen() == true) {
            wMedia.stickerPanel?.hide(true)
        } else if (wPlayer.isFullscreen) {
            wPlayer.changeFullscreen(false)
        } else {
            confirmLeave()
        }
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == WatchChatStyle.REQUEST_WALLPAPER) {
            wStyle.handleWallpaperResult(resultCode, data)
            return
        }
        if (requestCode != REQUEST_PHOTO) return
        wMedia.handlePhotoResult(resultCode, data)
    }
    override fun onDestroy() {
        super.onDestroy()
        if (::b.isInitialized) wVoice.onDestroy(isFinishing)
        if (::b.isInitialized) b.reactionFx.clear()
    }
    private fun attach() {
        if (attached) return
        if (uid.isEmpty()) { attachInner(); return }
        Fb.room(roomId).child("presence").child(uid).setValue(true)
            .addOnCompleteListener { if (!isFinishing && !isDestroyed) attachInner() }
    }
    private fun attachInner() {
        if (attached) return
        attached = true
        wSync.resetForAttach()
        wStats.resetForAttach()
        wPresence.resetForAttach()
        Profiles.publishMine(this)
        registerMyRoom()
        wPlayer.createPlayer()
        val room = Fb.room(roomId)
        wSync.listenServerOffset()
        wPresence.attach(room)
        wSync.listenState(room)
        wChat.attach(room)
        handler.post(tick)
        wStyle.attachChatStyle(room)
        wTyping.attachTypingAndRead(room)
        wSync.startDriftLoop()
        wChat.migrateOldReactions()
    }
    private fun registerMyRoom() {
        if (uid.isEmpty()) return
        val base = hashMapOf<String, Any>(
            "videoName" to video.name.take(250),
            "durationMs" to video.durationMs,
            "ts" to ServerValue.TIMESTAMP
        )
        val ref = Fb.userRooms(uid).child(roomId)
        Fb.room(roomId).child("meta").get()
            .addOnSuccessListener { snap ->
                val by = snap.child("createdBy").getValue(String::class.java) ?: ""
                val name = snap.child("videoName").getValue(String::class.java) ?: ""
                if (name.isNotEmpty()) base["videoName"] = name.take(250)
                if (by.isNotEmpty()) base["createdBy"] = by
                if (by.isNotEmpty() && by != uid) {
                    Store(this@WatchActivity).addRecentRoom(
                        RecentRoom(
                            code = roomId,
                            videoName = name.ifEmpty { video.name },
                            durationMs = video.durationMs,
                            ts = System.currentTimeMillis()
                        )
                    )
                }
                ref.updateChildren(base)
            }
            .addOnFailureListener {
                base.remove("videoName")
                ref.updateChildren(base)
            }
    }
    internal fun detach() {
        if (!attached) return
        attached = false
        handler.removeCallbacks(tick)
        wTyping.detachTypingAndRead()
        wSync.stopDriftLoop()
        wSync.resetCorrection()
        for (r in removers) r()
        removers.clear()
        wPresence.detach()
        wStats.flushStats()
        wTicker.clearTicker()
        wPresence.clearOthers()
        if (uid.isNotEmpty()) {
            Fb.room(roomId).child("presence").child(uid).removeValue()
        }
        wPlayer.destroyPlayer()
    }
    private var leaveDlg: android.app.Dialog? = null
    private fun confirmLeave() {
        if (isFinishing || isDestroyed) return
        if (leaveDlg?.isShowing == true) return
        leaveDlg = NearlyDialog.show(
            this, "Выйти из комнаты?", null, null,
            listOf(
                NearlyDialog.Action(getString(R.string.cancel)),
                NearlyDialog.Action(getString(R.string.leave)) { leaveRoom() }
            )
        )
    }
    private fun leaveRoom() {
        wVoice.leave()
        RoomRestore.clear(this)
        if (uid.isNotEmpty()) {
            Fb.room(roomId).child("presence").child(uid).removeValue()
        }
        val home = Intent(this, MainActivity::class.java)
        home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(home)
        finish()
    }
    fun pipEnter() {
        wPip.pipEnter()
    }
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        wPip.onModeChanged(isInPictureInPictureMode)
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pipEnter()
    }
}
