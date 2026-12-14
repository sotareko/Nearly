package com.melnikgames.rave
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.firebase.database.ServerValue
import com.melnikgames.rave.databinding.ActivityCreateRoomBinding
class CreateRoomActivity : BaseActivity() {
    override val newYearScreen: Boolean get() = true // NY-THEME
    private lateinit var b: ActivityCreateRoomBinding
    private lateinit var video: VideoInfo
    private lateinit var chips: List<TextView>
    private var roomId: String? = null
    private var maxPlayers = DEFAULT_MAX
    private var hasPassword = false
    private var password = ""
    private var roomName = ""
    private var creating = false
    private var cloudMode = false
    private var cloudUrl: String? = null
    private var xfer: CloudPublisher.Handle? = null
    private var cloudVariants: List<CloudPublisher.Variant> = emptyList()
    private var qualityCard: View? = null
    private var qualityHint: TextView? = null
    private var qualityRows: LinearLayout? = null
    private var qualityOptions: List<VideoQuality.Option> = emptyList()
    private val qualitySel = LinkedHashSet<String>()
    private var xferDlg: TransferDialog? = null
    private var fmtChips: List<TextView> = emptyList()
    private var fmtHint: TextView? = null
    companion object {
        private const val DEFAULT_MAX = 5
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SelectionMenu.attach(this)
        b = ActivityCreateRoomBinding.inflate(layoutInflater)
        setContentView(b.root)
        enterEdgeToEdge()
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        b.scroll.clipToPadding = false
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val s = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            b.scroll.setPadding(0, s.top, 0, s.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(b.root)
        val v = intent.getVideo()
        if (v == null) {
            finish()
            return
        }
        video = v
        ViewCompat.setTransitionName(b.cardVideo, "video_" + video.hash)
        b.txtVideoName.text = video.name
        b.txtVideoInfo.text = Util.formatTime(video.durationMs) + " · " + Util.formatSize(video.size)
        b.inputRoomName.setText(video.name)
        maxPlayers = savedInstanceState?.getInt("max", DEFAULT_MAX) ?: DEFAULT_MAX
        hasPassword = savedInstanceState?.getBoolean("pw", false) ?: false
        roomName = savedInstanceState?.getString("rname") ?: ""
        chips = listOf(b.chipMax2, b.chipMax3, b.chipMax4, b.chipMax5)
        setupSettings()
        b.btnBack.setOnClickListener { onBackPressed() }
        b.layoutCodeBox.setOnClickListener { copy(roomId ?: "", "Код скопирован") }
        b.btnCopyCode.setOnClickListener { copy(roomId ?: "", "Код скопирован") }
        b.btnCopyLink.setOnClickListener { copy(link(), "Ссылка скопирована") }
        b.btnShare.setOnClickListener { share() }
        b.btnStart.setOnClickListener {
            val id = roomId ?: return@setOnClickListener
            openScreen(
                Intent(this, WatchActivity::class.java).putVideo(watchVideo()).putExtra("room", id),
                R.anim.rave_fade_in,
                R.anim.rave_fade_out
            )
        }
        val saved = savedInstanceState?.getString("room")
        if (saved != null) {
            b.layoutSettings.visibility = View.GONE
            onRoomCreated(saved)
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        roomId?.let { outState.putString("room", it) }
        outState.putInt("max", maxPlayers)
        outState.putBoolean("pw", hasPassword)
        outState.putString("rname", roomName)
    }
    private fun link(): String = Util.roomLink(roomId ?: "")
    private fun watchVideo(): VideoInfo =
        if (roomName.isNotEmpty() && roomName != video.name) video.copy(name = roomName) else video
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun setupSettings() {
        buildFormatCard()
        buildQualityCard()
        CharCounter.attach(b.layoutRoomName, b.inputRoomName, 100)
        CharCounter.attach(b.layoutPassword, b.inputPassword, 32)
        for (chip in chips) {
            chip.setOnClickListener { selectMax(chip.tag.toString().toInt(), true) }
        }
        selectMax(maxPlayers, false)
        b.rowPassword.setOnClickListener { b.switchPassword.toggle() }
        b.switchPassword.setOnCheckedChangeListener { _, on -> setPasswordBoxVisible(on) }
        b.inputPassword.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, bf: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (b.layoutPassword.error != null) b.layoutPassword.error = null
            }
        })
        b.inputPassword.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) {
                startCreation()
                true
            } else {
                false
            }
        }
        b.btnCreate.setOnClickListener { startCreation() }
    }
    override fun onDestroy() {
        xfer?.cancel()
        xferDlg?.dismiss()
        xferDlg = null
        super.onDestroy()
    }
    private fun buildFormatCard() {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val card = com.google.android.material.card.MaterialCardView(this).apply {
            radius = px(16).toFloat()
            setCardBackgroundColor(android.graphics.Color.parseColor("#FF16191C"))
            cardElevation = 0f
            strokeColor = ContextCompat.getColor(this@CreateRoomActivity, R.color.nm_stroke)
            strokeWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(8) }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
        }
        val title = TextView(this).apply {
            text = "Формат просмотра"
            setTextColor(ContextCompat.getColor(this@CreateRoomActivity, R.color.nm_text))
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
        }
        val hint = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@CreateRoomActivity, R.color.nm_text_dim))
            textSize = 13f
            alpha = 0.85f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(3) }
        }
        fmtHint = hint
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(14) }
        }
        fun chip(label: String, cloud: Boolean, first: Boolean): TextView = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@CreateRoomActivity, R.color.nm_text))
            setBackgroundResource(R.drawable.nm_chip_select)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, px(52), 1f).apply {
                if (first) marginEnd = px(4) else marginStart = px(4)
            }
            setOnClickListener { selectFormat(cloud, true) }
        }
        val classic = chip("Классический", false, true)
        val cloud = chip("Через облако", true, false)
        row.addView(classic)
        row.addView(cloud)
        fmtChips = listOf(classic, cloud)
        col.addView(title)
        col.addView(hint)
        col.addView(row)
        card.addView(col)
        b.layoutSettings.addView(card, 1)
        selectFormat(false, false)
    }
    private fun selectFormat(cloud: Boolean, animate: Boolean) {
        // CLOUD-LOCK-BEGIN
        val lockUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        if (cloud && lockUid != "zY3X3UfP0yQj00HouYEeOcKwcqs1" && lockUid != "GJvvHYwJ8rQXDiT5V0o1abDzDOB2") {
            toast("Пока недоступно!")
            return
        }
        // CLOUD-LOCK-END
        cloudMode = cloud
        qualityCard?.visibility = if (cloud) View.VISIBLE else View.GONE
        fmtChips.forEachIndexed { i, c ->
            val sel = (i == 1) == cloud
            c.isSelected = sel
            c.setTypeface(null, if (sel) Typeface.BOLD else Typeface.NORMAL)
            c.alpha = 1f
            if (false) {
                c.animate().cancel()
                c.scaleX = 0.92f
                c.scaleY = 0.92f
                c.animate().scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(OvershootInterpolator(3f)).start()
            }
        }
        fmtHint?.text = if (cloud) {
            "Видео загрузится в облако, а друзья скачают его при входе в комнату. Нужен интернет, файл до 5 ГБ."
        } else {
            "Каждый выбирает такой же файл у себя на телефоне."
        }
    }
    private fun beginCreation() {
        if (!cloudMode || cloudUrl != null) {
            createRoom(0)
            return
        }
        val dlg = TransferDialog(this, "Загрузка видео в облако") { xfer?.cancel() }
        xferDlg = dlg
        dlg.show()
        xfer = CloudPublisher.publish(this, android.net.Uri.parse(video.uri), video.size, selectedQualities(),
            { title -> dlg.stage(title) },
            { pct -> dlg.stagePercent(pct) },
            { done, total -> dlg.update(done, total) }
        ) { list, err ->
            dlg.dismiss()
            xferDlg = null
            xfer = null
            if (isDestroyed) return@publish
            if (list != null && list.isNotEmpty()) {
                cloudVariants = list
                cloudUrl = list[0].url
                createRoom(0)
            } else {
                restoreSettings()
                if (err != "CANCELLED") toast("Не удалось загрузить видео: " + (err ?: "ошибка"))
            }
        }
    }
    private fun selectedQualities(): List<VideoQuality.Option> {
        val l = qualityOptions.filter { qualitySel.contains(it.key) }
        return if (l.isEmpty()) listOf(VideoQuality.originalOption(video.size)) else l
    }
    private fun buildQualityCard() {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val card = com.google.android.material.card.MaterialCardView(this).apply {
            radius = px(16).toFloat()
            setCardBackgroundColor(android.graphics.Color.parseColor("#FF16191C"))
            cardElevation = 0f
            strokeWidth = 0
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(12) }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
        }
        val title = TextView(this).apply {
            text = "Качество видео"
            setTextColor(ContextCompat.getColor(this@CreateRoomActivity, R.color.nm_text))
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
        }
        val hint = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@CreateRoomActivity, R.color.nm_text_dim))
            textSize = 13f
            alpha = 0.85f
            text = "Определяю качество видео…"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(3) }
        }
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(14) }
        }
        col.addView(title)
        col.addView(hint)
        col.addView(rows)
        card.addView(col)
        b.layoutSettings.addView(card, 2)
        qualityCard = card
        qualityHint = hint
        qualityRows = rows
        val app = applicationContext
        val u = android.net.Uri.parse(video.uri)
        val dur = video.durationMs
        val sz = video.size
        Thread {
            val src = VideoQuality.probe(app, u)
            val opts = VideoQuality.options(src, dur, sz)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                qualityOptions = opts
                qualitySel.clear()
                qualitySel.add("orig")
                renderQuality()
            }
        }.start()
    }
    private fun toggleQuality(key: String) {
        if (qualitySel.contains(key)) {
            if (qualitySel.size <= 1) {
                toast("Нужен хотя бы один вариант")
                return
            }
            qualitySel.remove(key)
        } else {
            qualitySel.add(key)
        }
        renderQuality()
    }
    private fun renderQuality() {
        val rows = qualityRows ?: return
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        rows.removeAllViews()
        var row: LinearLayout? = null
        var total = 0L
        for ((i, o) in qualityOptions.withIndex()) {
            if (i % 3 == 0) {
                val r = LinearLayout(this)
                r.orientation = LinearLayout.HORIZONTAL
                r.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = if (i == 0) 0 else px(8) }
                rows.addView(r)
                row = r
            }
            val sel = qualitySel.contains(o.key)
            if (sel) total += o.estBytes
            val chip = TextView(this)
            chip.text = o.label + "\n" + (if (o.side == 0) "" else "~") + Util.formatSize(o.estBytes)
            chip.gravity = Gravity.CENTER
            chip.textSize = 13f
            chip.setTextColor(ContextCompat.getColor(this, R.color.nm_text))
            chip.setBackgroundResource(R.drawable.nm_chip_select)
            chip.isSelected = sel
            chip.setTypeface(null, if (sel) Typeface.BOLD else Typeface.NORMAL)
            chip.isClickable = true
            chip.isFocusable = true
            val lp = LinearLayout.LayoutParams(0, px(58), 1f)
            lp.marginStart = px(3)
            lp.marginEnd = px(3)
            chip.layoutParams = lp
            chip.setOnClickListener { toggleQuality(o.key) }
            row?.addView(chip)
        }
        val rest = (3 - qualityOptions.size % 3) % 3
        for (k in 0 until rest) {
            val pad = View(this)
            val lp = LinearLayout.LayoutParams(0, px(58), 1f)
            lp.marginStart = px(3)
            lp.marginEnd = px(3)
            pad.layoutParams = lp
            row?.addView(pad)
        }
        qualityHint?.text = if (qualityOptions.size <= 1) {
            "Выше качества самого видео вариантов нет. Друзья скачают оригинал."
        } else {
            "Отметь одно или несколько: друзья выберут при входе. Выбрано " +
                qualitySel.size + ", загрузится ~" + Util.formatSize(total) + "."
        }
    }
    private fun restoreSettings() {
        creating = false
        b.layoutLoading.visibility = View.GONE
        b.layoutSettings.animate().cancel()
        b.layoutSettings.alpha = 1f
        b.layoutSettings.visibility = View.VISIBLE
        b.btnCreate.isEnabled = true
    }
    private fun selectMax(n: Int, animate: Boolean) {
        maxPlayers = n
        for (c in chips) {
            val sel = c.tag.toString().toInt() == n
            c.isSelected = sel
            c.setTypeface(null, if (sel) Typeface.BOLD else Typeface.NORMAL)
            c.alpha = 1f
            if (false) {
                c.animate().cancel()
                c.scaleX = 0.86f
                c.scaleY = 0.86f
                c.animate().scaleX(1f).scaleY(1f).setDuration(300)
                    .setInterpolator(OvershootInterpolator(3f)).start()
            }
        }
    }
    private fun setPasswordBoxVisible(on: Boolean) {
        TransitionManager.beginDelayedTransition(b.layoutSettings)
        b.layoutPasswordBox.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) {
            b.inputPassword.setText("")
            b.layoutPassword.error = null
        }
    }
    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(b.root.windowToken, 0)
        b.inputPassword.clearFocus()
    }
    private fun startCreation() {
        if (creating) return
        val usePw = b.switchPassword.isChecked
        val pw = b.inputPassword.text?.toString() ?: ""
        if (usePw && pw.length < RoomSecurity.MIN_PASSWORD) {
            b.layoutPassword.error = getString(R.string.room_password_short)
            b.inputPassword.requestFocus()
            return
        }
        creating = true
        hasPassword = usePw
        password = if (usePw) pw else ""
        roomName = (b.inputRoomName.text?.toString() ?: "").trim().ifEmpty { video.name }
        b.btnCreate.isEnabled = false
        hideKeyboard()
        b.layoutSettings.animate().alpha(0f).setDuration(180).withEndAction {
            if (isDestroyed) return@withEndAction
            b.layoutSettings.visibility = View.GONE
            if (roomId == null) {
                b.layoutLoading.alpha = 0f
                b.layoutLoading.visibility = View.VISIBLE
                b.layoutLoading.animate().alpha(1f).setDuration(220).start()
            }
        }.start()
        beginCreation()
    }
    private fun createRoom(attempt: Int) {
        if (attempt >= 5) {
            showError("Не удалось создать комнату. Проверь интернет, google-services.json и правила базы данных.")
            return
        }
        Fb.withUid({ uid ->
            val code = Util.randomCode()
            val room = Fb.room(code)
            val meta = hashMapOf<String, Any>(
                "videoHash" to video.hash,
                "videoName" to roomName.take(250),
                "durationMs" to video.durationMs,
                "videoSize" to video.size,
                "createdBy" to uid,
                "createdAt" to ServerValue.TIMESTAMP,
                "maxPlayers" to maxPlayers
            )
            val cu = cloudUrl
            if (cloudMode && cu != null) {
                meta["mode"] = "cloud"
                meta["videoUrl"] = cu
                val vs = cloudVariants
                if (attempt < 2 && vs.isNotEmpty()) {
                    val vm = hashMapOf<String, Any>()
                    for (v in vs) {
                        vm[v.key] = hashMapOf<String, Any>("url" to v.url, "size" to v.size, "h" to v.side)
                    }
                    meta["variants"] = vm
                }
            }
            if (hasPassword) {
                meta["passwordHash"] = RoomSecurity.hash(code, password)
            }
            room.child("meta").setValue(meta)
                .addOnSuccessListener {
                    val state = hashMapOf<String, Any>(
                        "positionMs" to 0L,
                        "isPlaying" to false,
                        "updatedAt" to ServerValue.TIMESTAMP,
                        "updatedBy" to uid
                    )
                    room.child("state").setValue(state)
                        .addOnSuccessListener {
                            Fb.userRooms(uid).child(code).setValue(
                                hashMapOf<String, Any>(
                                    "videoName" to roomName.take(250),
                                    "durationMs" to video.durationMs,
                                    "createdBy" to uid,
                                    "ts" to ServerValue.TIMESTAMP
                                )
                            )
                            if (!isDestroyed) onRoomCreated(code)
                        }
                        .addOnFailureListener { e ->
                            if (!isDestroyed) showError("Ошибка: " + (e.message ?: "не удалось записать состояние"))
                        }
                }
                .addOnFailureListener {
                    if (!isDestroyed) createRoom(attempt + 1)
                }
        }, { msg ->
            if (!isDestroyed) showError(msg)
        })
    }
    private fun onRoomCreated(code: String) {
        roomId = code
        password = "" // в памяти больше не держим
        b.layoutSettings.visibility = View.GONE
        b.layoutLoading.visibility = View.GONE
        b.layoutResult.visibility = View.VISIBLE
        b.txtLink.text = Util.roomLinkShort(code)
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(b.txtLink, 11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        var info = getString(R.string.room_settings_max_fmt, maxPlayers)
        if (hasPassword) info += " · " + getString(R.string.room_settings_locked)
        b.txtRoomSettings.text = info
        b.layoutResult.alpha = 0f
        b.layoutResult.translationY = dp(24).toFloat()
        b.layoutResult.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(450)
            .setInterpolator(DecelerateInterpolator())
            .start()
        buildCodeTiles(code)
    }
    private fun buildCodeTiles(code: String) {
        b.layoutCodeTiles.removeAllViews()
        code.forEachIndexed { i, ch ->
            val tile = TextView(this).apply {
                text = ch.toString()
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@CreateRoomActivity, R.color.nm_text))
                textSize = 28f
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.nm_code_tile)
                layoutParams = LinearLayout.LayoutParams(0, dp(60), 1f).apply {
                    setMargins(dp(3), 0, dp(3), 0)
                }
                alpha = 0f
                scaleX = 0.6f
                scaleY = 0.6f
                translationY = dp(14).toFloat()
            }
            b.layoutCodeTiles.addView(tile)
            tile.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setStartDelay(150L + 70L * i)
                .setDuration(380)
                .setInterpolator(OvershootInterpolator())
                .start()
        }
    }
    private fun showError(msg: String) {
        creating = false
        b.layoutSettings.visibility = View.GONE
        b.layoutLoading.alpha = 1f
        b.layoutLoading.visibility = View.VISIBLE
        b.progress.visibility = View.GONE
        b.txtStatus.text = msg
    }
    private fun copy(text: String, doneMsg: String) {
        if (text.isEmpty()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Nearly", text))
        toast(doneMsg)
    }
    private fun share() {
        val id = roomId ?: return
        var text = "Присоединяйся ко мне в Nearly! Код комнаты: $id\nСсылка: " + link()
        if (hasPassword) text += "\n" + getString(R.string.room_share_password_note)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Поделиться"))
    }
}
