package com.melnikgames.rave
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.firebase.auth.FirebaseAuth
import com.melnikgames.rave.databinding.ActivityProfileBinding
import java.io.File
class ProfileActivity : BaseActivity() {
    override val newYearScreen: Boolean get() = true // NY-THEME
    private lateinit var b: ActivityProfileBinding
    private lateinit var store: Store
    private lateinit var tilt: TiltCard
    private lateinit var fx: ProfileFx
    private val adapter = PartnerAdapter()
    private var lastPartnersCount = -1
    private lateinit var account: GoogleAccountUi
    companion object {
        private const val REQ_AVATAR = 3001
        private const val REQ_BANNER = 3002
        private const val REQ_AVATAR_CROPPED = 3003
        private const val REQ_BANNER_CROPPED = 3004
        private const val REQ_STATUS = 3011
        private const val REQ_STATUS_CROPPED = 3012
        const val EXTRA_UID = "uid"
        const val EXTRA_SCROLL_TO_STATS = "scroll_to_stats"
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(b.root)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val edgeTop = b.profileContent.paddingTop
        val edgeBottom = b.profileContent.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
            b.profileContent.setPadding(
                b.profileContent.paddingLeft,
                edgeTop + bars.top,
                b.profileContent.paddingRight,
                edgeBottom + maxOf(bars.bottom, ime.bottom)
            )
            insets
        }
        store = Store(this)
        adapter.onDelete = { confirmRemoveFriend(it) }
        tilt = TiltCard(this, b.statsCard)
        if (intent.getStringExtra(EXTRA_UID) == null) b.cardBanner.alpha = 0f
        b.recyclerPartners.layoutManager = LinearLayoutManager(this)
        b.recyclerPartners.adapter = adapter
        if (intent.getStringExtra(EXTRA_UID) == null) {
            setupStatusRow()
            AboutUi.bindMine(this, b.cardName)
        }
        if (savedInstanceState == null) {
            val content = b.profileContent
            val dy = 24f * resources.displayMetrics.density
            for (i in 0 until content.childCount) {
                val v = content.getChildAt(i)
                var avHolds = v === b.imgAvatar
                var avParent: android.view.ViewParent? = b.imgAvatar.parent
                while (avParent != null) {
                    if (avParent === v) avHolds = true
                    avParent = avParent.parent
                }
                if (avHolds || (v === b.cardBanner && intent.getStringExtra(EXTRA_UID) == null)) continue
                v.alpha = 0f
                v.translationY = dy
                v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(50L * i)
                    .setDuration(380)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }
        val viewUid = intent.getStringExtra(EXTRA_UID)
        val isMine = viewUid == null
        fx = ProfileFx(b, isMine)
        account = GoogleAccountUi(this, b, isMine)
        if (isMine) {
            ProfileThemes.bind(this, b.themeRow)
        } else {
            b.themeRow.visibility = View.GONE
        }
        if (isMine) {
            if (savedInstanceState == null) {
                b.inputName.setText(store.userName)
            }
            showMyName()
        }
        if (!isMine) setupReadOnly(viewUid!!)
        b.root.postDelayed({ finishEnter() }, if (isMine) 1500L else 150L)
        b.btnBack.setOnClickListener { finishAfterTransition() }
        if (isMine) {
            b.imgAvatar.transitionName = "nearly_avatar"
            val sharedSet = android.transition.TransitionSet()
            sharedSet.addTransition(android.transition.ChangeBounds())
            sharedSet.addTransition(android.transition.ChangeTransform())
            sharedSet.addTransition(android.transition.ChangeClipBounds())
            sharedSet.addTransition(android.transition.ChangeImageTransform())
            sharedSet.duration = 420
            sharedSet.interpolator = android.view.animation.DecelerateInterpolator(1.4f)
            window.sharedElementEnterTransition = sharedSet
            window.sharedElementReturnTransition = sharedSet
            val fadeIn = android.transition.Fade()
            fadeIn.duration = 320
            fadeIn.excludeTarget(android.R.id.statusBarBackground, true)
            fadeIn.excludeTarget(android.R.id.navigationBarBackground, true)
            window.enterTransition = fadeIn
            val fadeOut = android.transition.Fade()
            fadeOut.duration = 280
            fadeOut.excludeTarget(android.R.id.statusBarBackground, true)
            fadeOut.excludeTarget(android.R.id.navigationBarBackground, true)
            window.returnTransition = fadeOut
            window.allowEnterTransitionOverlap = true
            window.allowReturnTransitionOverlap = true
            postponeEnterTransition()
            val avView = b.imgAvatar
            avView.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    avView.viewTreeObserver.removeOnPreDrawListener(this)
                    startPostponedEnterTransition()
                    avView.postDelayed({ finishEnter() }, 520L)
                    return true
                }
            })
        }
        b.btnSaveName.setOnClickListener { saveName() }
        CharCounter.attach(b.layoutName, b.inputName, 20)
        b.btnChangeAvatar.setOnClickListener { pickAvatar() }
        b.btnChangeBanner.setOnClickListener { pickBanner() }
        if (isMine) {
            b.imgBanner.setOnClickListener { pickBanner() }
            b.imgAvatar.setOnClickListener { pickAvatar() }
        }
        scrollToStatsIfRequested()
        b.btnRemoveAvatar.setOnClickListener {
            Avatars.deleteMine(this)
            Profiles.publishMine(this)
            refreshAvatar()
            toast("Фото удалено")
        }
        b.btnRemoveBanner.setOnClickListener {
            Banners.deleteMine(this)
            Profiles.publishMine(this)
            refreshBanner()
            toast("Баннер удалён")
        }
    }
    private var enterDone = false
    private val enterTasks = ArrayList<Runnable>()
    private fun runAfterEnter(r: Runnable) {
        if (enterDone) b.root.post(r) else enterTasks.add(r)
    }
    private fun finishEnter() {
        if (enterDone) return
        enterDone = true
        val tasks = ArrayList(enterTasks)
        enterTasks.clear()
        if (isFinishing || isDestroyed) return
        for (r in tasks) r.run()
    }
    private val spinStartRunnable = Runnable { tilt.startAutoSpin() }
    private val spinStopRunnable = Runnable { tilt.stopAutoSpin() }
    private fun scrollToStatsIfRequested() {
        if (!intent.getBooleanExtra(EXTRA_SCROLL_TO_STATS, false)) return
        b.root.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            val target = b.statsCard
            if (target.visibility != View.VISIBLE) return@postDelayed
            val y = (target.top - 40 * resources.displayMetrics.density).toInt().coerceAtLeast(0)
            b.scrollProfile.smoothScrollTo(0, y)
        }, 0)
    }
    private fun scheduleAutoSpinIfRequested() {
        if (!intent.getBooleanExtra(EXTRA_SCROLL_TO_STATS, false)) return
        intent.removeExtra(EXTRA_SCROLL_TO_STATS)
        b.statsCard.post(spinStartRunnable)
    }
    private fun cancelAutoSpinCallbacks() {
        b.statsCard.removeCallbacks(spinStartRunnable)
        b.statsCard.removeCallbacks(spinStopRunnable)
    }
    fun showMyName() {
        b.txtProfileName.visibility = View.VISIBLE
        AdminCrown.set(b.txtProfileName, store.userName, FirebaseAuth.getInstance().currentUser?.uid)
    }
    private fun setupReadOnly(uid: String) {
        b.cardName.visibility = View.GONE
        b.txtEditHint.visibility = View.GONE
        b.btnSaveName.visibility = View.GONE
        b.layoutName.visibility = View.GONE
        b.btnChangeAvatar.visibility = View.GONE
        b.btnRemoveAvatar.visibility = View.GONE
        b.btnChangeBanner.visibility = View.GONE
        b.btnRemoveBanner.visibility = View.GONE
        b.txtPartnersCount.visibility = View.GONE
        b.txtNoPartners.visibility = View.GONE
        b.recyclerPartners.visibility = View.GONE
        b.txtPartnersTitle.visibility = View.GONE
        val shared = store.partners().firstOrNull { it.uid == uid }
        b.txtProfileName.visibility = View.VISIBLE
        AdminCrown.set(b.txtProfileName, shared?.name ?: "", uid)
        if (shared != null) {
            b.statsCard.visibility = View.VISIBLE
            b.txtTogetherCaption.visibility = View.VISIBLE
            b.txtTotal.visibility = View.VISIBLE
            b.txtTotal.text = Util.formatDuration(shared.ms)
        } else {
            b.statsCard.visibility = View.GONE
        }
        val friendAdapter = FriendStatsAdapter(FirebaseAuth.getInstance().currentUser?.uid)
        Profiles.invalidate(uid)
        Profiles.get(uid) { prof ->
            if (isDestroyed) return@get
            b.inputName.setText(prof.name)
            if (prof.name.isNotEmpty()) AdminCrown.set(b.txtProfileName, prof.name, uid)
            AboutUi.show(AboutUi.under(b.cardName), prof.about)
            if (prof.avatar != null) {
                b.imgAvatar.setImageDrawable(Avatars.circle(this, prof.avatar))
            } else {
                b.imgAvatar.setImageDrawable(Avatars.initials(this, prof.name, uid))
            }
            if (prof.banner != null) {
                b.imgBanner.setImageBitmap(prof.banner)
            } else {
                b.imgBanner.setImageDrawable(null)
            }
            b.txtPartnersTitle.visibility = View.VISIBLE
            if (prof.stats.isNotEmpty()) {
                friendAdapter.submit(prof.stats)
                b.recyclerPartners.adapter = friendAdapter
                b.recyclerPartners.visibility = View.VISIBLE
                b.recyclerPartners.scheduleLayoutAnimation()
                b.txtNoPartners.visibility = View.GONE
                b.txtPartnersTitle.text = if (prof.totalMs > 0L) {
                    "С кем смотрит · " + Util.formatDuration(prof.totalMs)
                } else {
                    "С кем смотрит"
                }
            } else {
                b.txtPartnersTitle.text = "С кем смотрит"
                b.txtNoPartners.text =
                    "Пока нет данных о просмотрах друга. Они появятся, когда он откроет Nearly."
                b.txtNoPartners.visibility = View.VISIBLE
            }
        }
    }
    private var bannerIntroDone = false

    private fun playBannerIntro() {
        val card = b.cardBanner
        card.post {
            val av = IntArray(2)
            val cd = IntArray(2)
            b.imgAvatar.getLocationOnScreen(av)
            card.getLocationOnScreen(cd)
            val dx = (av[0] + b.imgAvatar.width / 2f) - (cd[0] + card.width / 2f)
            val dy = (av[1] + b.imgAvatar.height / 2f) - (cd[1] + card.height / 2f)
            card.animate().cancel()
            card.alpha = 0f
            card.scaleX = 0.97f
            card.scaleY = 0.97f
            card.translationX = 0f
            card.translationY = 12f * resources.displayMetrics.density
            card.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .translationX(0f).translationY(0f)
                .setDuration(420L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .start()
        }
    }

    override fun onResume() {
        super.onResume()
        tilt.start()
        scheduleAutoSpinIfRequested()
        account.refresh()
        val mine = intent.getStringExtra(EXTRA_UID) == null
        if (mine) {
            refreshAvatar()
            refreshStats()
        }
        runAfterEnter(Runnable {
            fx.start()
            if (mine) {
                refreshBanner()
                if (!bannerIntroDone) { bannerIntroDone = true; playBannerIntro() }
                Profiles.publishStats(this)
            }
        })
    }
    override fun onPause() {
        cancelAutoSpinCallbacks()
        tilt.stop()
        fx.stop()
        super.onPause()
    }
    override fun onDestroy() {
        fx.release()
        super.onDestroy()
    }
    fun refreshAvatar() {
        Avatars.bindMine(b.imgAvatar, store)
        b.btnRemoveAvatar.visibility =
            if (File(filesDir, "avatar.jpg").exists()) View.VISIBLE else View.GONE
    }
    fun refreshBanner() {
        Banners.bindMine(b.imgBanner)
        b.btnRemoveBanner.visibility =
            if (File(filesDir, "banner.jpg").exists()) View.VISIBLE else View.GONE
    }
    fun refreshStats() {
        val list = store.partners().sortedByDescending { it.ms }
        b.txtTotal.text = Util.formatDuration(store.totalTogetherMs())
        b.txtPartnersCount.text = "Друзей: " + list.size
        adapter.submit(list)
        if (list.size != lastPartnersCount) {
            lastPartnersCount = list.size
            if (list.isNotEmpty()) b.recyclerPartners.scheduleLayoutAnimation()
        }
        b.txtNoPartners.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }
    private fun saveName() {
        val name = (b.inputName.text?.toString() ?: "").trim().take(20)
        if (name.isEmpty()) {
            b.layoutName.error = "Введи имя"
            return
        }
        b.layoutName.error = null
        store.userName = name
        showMyName()
        Profiles.publishMine(this)
        refreshAvatar()
        toast("Имя сохранено")
    }
    private fun pickImage(requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        startActivityForResult(intent, requestCode)
    }
    private fun pickAvatar() = pickImage(REQ_AVATAR)
    private fun confirmRemoveFriend(p: Partner) {
        if (isFinishing || isDestroyed) return
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Удалить друга?")
            .setMessage("«" + p.name + "» исчезнет из списка, а общее время уменьшится на " +
                Util.formatDuration(p.ms) + ".")
            .setPositiveButton("Удалить") { _, _ ->
                store.removeFriend(p.uid)
                Profiles.publishStats(this)
                refreshStats()
                toast("Друг удалён")
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
    private fun pickBanner() = pickImage(REQ_BANNER)
    private var statusSlot: android.widget.ImageView? = null
    private var statusRemove: android.widget.TextView? = null
    private fun setupStatusRow() {
        val me = FirebaseAuth.getInstance().currentUser?.uid
        if (me == null) return
        val host = b.btnChangeAvatar.parent as? android.widget.LinearLayout ?: return
        val outer = host.parent as? android.widget.LinearLayout ?: return
        val d = resources.displayMetrics.density
        val row = android.widget.LinearLayout(this)
        row.orientation = android.widget.LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        val slot = android.widget.ImageView(this)
        slot.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        val ring = android.graphics.drawable.GradientDrawable()
        ring.shape = android.graphics.drawable.GradientDrawable.OVAL
        ring.setColor(0x14FFFFFF)
        ring.setStroke((1 * d).toInt().coerceAtLeast(1), 0x33FFFFFF)
        slot.background = ring
        slot.contentDescription = "Статус"
        row.addView(slot, android.widget.LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt()))
        val label = android.widget.TextView(this)
        label.text = "Статус"
        label.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.nm_text))
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
        val llp = android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        llp.marginStart = (12 * d).toInt()
        row.addView(label, llp)
        val rm = android.widget.TextView(this)
        rm.text = "Убрать"
        rm.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.nm_danger))
        rm.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        rm.setPadding((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
        rm.visibility = View.GONE
        rm.setOnClickListener {
            Statuses.removeMine(this) { ok ->
                if (isDestroyed) return@removeMine
                if (ok) {
                    renderStatusRow(null)
                    showMyName()
                    toast("Статус удалён")
                } else {
                    toast("Не удалось удалить статус")
                }
            }
        }
        row.addView(rm, android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        slot.setOnClickListener { pickImage(REQ_STATUS) }
        label.setOnClickListener { pickImage(REQ_STATUS) }
        val lp = android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.gravity = android.view.Gravity.CENTER_HORIZONTAL
        lp.topMargin = (8 * d).toInt()
        outer.addView(row, outer.indexOfChild(host) + 1, lp)
        statusSlot = slot
        statusRemove = rm
        renderStatusRow(null)
        Profiles.get(me) { p ->
            if (!isDestroyed) renderStatusRow(p.status)
        }
    }
    private fun renderStatusRow(bmp: android.graphics.Bitmap?) {
        val slot = statusSlot ?: return
        val d = resources.displayMetrics.density
        if (bmp != null) {
            slot.setPadding(0, 0, 0, 0)
            slot.setImageDrawable(Avatars.circle(this, bmp))
        } else {
            val p = (10 * d).toInt()
            slot.setPadding(p, p, p, p)
            slot.setImageResource(R.drawable.ic_status_empty)
        }
        statusRemove?.visibility = if (bmp != null) View.VISIBLE else View.GONE
    }
    private fun handleStatusCropped(uri: android.net.Uri) {
        toast("Загружаем статус…")
        val app = applicationContext
        Thread {
            val bytes = Statuses.process(app, uri)
            Handler(Looper.getMainLooper()).post {
                if (bytes == null) {
                    if (!isDestroyed) toast("Не удалось загрузить это фото")
                    return@post
                }
                Statuses.saveMine(app, bytes) { bmp ->
                    if (isDestroyed) return@saveMine
                    if (bmp == null) {
                        toast("Не удалось сохранить статус: " + Statuses.lastError)
                    } else {
                        renderStatusRow(bmp)
                        showMyName()
                        toast("Статус обновлён")
                    }
                }
            }
        }.start()
    }
    private fun startCrop(uri: android.net.Uri, aw: Int, ah: Int, req: Int) {
        val i = Intent(this, CropActivity::class.java)
        i.data = uri
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.putExtra("aw", aw)
        i.putExtra("ah", ah)
        startActivityForResult(i, req)
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (account.handleResult(requestCode, resultCode, data)) return
        if (resultCode != RESULT_OK) return
        val uri = data?.getStringExtra("cropPath")?.let { android.net.Uri.fromFile(java.io.File(it)) } ?: data?.data ?: return
        when (requestCode) {
            REQ_AVATAR -> startCrop(uri, 1, 1, REQ_AVATAR_CROPPED)
            REQ_BANNER -> startCrop(uri, 3, 1, REQ_BANNER_CROPPED)
            REQ_STATUS -> startCrop(uri, 1, 1, REQ_STATUS_CROPPED)
            REQ_STATUS_CROPPED -> handleStatusCropped(uri)
            REQ_AVATAR_CROPPED -> {
                toast("Обрабатываем фото…")
                val app = applicationContext
                Thread {
                    val bytes = Avatars.process(app, uri)
                    Handler(Looper.getMainLooper()).post {
                        if (bytes == null) {
                            if (!isDestroyed) toast("Не удалось загрузить это фото")
                        } else {
                            Avatars.saveMine(app, bytes)
                            Profiles.publishMine(app)
                            if (!isDestroyed) {
                                refreshAvatar()
                                toast("Фото обновлено")
                            }
                        }
                    }
                }.start()
            }
            REQ_BANNER_CROPPED -> {
                toast("Обрабатываем баннер…")
                val app = applicationContext
                Thread {
                    val bytes = Banners.process(app, uri)
                    Handler(Looper.getMainLooper()).post {
                        if (bytes == null) {
                            if (!isDestroyed) toast("Не удалось загрузить баннер")
                        } else {
                            Banners.saveMine(app, bytes)
                            Profiles.publishMine(app)
                            if (!isDestroyed) {
                                refreshBanner()
                                toast("Баннер обновлён")
                            }
                        }
                    }
                }.start()
            }
        }
    }
}
