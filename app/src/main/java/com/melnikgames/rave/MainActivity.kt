package com.melnikgames.rave
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.melnikgames.rave.databinding.ActivityMainBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.util.Calendar
class MainActivity : BaseActivity() {
    private lateinit var b: ActivityMainBinding
    private val store: Store by lazy { Store(this) }
    private lateinit var adapter: RecentAdapter
    private val invites = Invites.Watcher()
    private val floaters = ArrayList<ObjectAnimator>()
    private var idle: List<ObjectAnimator> = emptyList()
    private var ready = false
    private var netReady = false
    private var invitesOn = false
    private var visible = false
    override fun onStart() {
        super.onStart()
        visible = true
        for (a in floaters) if (a.isPaused) a.resume()
        for (a in idle) if (a.isPaused) a.resume()
        startInvitesIfPossible()
    }
    override fun onStop() {
        super.onStop()
        visible = false
        stopContact()
        stopVersion()
        stopOnline()
        for (a in floaters) if (a.isStarted && !a.isPaused) a.pause()
        for (a in idle) if (a.isStarted && !a.isPaused) a.pause()
        if (invitesOn) {
            invites.stop()
            invitesOn = false
        }
    }
    private var onlineWatcher: OnlineTotal.Watcher? = null
    private var onlineCount = -1
    private fun setupOnlineCard() {
        b.cardOnline.pressScale(0.97f)
        b.cardReports.pressScale(0.97f)
        b.cardReports.setOnClickListener {
            if (isAdmin()) Reports.showAdmin(this) { Reports.refreshBadge(b.txtReportsBadge, true) }
        }
        b.cardOnline.setOnClickListener {
            NearlyDialog.show(
                this,
                "Онлайн в комнатах",
                "Это общее число людей, которые прямо сейчас находятся в комнатах совместного просмотра — во всех комнатах вместе. Число обновляется в реальном времени.",
                null,
                listOf(NearlyDialog.Action("Понятно"))
            )
        }
        renderOnline()
    }
    private fun renderOnline() {
        if (!::b.isInitialized) return
        b.txtOnlineTotal.text = if (onlineCount < 0) "–" else onlineCount.toString()
    }
    private fun startOnline() {
        if (!netReady || !visible || onlineWatcher != null) return
        val w = OnlineTotal.Watcher()
        onlineWatcher = w
        w.start { n ->
            onlineCount = n
            renderOnline()
        }
    }
    private fun stopOnline() {
        onlineWatcher?.stop()
        onlineWatcher = null
    }
    private fun startInvitesIfPossible() {
        startContact()
        startVersion()
        startOnline()
        if (netReady && visible && !invitesOn) {
            invites.start(this)
            invitesOn = true
        }
    }
    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        b.scroll.clipToPadding = false
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            b.scroll.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(b.root)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Nearly)
        super.onCreate(savedInstanceState)
        if (!Fb.isSignedIn()) {
            Fb.goAuth(this)
            return
        }
        RoomRestore.restoreIfNeeded(this, savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        setupEdgeToEdge()
        val noSplash = intent.getBooleanExtra(AuthActivity.EXTRA_NO_SPLASH, false)
        if (!noSplash) SplashAnimator.install(this, savedInstanceState)
        adapter = RecentAdapter(
            onClick = { video, view ->
                val intent = Intent(this, CreateRoomActivity::class.java).putVideo(video)
                val options = ActivityOptionsCompat.makeCustomAnimation(this, R.anim.rave_fade_in, R.anim.rave_fade_out)
                startActivity(intent, options.toBundle())
            },
            onLongClick = { video -> confirmRemove(video) }
        )
        b.recyclerRecent.layoutManager = LinearLayoutManager(this)
        b.recyclerRecent.adapter = adapter
        val openImport = View.OnClickListener { openScreen(Intent(this, ImportActivity::class.java)) }
        val openProfile = View.OnClickListener {
            calmForTransition()
            b.imgAvatar.transitionName = "nearly_avatar"
            startActivity(Intent(this, ProfileActivity::class.java), ActivityOptionsCompat.makeSceneTransitionAnimation(this, b.imgAvatar, "nearly_avatar").toBundle())
        }
        b.cardCreate.setOnClickListener(openImport)
        b.layoutEmpty.setOnClickListener(openImport)
        b.cardJoin.setOnClickListener { openScreen(Intent(this, JoinActivity::class.java)) }
        b.layoutProfile.setOnClickListener(openProfile)
        b.tutorialCard.setOnClickListener { openScreen(Intent(this, TutorialActivity::class.java), R.anim.rave_fade_in, R.anim.rave_fade_out) }
        b.tutorialCard.pressScale(0.97f)
        b.btnBot.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/NearlyAgent")))
            } catch (e: Exception) {
            }
        }
        b.btnBot.pressScale(0.9f)
        b.btnWeb.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://nearly-app.web.app")))
            } catch (e: Exception) {
            }
        }
        b.cardStatTime.setOnClickListener {
            openScreen(
                Intent(this, ProfileActivity::class.java)
                    .putExtra(ProfileActivity.EXTRA_SCROLL_TO_STATS, true)
            )
        }
        StreakUi.install(this, b.cardStatFriends, { store.partners().map { Triple(it.uid.toString(), it.name.toString(), try { it.last.toString().toLong() } catch (e: Exception) { 0L }) } }, { refresh() })
        NewsPanel.install(this, b.cardNews, b.txtNewsSub, b.dotNews) { pickNewsPhoto.launch("image/*") }
        b.cardCreate.pressScale()
        b.cardJoin.pressScale()
        b.cardStatTime.pressScale(0.97f)
        b.cardStatFriends.pressScale(0.97f)
        b.layoutEmpty.pressScale(0.98f)
        b.layoutProfile.pressScale(0.9f)
        b.btnWeb.pressScale(0.9f)
        b.cardAdmin.pressScale(0.97f)
        b.cardNews.pressScale(0.97f)
        b.cardAdmin.setOnClickListener {
            if (isAdmin()) openScreen(Intent(this, AdminActivity::class.java))
        }
        Taglines.install(b.txtTagline)
        setupOnlineCard()
        setupContact()
        setupFooterExtras()
        NewYearTheme.install(this, b.root, b.blockHero, b.glowTop, b.glowBottom, b.particles, b.txtTagline, b.cardCreate, b.cardJoin)
        HalloweenTheme.install(this, b.root, b.blockHero, b.glowTop, b.glowBottom, b.particles, b.txtTagline, b.cardCreate, b.cardJoin)
        val firstLaunch = savedInstanceState == null
        if (firstLaunch) playIntro()
        afterFirstFrame {
            if (isFinishing || isDestroyed) return@afterFirstFrame
            ready = true
            refresh()
            val netDelay = if (firstLaunch && !noSplash) NET_DELAY_MS else 0L
            b.root.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    Deleted.start(this)
                    Profiles.publishMine(this)
                    UpdateDialog.showIfNeeded(this)
                    idle = IdleAnimations.start(b)
                    if (!visible) for (a in idle) a.pause()
                    netReady = true
                    startInvitesIfPossible()
                }
            }, netDelay)
        }
    }
    private fun afterFirstFrame(block: () -> Unit) {
        val root = b.root
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                root.post { block() }
                return true
            }
        })
    }
    override fun onResume() {
        super.onResume()
        // fix: возобновить анимации после профиля
        for (a in floaters) if (a.isPaused) a.resume()
        for (a in idle) if (a.isPaused) a.resume()
        if (ready) {
            refresh()
            Profiles.publishStats(this)
        }
    }
    override fun onDestroy() {
        for (a in floaters) a.cancel()
        floaters.clear()
        for (a in idle) a.cancel()
        idle = emptyList()
        super.onDestroy()
    }
    private fun refresh() {
        val list = store.recents()
        adapter.submit(list)
        val empty = list.isEmpty()
        b.layoutEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        b.recyclerRecent.visibility = if (empty) View.GONE else View.VISIBLE
        b.txtRecentCount.visibility = if (empty) View.GONE else View.VISIBLE
        b.txtRecentCount.text = list.size.toString()
        b.txtGreeting.text = greeting()
        b.txtUserName.text = store.userName
        b.txtStatTime.text = Util.formatDuration(store.totalTogetherMs())
        StreakUi.update()
        Avatars.bindMine(b.imgAvatar, store)
        b.cardAdmin.visibility = if (isAdmin()) View.VISIBLE else View.GONE
        b.frameReports.visibility = if (isAdmin()) View.VISIBLE else View.GONE
        if (isAdmin()) Reports.refreshBadge(b.txtReportsBadge)
        updateTutorialHint()
    }
    private fun updateTutorialHint() {
        val seen = store.tutorialSeen()
        b.tutorialBadge.visibility = if (seen) View.GONE else View.VISIBLE
        if (seen) {
            for (a in idle) if (a.target === b.tutorialCard) a.cancel()
            b.tutorialCard.scaleX = 1f
            b.tutorialCard.scaleY = 1f
        }
    }
    private fun greeting(): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return getString(
            when (h) {
                in 5..11 -> R.string.greeting_morning
                in 12..17 -> R.string.greeting_day
                in 18..22 -> R.string.greeting_evening
                else -> R.string.greeting_night
            }
        )
    }
    private fun confirmRemove(video: VideoInfo) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.remove_recent_title)
            .setMessage(getString(R.string.remove_recent_msg, video.name))
            .setPositiveButton(R.string.remove) { _, _ ->
                store.removeRecent(video.hash)
                refresh()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
    private fun playIntro() {
        val dy = dp(24)
        val base = if (intent.getBooleanExtra(AuthActivity.EXTRA_NO_SPLASH, false)) 0L else 3700L
        val views = listOf(
            b.headerRow, b.blockHero, b.cardCreate, b.cardJoin,
            b.cardStatTime, b.cardStatFriends, b.headerRecent,
            b.layoutEmpty, b.recyclerRecent, b.layoutFooter
        )
        views.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dy
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(base + 60L * i)
                .setDuration(420)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }
    private fun startFloating() {
        float(b.glowTop, "translationY", 0f, dp(30), 7000)
        float(b.glowTop, "translationX", 0f, -dp(24), 9000)
        float(b.glowBottom, "translationY", 0f, -dp(30), 8000)
        float(b.glowBottom, "translationX", 0f, dp(30), 10000)
    }
    private fun float(v: View, prop: String, from: Float, to: Float, ms: Long) {
        val a = ObjectAnimator.ofFloat(v, prop, from, to)
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        floaters.add(a)
    }
    private val pickContact = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) uploadContactPhoto(uri) }
    private val pickNewsPhoto = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) NewsDialog.onPhotoPicked(uri) }
    private var contactRef: DatabaseReference? = null
    private var contactListener: ValueEventListener? = null
    private var authListener: FirebaseAuth.AuthStateListener? = null
    private var contactB64: String? = null
    private var shownB64: String? = null
    private fun myUid(): String? = try {
        FirebaseAuth.getInstance().currentUser?.uid
    } catch (e: Exception) {
        null
    }
    private fun isAdmin(): Boolean {
        val u = myUid()
        return ADMIN_UID.isNotEmpty() && u != null && u == ADMIN_UID
    }
    private fun contactPrefs() = getSharedPreferences("rave_contact", MODE_PRIVATE)
    private fun setupContact() {
        b.imgContact.clipToOutline = true
        b.imgContact.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                o.setOval(0, 0, v.width, v.height)
            }
        }
        b.contactAvatar.pressScale(0.9f)
        b.txtContact.pressScale(0.95f)
        b.contactAvatar.setOnClickListener {
            if (isAdmin()) pickContact.launch("image/*")
        }
        b.txtContact.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/captaincolors")))
            } catch (e: Exception) {
            }
        }
        b.txtContact.setOnLongClickListener {
            val u = myUid()
            if (u == null) {
                android.widget.Toast.makeText(this, "uid пока недоступен, подождите", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                try {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("uid", u))
                } catch (e: Exception) {
                }
                android.widget.Toast.makeText(this, "uid: $u", android.widget.Toast.LENGTH_LONG).show()
            }
            true
        }
        contactB64 = contactPrefs().getString("b64", null)
        showContactPhoto()
    }
    private fun startContact() {
        if (!netReady || !visible || contactListener != null) return
        try {
            val ref = FirebaseDatabase.getInstance().getReference("app_config").child("contact_photo")
            val l = object : ValueEventListener {
                override fun onDataChange(s: DataSnapshot) {
                    val v = s.getValue(String::class.java)
                    contactB64 = v
                    contactPrefs().edit().putString("b64", v).apply()
                    showContactPhoto()
                }
                override fun onCancelled(error: DatabaseError) {}
            }
            ref.addValueEventListener(l)
            contactRef = ref
            contactListener = l
            val al = FirebaseAuth.AuthStateListener { showContactPhoto(); runOnUiThread { applyAdminUi() } }
            FirebaseAuth.getInstance().addAuthStateListener(al)
            authListener = al
        } catch (e: Exception) {
        }
    }
    private fun stopContact() {
        try {
            contactListener?.let { contactRef?.removeEventListener(it) }
            authListener?.let { FirebaseAuth.getInstance().removeAuthStateListener(it) }
        } catch (e: Exception) {
        }
        contactListener = null
        contactRef = null
        authListener = null
    }
    private fun showContactPhoto() {
        if (!::b.isInitialized) return
        b.icContactPlus.visibility = View.GONE
        val s = contactB64
        var bmp: android.graphics.Bitmap? = null
        if (!s.isNullOrEmpty() && s.length < 600_000) {
            if (s == shownB64 && b.imgContact.visibility == View.VISIBLE) {
                bmp = null // уже показано
                b.icContactPlus.visibility = View.GONE
                return
            }
            bmp = try {
                val bytes = android.util.Base64.decode(s, android.util.Base64.DEFAULT)
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (e: Throwable) {
                null
            }
        }
        if (bmp != null) {
            b.imgContact.setImageBitmap(bmp)
            b.imgContact.visibility = View.VISIBLE
            shownB64 = s
        } else {
            b.imgContact.setImageDrawable(null)
            b.imgContact.visibility = View.GONE
            shownB64 = null
            b.icContactPlus.visibility = if (isAdmin()) View.VISIBLE else View.GONE
        }
    }
    private fun uploadContactPhoto(uri: android.net.Uri) {
        if (!isAdmin()) return
        try {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 512 && bounds.outHeight / (sample * 2) >= 512) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val src = contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            } ?: return
            val side = minOf(src.width, src.height)
            val square = android.graphics.Bitmap.createBitmap(
                src, (src.width - side) / 2, (src.height - side) / 2, side, side
            )
            val out = android.graphics.Bitmap.createScaledBitmap(square, 256, 256, true)
            val baos = java.io.ByteArrayOutputStream()
            out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, baos)
            val b64 = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
            FirebaseDatabase.getInstance().getReference("app_config").child("contact_photo")
                .setValue(b64)
                .addOnFailureListener {
                    android.widget.Toast.makeText(this, "Не удалось загрузить фото (проверь правила базы)", android.widget.Toast.LENGTH_LONG).show()
                }
            contactB64 = b64
            showContactPhoto()
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, "Не удалось обработать фото", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private var versionRef: DatabaseReference? = null
    private var versionListener: ValueEventListener? = null
    private var versionName: String? = null
    private fun setupFooterExtras() {
        val u = android.graphics.Paint.UNDERLINE_TEXT_FLAG
        b.txtTerms.paintFlags = b.txtTerms.paintFlags or u
        b.txtPrivacy.paintFlags = b.txtPrivacy.paintFlags or u
        b.txtTerms.pressScale(0.95f)
        b.txtPrivacy.pressScale(0.95f)
        b.txtTerms.setOnClickListener { LegalSheet.show(this, LegalSheet.TERMS) }
        b.txtPrivacy.setOnClickListener { LegalSheet.show(this, LegalSheet.PRIVACY) }
        b.txtVersion.setOnClickListener { if (isAdmin()) editVersion() }
        versionName = contactPrefs().getString("ver", null)
        renderVersion()
    }
    private fun renderVersion() {
        if (!::b.isInitialized) return
        val v = versionName?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME
        b.txtVersion.text = "Версия $v"
    }
    private fun startVersion() {
        if (!netReady || !visible || versionListener != null) return
        try {
            val ref = FirebaseDatabase.getInstance().getReference("app_config").child("app_version")
            val l = object : ValueEventListener {
                override fun onDataChange(s: DataSnapshot) {
                    val v = s.getValue(String::class.java)
                    versionName = v
                    contactPrefs().edit().putString("ver", v).apply()
                    renderVersion()
                }
                override fun onCancelled(error: DatabaseError) {}
            }
            ref.addValueEventListener(l)
            versionRef = ref
            versionListener = l
        } catch (e: Exception) {
        }
    }
    private fun stopVersion() {
        try {
            versionListener?.let { versionRef?.removeEventListener(it) }
        } catch (e: Exception) {
        }
        versionListener = null
        versionRef = null
    }
    private fun editVersion() {
        if (!isAdmin()) return
        val input = android.widget.EditText(this).apply {
            setText(versionName ?: BuildConfig.VERSION_NAME)
            setSelectAllOnFocus(true)
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(32))
            hint = "Например 1.2.0"
        }
        val pad = dp(20).toInt()
        val box = android.widget.FrameLayout(this).apply {
            setPadding(pad, dp(8).toInt(), pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Версия приложения")
            .setMessage("Её увидят все пользователи в главном меню.")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) {
                    FirebaseDatabase.getInstance().getReference("app_config").child("app_version")
                        .setValue(v)
                        .addOnFailureListener {
                            android.widget.Toast.makeText(this, "Не удалось сохранить версию (проверь правила базы)", android.widget.Toast.LENGTH_LONG).show()
                        }
                    versionName = v
                    contactPrefs().edit().putString("ver", v).apply()
                    renderVersion()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
    private fun calmForTransition() {
        for (a in floaters) if (a.isStarted && !a.isPaused) a.pause()
        for (a in idle) if (a.isStarted && !a.isPaused) a.pause()
        b.imgAvatar.scaleX = 1f
        b.imgAvatar.scaleY = 1f
        window.exitTransition = null
        window.reenterTransition = null
    }
    private fun applyAdminUi() {
        if (!::b.isInitialized) return
        val adm = isAdmin()
        b.cardAdmin.visibility = if (adm) View.VISIBLE else View.GONE
        b.frameReports.visibility = if (adm) View.VISIBLE else View.GONE
    }
    private fun dp(v: Int): Float = v * resources.displayMetrics.density
    companion object {
        private const val NET_DELAY_MS = 1900L
        private val ADMIN_UID: String = BuildConfig.ADMIN_UID
    }
}
@SuppressLint("ClickableViewAccessibility")
private fun View.pressScale(to: Float = 0.96f) {
    var anim: android.animation.Animator? = null
    fun run(target: Float, ms: Long, interp: android.animation.TimeInterpolator) {
        anim?.cancel()
        anim = ObjectAnimator.ofPropertyValuesHolder(
            this,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, target),
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, target)
        ).apply {
            duration = ms
            interpolator = interp
            start()
        }
    }
    setOnTouchListener { _, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                run(to, 90, DecelerateInterpolator())
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                run(1f, 380, android.view.animation.OvershootInterpolator(3f))
        }
        false
    }
}
