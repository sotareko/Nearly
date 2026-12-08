package com.melnikgames.rave
import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.transition.ChangeBounds
import android.transition.TransitionManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.TextView
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.animation.AccelerateInterpolator
import android.animation.AnimatorSet
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import androidx.core.graphics.ColorUtils
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener
import com.melnikgames.rave.databinding.ActivityJoinBinding
class JoinActivity : BaseActivity() {
    override val newYearScreen: Boolean get() = true // NY-THEME
    private lateinit var b: ActivityJoinBinding
    private lateinit var store: Store
    private var meta: RoomMeta? = null
    private var roomCode: String = ""
    private var roomSize: Long = 0L
    private var roomVideoUrl: String = ""
    private var roomVariants: List<CloudPublisher.Variant> = emptyList()
    private var cloudXfer: VideoTransfer.Handle? = null
    private var cloudDlg: TransferDialog? = null
    private lateinit var roomCards: RoomCards
    private lateinit var recentCards: RoomCards
    private var roomsRef: DatabaseReference? = null
    private var roomsListener: ValueEventListener? = null
    private var myCodes: Set<String> = emptySet()
    private var contentRoot: ViewGroup? = null
    private lateinit var listHost: FrameLayout
    private lateinit var tabsBar: View
    private lateinit var tabInd: View
    private lateinit var paneMine: LinearLayout
    private lateinit var paneRecent: LinearLayout
    private lateinit var recentEmpty: TextView
    private val tabViews = ArrayList<TextView>()
    private var currentTab = 0
    private var tabW = 0
    private var switching = false
    private var heightAnim: ValueAnimator? = null
    private var tabAnim: Animator? = null
    private var skeleton: View? = null
    private var roomsLoaded = false
    private val skeletonAnims = ArrayList<Animator>()
    private var recentLoaded = false
    private val loops = ArrayList<Animator>()
    private var connectPulse: Animator? = null
    private var foundDotAnim: Animator? = null
    private var loading = false
    private var titleShader: LinearGradient? = null
    private var titleShaderW = 0f
    private val titleMatrix = Matrix()
    companion object {
        private const val REQ_PICK = 2001
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityJoinBinding.inflate(layoutInflater)
        setContentView(b.root)
        setupEdgeToEdge()
        store = Store(this); b.layoutCode.clipChildren = false; (b.layoutCode.getChildAt(0) as? ViewGroup)?.clipChildren = false
        roomCards = RoomCards(
            container = b.roomsContainer,
            onOpen = { code ->
                b.inputCode.setText(code.uppercase())
                connect()
            },
            onDelete = { code -> confirmDelete(code) },
            canDelete = { true }
        )
        recentCards = RoomCards(
            container = b.recentRoomsContainer,
            onOpen = { code ->
                b.inputCode.setText(code.uppercase())
                connect()
            },
            onDelete = { },
            canDelete = { false }
        )
        setupTabs(savedInstanceState)
        setupSkeleton()
        b.btnBack.setOnClickListener { finish() }
        b.btnConnect.setOnClickListener { connect() }
        b.btnPick.setOnClickListener { pick() }
        b.inputCode.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                connect()
                true
            } else {
                false
            }
        }
        setupInteractions()
        if (savedInstanceState != null) {
            val hash = savedInstanceState.getString("m_hash")
            if (hash != null) {
                val m = RoomMeta(
                    hash,
                    savedInstanceState.getString("m_name") ?: "",
                    savedInstanceState.getLong("m_dur"),
                    ""
                )
                meta = m
                roomCode = savedInstanceState.getString("m_code") ?: ""
                roomSize = savedInstanceState.getLong("m_size")
                roomVideoUrl = savedInstanceState.getString("m_url") ?: ""
                showRoomCard(m, animate = false)
            }
        } else {
            playEntrance()
            handleIntent(intent)
        }
    }
    override fun onStart() {
        super.onStart()
        for (a in loops) if (a.isPaused) a.resume()
        startRoomsWatch()
        roomCards.startAll()
        recentCards.startAll()
        renderRecentRooms()
    }
    override fun onStop() {
        super.onStop()
        stopRoomsWatch()
        roomCards.stopAll()
        recentCards.stopAll()
        for (a in loops) if (a.isStarted && !a.isPaused) a.pause()
    }
    override fun onDestroy() {
        if (isFinishing) cloudXfer?.cancel()
        DownloadService.detach()
        cloudDlg?.dismiss()
        cloudDlg = null
        roomCards.stopAll()
        recentCards.stopAll()
        for (a in ArrayList(loops)) a.cancel()
        loops.clear()
        skeletonAnims.clear()
        super.onDestroy()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", currentTab)
        meta?.let {
            outState.putString("m_hash", it.videoHash)
            outState.putString("m_name", it.videoName)
            outState.putLong("m_dur", it.durationMs)
            outState.putString("m_code", roomCode)
            outState.putLong("m_size", roomSize)
            outState.putString("m_url", roomVideoUrl)
        }
    }
    private fun handleIntent(i: Intent?) {
        val data = i?.data ?: return
        val code = data.lastPathSegment ?: return
        if (code.length == 6) {
            b.inputCode.setText(code.uppercase())
            connect()
        }
    }
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun setupEdgeToEdge() {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        b.root.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        b.root.setOnApplyWindowInsetsListener { _, ins ->
            b.scroll.setPadding(0, ins.systemWindowInsetTop, 0, ins.systemWindowInsetBottom)
            ins
        }
        b.root.requestApplyInsets()
    }
    private fun <T : ValueAnimator> loop(a: T, reverse: Boolean = true): T {
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = if (reverse) ValueAnimator.REVERSE else ValueAnimator.RESTART
        loops.add(a)
        a.start()
        return a
    }
    private fun stopLoop(a: Animator?) {
        if (a == null) return
        a.cancel()
        loops.remove(a)
    }
    private fun reveal(v: View, delay: Long, dy: Float = dp(26f), dx: Float = 0f) {
        v.alpha = 0f
        v.translationY = dy
        val p = v.animate().alpha(1f).translationY(0f)
        if (dx != 0f) {
            v.translationX = dx
            p.translationX(0f)
        }
        p.setStartDelay(delay)
            .setDuration(560)
            .setInterpolator(DecelerateInterpolator(1.8f))
            .start()
    }
    private fun popView(v: View, s: Float = 1.08f) {
        v.animate().cancel()
        v.scaleX = s
        v.scaleY = s
        v.animate().scaleX(1f).scaleY(1f).setDuration(280)
            .setInterpolator(OvershootInterpolator(3f)).start()
    }
    private fun shake(v: View) {
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val a = dp(10f)
        ObjectAnimator.ofFloat(
            v, View.TRANSLATION_X,
            0f, -a, a, -a * 0.7f, a * 0.7f, -a * 0.4f, a * 0.4f, 0f
        ).apply {
            duration = 460
            interpolator = LinearInterpolator()
            start()
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun pressEffect(
        v: View,
        depth: Float = 0.96f,
        onDown: (() -> Unit)? = null,
        onUp: (() -> Unit)? = null
    ) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onDown?.invoke()
                    view.animate().cancel()
                    view.animate().scaleX(depth).scaleY(depth).setDuration(90)
                        .setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().cancel()
                    view.animate().scaleX(1f).scaleY(1f).setDuration(340)
                        .setInterpolator(OvershootInterpolator(3f))
                        .withEndAction { if (!isDestroyed) onUp?.invoke() }
                        .start()
                }
            }
            false
        }
    }
    private fun smoothLayout() {
        val root = contentRoot ?: return
        val t = ChangeBounds().apply {
            duration = 320
            interpolator = DecelerateInterpolator(1.6f)
            excludeTarget(listHost, true)
            excludeChildren(listHost, true)
        }
        TransitionManager.beginDelayedTransition(root, t)
    }
    private fun showFade(v: View) {
        if (v.visibility == View.VISIBLE) return
        v.alpha = 0f
        v.visibility = View.VISIBLE
        v.animate().alpha(1f).setDuration(320).start()
    }
    private fun playEntrance() {
        val hero = b.heroBox
        hero.alpha = 0f
        hero.scaleX = 0.3f
        hero.scaleY = 0.3f
        hero.rotation = -100f
        hero.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(0f)
            .setStartDelay(120).setDuration(950)
            .setInterpolator(OvershootInterpolator(1.5f))
            .start()
        b.keyView.kick(1.8f)
        reveal(b.btnBack, 0, 0f, -dp(24f))
        reveal(b.txtJoinBig, 380)
        reveal(b.txtJoinHint, 480)
        reveal(b.layoutCode, 580, dp(34f))
        reveal(b.btnConnect, 700, dp(34f))
        reveal(tabsBar, 820)
        skeleton?.let { reveal(it, 900) }
    }
    private fun startIdleAnimations() {
        val ai = AccelerateDecelerateInterpolator()
        loop(ObjectAnimator.ofPropertyValuesHolder(
            b.orbPink,
            PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, dp(56f)),
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.22f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.22f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.75f, 1f)
        ).apply { duration = 6800; interpolator = ai })
        loop(ObjectAnimator.ofPropertyValuesHolder(
            b.orbPurple,
            PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, -dp(60f)),
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1.15f, 0.92f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.15f, 0.92f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.7f)
        ).apply { duration = 8200; interpolator = ai })
        loop(ObjectAnimator.ofFloat(b.heroBox, View.TRANSLATION_Y, 0f, -dp(9f))
            .apply { duration = 2600; interpolator = ai })
        loop(ObjectAnimator.ofPropertyValuesHolder(
            b.heroOrb,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.95f, 1.18f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.95f, 1.18f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.7f, 1f)
        ).apply { duration = 2900; interpolator = ai })
        b.heroCard.cameraDistance = 9000f * resources.displayMetrics.density
        loop(ObjectAnimator.ofFloat(b.heroCard, View.ROTATION_Y, -16f, 16f)
            .apply { duration = 4200; interpolator = ai })
        loop(ObjectAnimator.ofFloat(b.heroCard, View.ROTATION_X, 9f, -9f)
            .apply { duration = 5300; interpolator = ai })
        loop(ObjectAnimator.ofFloat(b.heroCard, View.ROTATION, -3f, 3f)
            .apply { duration = 6100; interpolator = ai })
    }
    private fun startTitleShimmer() {
        val tv = b.txtJoinBig
        val base = ContextCompat.getColor(this, R.color.nm_text)
        val hi = 0xFFF9A8D4.toInt()
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4800
            interpolator = LinearInterpolator()
        }
        anim.addUpdateListener { va ->
            val w = tv.width.toFloat()
            if (w <= 0f) return@addUpdateListener
            val band = w * 0.55f
            val cur = titleShader
            val sh: LinearGradient
            if (cur == null || titleShaderW != w) {
                sh = LinearGradient(
                    0f, 0f, band, 0f,
                    intArrayOf(base, hi, base),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                titleShader = sh
                titleShaderW = w
                tv.paint.shader = sh
            } else {
                sh = cur
            }
            val f = va.animatedValue as Float
            val sweep = (f / 0.6f).coerceAtMost(1f)
            titleMatrix.setTranslate(-band + (w + band) * sweep, 0f)
            sh.setLocalMatrix(titleMatrix)
            tv.invalidate()
        }
        loop(anim, reverse = false)
    }
    private fun setupInteractions() {
        pressEffect(b.btnBack, 0.86f)
        pressEffect(b.btnPick, 0.96f)
        pressEffect(
            b.btnConnect, 0.96f,
            onDown = { stopConnectPulse(false) },
            onUp = { updateConnectPulse() }
        )
        val prevFocus = b.inputCode.onFocusChangeListener
        b.inputCode.setOnFocusChangeListener { v, hasFocus ->
            prevFocus?.onFocusChange(v, hasFocus)
            val s = 1f
            b.layoutCode.animate().scaleX(s).scaleY(s).setDuration(240)
                .setInterpolator(OvershootInterpolator(2f)).start()
        }
        b.inputCode.addTextChangedListener(object : TextWatcher {
            private var prevLen = 0
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {
                prevLen = s?.length ?: 0
            }
            override fun onTextChanged(s: CharSequence?, st: Int, bf: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val len = s?.length ?: 0
                if (len > 0 && b.layoutCode.error != null) b.layoutCode.error = null
                updateConnectPulse()
            }
        })
        b.scroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val sy = scrollY.toFloat()
            b.orbPink.translationY = -sy * 0.35f
            b.orbPurple.translationY = -sy * 0.20f
            b.particles.setScroll(sy)
        }
    }
    private fun updateConnectPulse() {
        if (true) return
        val ready = !loading && (b.inputCode.text?.length ?: 0) == 6
        if (ready) {
            if (connectPulse == null) {
                connectPulse = loop(
                    ObjectAnimator.ofPropertyValuesHolder(
                        b.btnConnect,
                        PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.045f),
                        PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.045f)
                    ).apply {
                        duration = 650
                        interpolator = AccelerateDecelerateInterpolator()
                    }
                )
            }
        } else {
            stopConnectPulse(true)
        }
    }
    private fun stopConnectPulse(settle: Boolean) {
        val had = connectPulse != null
        stopLoop(connectPulse)
        connectPulse = null
        if (had && settle) {
            b.btnConnect.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }
    }
    private fun renderRecentRooms() {
        val filtered = store.recentRooms().filter { it.code !in myCodes }
        setTabLabel(1, getString(R.string.tab_recent), filtered.size, recentLoaded)
        recentLoaded = true
        if (filtered.isEmpty()) {
            recentCards.submit(emptyList(), cascade = false)
            b.recentRoomsContainer.visibility = View.GONE
            showFade(recentEmpty)
            return
        }
        recentEmpty.visibility = View.GONE
        b.recentRoomsContainer.visibility = View.VISIBLE
        val items = filtered.map { r ->
            RoomListItem(
                code = r.code,
                videoName = r.videoName,
                durationMs = r.durationMs,
                createdBy = "",
                online = 0L
            )
        }
        recentCards.submit(items, cascade = false)
    }
    private fun detach(v: View) {
        (v.parent as? ViewGroup)?.removeView(v)
    }
    private fun setupTabs(saved: Bundle?) {
        val d = resources.displayMetrics.density
        val parent = b.roomsContainer.parent as LinearLayout
        contentRoot = parent
        val ref = b.roomsContainer.layoutParams as LinearLayout.LayoutParams
        val emptyLp = b.txtRoomsEmpty.layoutParams as? LinearLayout.LayoutParams
        val base = ContextCompat.getColor(this, R.color.nm_text)
        val pad = (4 * d).toInt()
        val matchW = ViewGroup.LayoutParams.MATCH_PARENT
        val wrapH = ViewGroup.LayoutParams.WRAP_CONTENT
        val anchor: View = if (b.txtRoomsTitle.parent === parent) b.txtRoomsTitle else b.roomsContainer
        val at = parent.indexOfChild(anchor)
        val bar = FrameLayout(this)
        bar.background = GradientDrawable().apply {
            cornerRadius = 14 * d
            setColor(if (NewYearTheme.isOn(this@JoinActivity)) glassFill(true) else if (HalloweenTheme.isOn(this@JoinActivity)) hwGlassFill(true) else 0xFF16191C.toInt())
        }
        val ind = View(this)
        ind.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF4CC2A1.toInt(), 0xFF4CC2A1.toInt())
        ).apply { cornerRadius = 11 * d }
        bar.addView(ind, FrameLayout.LayoutParams(0, matchW).apply { setMargins(pad, pad, pad, pad) })
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(pad, pad, pad, pad)
        for (k in 0..1) {
            val tv = TextView(this)
            tv.gravity = Gravity.CENTER
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            tv.setTypeface(null, Typeface.BOLD)
            tv.text = getString(if (k == 0) R.string.tab_mine else R.string.tab_recent)
            tv.setTextColor(ColorUtils.setAlphaComponent(base, 170))
            tv.setOnClickListener { selectTab(k, true) }
            pressEffect(tv, 0.94f)
            row.addView(tv, LinearLayout.LayoutParams(0, matchW, 1f))
            tabViews.add(tv)
        }
        bar.addView(row, FrameLayout.LayoutParams(matchW, matchW))
        bar.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = (r - l - 2 * pad) / 2
            if (w > 0 && w != tabW) {
                tabW = w
                ind.layoutParams.width = w
                ind.requestLayout()
                ind.translationX = (w * currentTab).toFloat()
            }
        }
        val host = FrameLayout(this)
        val mine = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        host.addView(mine, FrameLayout.LayoutParams(matchW, wrapH))
        host.addView(rec, FrameLayout.LayoutParams(matchW, wrapH))
        val empty = TextView(this)
        empty.text = getString(R.string.recent_rooms_empty)
        empty.setTextColor(b.txtRoomsEmpty.currentTextColor)
        empty.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, b.txtRoomsEmpty.textSize)
        empty.typeface = b.txtRoomsEmpty.typeface
        empty.visibility = View.GONE
        empty.layoutParams = LinearLayout.LayoutParams(matchW, wrapH).apply {
            topMargin = emptyLp?.topMargin ?: (10 * d).toInt()
            leftMargin = emptyLp?.leftMargin ?: 0
            rightMargin = emptyLp?.rightMargin ?: 0
        }
        parent.addView(bar, at, LinearLayout.LayoutParams(matchW, (46 * d).toInt()).apply {
            topMargin = (14 * d).toInt()
            leftMargin = ref.leftMargin
            rightMargin = ref.rightMargin
        })
        parent.addView(host, at + 1, LinearLayout.LayoutParams(matchW, wrapH))
        detach(b.txtRoomsEmpty); mine.addView(b.txtRoomsEmpty)
        detach(b.roomsContainer); mine.addView(b.roomsContainer)
        rec.addView(empty)
        detach(b.recentRoomsContainer); rec.addView(b.recentRoomsContainer)
        b.txtRoomsTitle.visibility = View.GONE
        b.txtRecentRoomsTitle.visibility = View.GONE
        tabsBar = bar
        tabInd = ind
        listHost = host
        paneMine = mine
        paneRecent = rec
        recentEmpty = empty
        selectTab(saved?.getInt("tab", 0) ?: 0, false)
    }
    private fun setTabLabel(i: Int, label: String, n: Int, pop: Boolean) {
        if (i >= tabViews.size) return
        val tv = tabViews[i]
        val t = if (n > 0) label + " · " + n else label
        if (tv.text.toString() == t) return
        tv.text = t
        if (pop) popView(tv, 1.12f)
    }
    private fun applyPanes(i: Int) {
        paneMine.visibility = if (i == 0) View.VISIBLE else View.GONE
        paneRecent.visibility = if (i == 1) View.VISIBLE else View.GONE
        paneMine.alpha = 1f; paneMine.translationX = 0f
        paneRecent.alpha = 1f; paneRecent.translationX = 0f
        val lp = listHost.layoutParams
        if (lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            listHost.layoutParams = lp
        }
    }
    private fun styleTabs(sel: Int, animate: Boolean) {
        val base = ContextCompat.getColor(this, R.color.nm_text)
        val act = 0xFF08201A.toInt()
        val inact = ColorUtils.setAlphaComponent(base, 170)
        val ev = ArgbEvaluator()
        for (k in 0 until tabViews.size) {
            val tv = tabViews[k]
            val to = if (k == sel) act else inact
            if (!animate) {
                tv.setTextColor(to)
            } else {
                val s = tv.currentTextColor
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 260
                    addUpdateListener { a -> tv.setTextColor(ev.evaluate(a.animatedFraction, s, to) as Int) }
                    start()
                }
            }
        }
    }
    private fun selectTab(i: Int, animate: Boolean) {
        val from = currentTab
        if (animate && i == from) return
        heightAnim?.cancel()
        tabAnim?.cancel()
        tabInd.scaleX = 1f
        paneMine.animate().cancel()
        paneRecent.animate().cancel()
        if (switching) applyPanes(from)
        switching = false
        currentTab = i
        styleTabs(i, animate)
        val target = (tabW * i).toFloat()
        if (!animate) {
            tabInd.translationX = target
            applyPanes(i)
            return
        }
        tabsBar.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val move = ObjectAnimator.ofFloat(tabInd, View.TRANSLATION_X, tabInd.translationX, target).apply {
            duration = 380
            interpolator = OvershootInterpolator(1.0f)
        }
        val squash = ObjectAnimator.ofFloat(tabInd, View.SCALE_X, 1f, 1.14f, 1f).apply {
            duration = 380
        }
        tabAnim = AnimatorSet().apply {
            playTogether(move, squash)
            start()
        }
        val inP = if (i == 0) paneMine else paneRecent
        val outP = if (i == 0) paneRecent else paneMine
        val dir = if (i > from) 1f else -1f
        val dist = dp(28f)
        switching = true
        outP.animate().alpha(0f).translationX(-dir * dist).setDuration(150)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { if (!isDestroyed) revealPane(inP, outP, dir * dist) }
            .start()
    }
    private fun revealPane(inP: View, outP: View, fromX: Float) {
        val h0 = listHost.height
        val w = listHost.width
        outP.visibility = View.GONE
        outP.alpha = 1f
        outP.translationX = 0f
        inP.alpha = 0f
        inP.translationX = fromX
        inP.visibility = View.VISIBLE
        listHost.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h1 = listHost.measuredHeight
        if (w > 0 && h0 > 0 && h0 != h1) {
            val lp = listHost.layoutParams
            lp.height = h0
            listHost.layoutParams = lp
            heightAnim = ValueAnimator.ofInt(h0, h1).apply {
                duration = 320
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { a ->
                    lp.height = a.animatedValue as Int
                    listHost.layoutParams = lp
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                        listHost.layoutParams = lp
                    }
                })
                start()
            }
        }
        inP.animate().alpha(1f).translationX(0f).setDuration(300)
            .setInterpolator(DecelerateInterpolator(1.8f))
            .withEndAction { switching = false }
            .start()
    }
    private fun setupSkeleton() {
        val d = resources.displayMetrics.density
        val parent = b.roomsContainer.parent as LinearLayout
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.layoutParams = LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = (12 * d).toInt() }
        val widths = intArrayOf(200, 150, 230)
        for (w in widths) {
            val card = layoutInflater.inflate(R.layout.item_room_skeleton, box, false)
            card.findViewById<View>(R.id.skelTitle).layoutParams.width = (w * d).toInt()
            box.addView(card)
        }
        parent.addView(box, parent.indexOfChild(b.roomsContainer))
        skeleton = box
        for (i in 0 until box.childCount) {
            val a = loop(
                ObjectAnimator.ofFloat(box.getChildAt(i), View.ALPHA, 1f, 0.4f).apply {
                    duration = 800
                    startDelay = 150L * i
                    interpolator = AccelerateDecelerateInterpolator()
                }
            )
            skeletonAnims.add(a)
        }
        b.roomsContainer.visibility = View.GONE
        b.txtRoomsEmpty.visibility = View.GONE
    }
    private fun stopSkeletonAnims() {
        for (a in ArrayList(skeletonAnims)) stopLoop(a)
        skeletonAnims.clear()
    }
    private fun finishSkeleton() {
        stopSkeletonAnims()
        skeleton?.visibility = View.GONE
    }
    private fun startRoomsWatch() {
        stopRoomsWatch()
        val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        if (me == null) {
            Fb.withUid({ _ -> if (!isFinishing && !isDestroyed) startRoomsWatch() }, { _ -> })
            return
        }
        val ref = Fb.userRooms(me)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                val sorted = ArrayList<Pair<Long, RoomListItem>>()
                for (c in snapshot.children) {
                    val code = c.key ?: continue
                    if (!Fb.isValidCode(code)) continue
                    if (c.str("createdBy") != me) continue
                    sorted.add(
                        Pair(
                            c.lng("ts"),
                            RoomListItem(
                                code = code,
                                videoName = c.str("videoName"),
                                durationMs = c.lng("durationMs"),
                                createdBy = c.str("createdBy"),
                                online = 0L
                            )
                        )
                    )
                }
                sorted.sortByDescending { it.first }
                val items = ArrayList<RoomListItem>()
                for (p in sorted) items.add(p.second)
                val firstLoad = !roomsLoaded
                val empty = items.isEmpty()
                b.txtRoomsEmpty.setText(R.string.rooms_list_empty)
                if (empty) showFade(b.txtRoomsEmpty) else b.txtRoomsEmpty.visibility = View.GONE
                b.roomsContainer.visibility = if (empty) View.GONE else View.VISIBLE
                roomCards.submit(items, cascade = firstLoad)
                setTabLabel(0, getString(R.string.tab_mine), items.size, !firstLoad)
                if (firstLoad) {
                    roomsLoaded = true
                    finishSkeleton()
                }
                myCodes = items.map { it.code }.toSet()
                renderRecentRooms()
            }
            override fun onCancelled(error: DatabaseError) {
                if (isFinishing || isDestroyed) return
                stopSkeletonAnims()
                skeleton?.visibility = View.GONE
                b.roomsContainer.visibility = View.GONE
                b.txtRoomsEmpty.text = "Не удалось загрузить комнаты"
                showFade(b.txtRoomsEmpty)
                renderRecentRooms()
            }
        }
        ref.addValueEventListener(listener)
        roomsRef = ref
        roomsListener = listener
    }
    private fun stopRoomsWatch() {
        val l = roomsListener
        if (l != null) roomsRef?.removeEventListener(l)
        roomsListener = null
        roomsRef = null
    }
    private fun confirmDelete(code: String) {
        if (!Fb.isValidCode(code)) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.room_delete_title)
            .setMessage(getString(R.string.room_delete_msg, code))
            .setPositiveButton(R.string.room_delete) { _, _ -> deleteRoom(code) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
    private fun deleteRoom(code: String) {
        val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: return
        val denyMsg = "Удалить комнату может только её создатель или админ"
        fun doDelete() {
            Fb.room(code).removeValue().addOnCompleteListener { t ->
                if (isDestroyed) return@addOnCompleteListener
                if (t.isSuccessful) {
                    Fb.userRooms(me).child(code).removeValue()
                    toast(getString(R.string.room_deleted))
                } else {
                    toast(denyMsg)
                }
            }
        }
        Fb.room(code).child("meta").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                if (!snapshot.exists()) {
                    Fb.userRooms(me).child(code).removeValue()
                    toast(getString(R.string.room_deleted))
                    return
                }
                if (snapshot.str("createdBy") == me) {
                    doDelete()
                    return
                }
                Fb.room(code).root.child("admins").child(me)
                    .addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(a: DataSnapshot) {
                            if (isFinishing || isDestroyed) return
                            if (a.getValue(Boolean::class.java) == true) doDelete() else toast(denyMsg)
                        }
                        override fun onCancelled(error: DatabaseError) {
                            if (!isDestroyed) toast(denyMsg)
                        }
                    })
            }
            override fun onCancelled(error: DatabaseError) {
                if (!isDestroyed) toast(denyMsg)
            }
        })
    }
    private fun setLoading(isLoading: Boolean) {
        loading = isLoading
        val p = b.progress
        p.animate().cancel()
        if (isLoading) {
            if (p.visibility != View.VISIBLE) smoothLayout()
            p.visibility = View.VISIBLE
            p.alpha = 0f
            p.scaleX = 0.3f
            p.scaleY = 0.3f
            p.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280)
                .setInterpolator(OvershootInterpolator(2f)).start()
        } else if (p.visibility == View.VISIBLE) {
            p.animate().alpha(0f).scaleX(0.3f).scaleY(0.3f).setDuration(170)
                .withEndAction {
                    if (!isDestroyed) smoothLayout()
                    p.visibility = View.GONE
                }.start()
        }
        b.btnConnect.isEnabled = !isLoading
        b.btnConnect.animate().alpha(if (isLoading) 0.6f else 1f).setDuration(200).start()
        updateConnectPulse()
    }
    private fun showCodeError(msg: String) {
        b.layoutCode.error = msg
        shake(b.layoutCode)
    }
    private fun hideRoomCard() {
        roomVideoUrl = ""
        meta = null
        roomCode = ""
        if (b.cardRoom.visibility == View.VISIBLE) {
            smoothLayout()
            b.cardRoom.visibility = View.GONE
        }
        stopLoop(foundDotAnim)
        foundDotAnim = null
        b.dotFound.scaleX = 1f
        b.dotFound.scaleY = 1f
        b.dotFound.alpha = 1f
    }
    private fun connect() {
        if (loading) return
        val code = (b.inputCode.text?.toString() ?: "").trim().uppercase()
        if (!Fb.isValidCode(code)) {
            showCodeError("Код состоит из 6 символов")
            return
        }
        b.layoutCode.error = null
        setLoading(true)
        Fb.withUid({ _ ->
            Fb.room(code).child("meta").addListenerForSingleValueEvent(
                valueListener(onError = { e ->
                    if (!isDestroyed) {
                        setLoading(false)
                        toast("Ошибка: " + e.message)
                    }
                }) { snap ->
                    if (!isDestroyed) {
                        setLoading(false)
                        if (!snap.exists()) {
                            hideRoomCard()
                            showCodeError("Комната не найдена")
                            Fb.pruneMyRoom(code)
                            store.removeRecentRoom(code)
                            renderRecentRooms()
                        } else {
                            if (snap.str("mode") == "yt") {
                                YouTube.open(this@JoinActivity, code, snap.str("ytId"))
                                return@valueListener
                            }
                            val m = RoomMeta(
                                snap.str("videoHash"),
                                snap.str("videoName"),
                                snap.lng("durationMs"),
                                snap.str("createdBy")
                            )
                            meta = m
                            roomCode = code
                            meta = null
                            roomCode = ""
                            RoomGate.check(
                                this@JoinActivity, code, snap.str("createdBy"),
                                snap.lng("maxPlayers").toInt(), snap.str("passwordHash"),
                                onDenied = { msg ->
                                    hideRoomCard()
                                    if (msg.isNotEmpty()) showCodeError(msg)
                                },
                                onAllowed = {
                                    meta = m
                                    roomCode = code
                                    roomSize = snap.lng("videoSize")
                                    roomVideoUrl = if (snap.str("mode") == "cloud") snap.str("videoUrl") else ""
                                    val vl = ArrayList<CloudPublisher.Variant>()
                                    if (roomVideoUrl.isNotEmpty()) {
                                        for (c in snap.child("variants").children) {
                                            val k = c.key ?: continue
                                            val vu = c.str("url")
                                            if (vu.isEmpty()) continue
                                            vl.add(CloudPublisher.Variant(k, c.lng("h").toInt(), vu, c.lng("size")))
                                        }
                                        vl.sortByDescending { if (it.side <= 0) 100000 else it.side }
                                    }
                                    roomVariants = vl
                                    onMetaLoaded(m)
                                }
                            )
                        }
                    }
                }
            )
        }, { msg ->
            if (!isDestroyed) {
                setLoading(false)
                toast(msg)
            }
        })
    }
    private fun onMetaLoaded(m: RoomMeta) {
        val local = store.findForRoom(roomSize, m.durationMs, m.videoHash)
        if (local != null) {
            startWatch(local)
            return
        }
        if (roomVideoUrl.isNotEmpty()) {
            startCloud(m)
            return
        }
        showRoomCard(m, animate = true)
    }
    private fun cloudDest(url: String, key: String?): java.io.File {
        val rawExt = url.substringBefore('?').substringAfterLast('.', "mp4").lowercase()
        val ext = if (rawExt.length in 2..5 && rawExt.all { it.isLetterOrDigit() }) rawExt else "mp4"
        val base = externalMediaDirs.firstOrNull { it != null } ?: getExternalFilesDir(null) ?: filesDir
        val dir = java.io.File(base, "cloud")
        dir.mkdirs()
        return java.io.File(dir, if (key == null) "$roomCode.$ext" else "$roomCode-$key.$ext")
    }
    private fun startCloud(m: RoomMeta) {
        val vs = roomVariants
        if (vs.size <= 1) {
            startCloudVariant(m, vs.firstOrNull())
            return
        }
        for (v in vs) {
            val f = cloudDest(v.url, v.key)
            if (f.exists() && f.length() == v.size) {
                startCloudVariant(m, v)
                return
            }
        }
        showRoomCard(m, animate = true)
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (v in vs) {
            items.add(Pair(v.label + " · " + Util.formatSize(v.size), { startCloudVariant(m, v) }))
        }
        NearlyDialog.list(this, "Качество видео", "Чем выше качество, тем больше скачивать", items)
    }
    private fun startCloudVariant(m: RoomMeta, v: CloudPublisher.Variant?) {
        val code = roomCode
        val url = if (v != null) v.url else roomVideoUrl
        val expected = if (v != null) v.size else roomSize
        if (code.isEmpty() || url.isEmpty() || cloudXfer != null) return
        val dest = cloudDest(url, v?.key)
        fun go() {
            val info = VideoInfo(
                android.net.Uri.fromFile(dest).toString(), m.videoName, dest.length(), m.durationMs, true
            )
            store.addRecent(info)
            startWatch(info)
        }
        if (dest.exists() && dest.length() > 0L && (expected <= 0L || dest.length() == expected)) {
            go()
            return
        }
        showRoomCard(m, animate = true)
        val dlg = TransferDialog(this, "Скачивание видео") { cloudXfer?.cancel() }
        cloudDlg = dlg
        dlg.show()
        VideoTransfer.bindContext(applicationContext)
        cloudXfer = DownloadService.download(this, url, dest, expected, m.videoName,
            { done, total -> dlg.update(done, total) }
        ) { err ->
            dlg.dismiss()
            cloudDlg = null
            cloudXfer = null
            if (isFinishing || isDestroyed) return@download
            if (err == null) {
                go()
            } else if (err != "CANCELLED") {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Не удалось скачать видео")
                    .setMessage(err)
                    .setPositiveButton("Повторить") { _, _ -> startCloud(m) }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
        }
    }
    private fun showRoomCard(m: RoomMeta, animate: Boolean) {
        val firstShow = b.cardRoom.visibility != View.VISIBLE
        if (animate && firstShow) smoothLayout()
        b.cardRoom.visibility = View.VISIBLE
        b.txtRoomVideo.text = m.videoName + " · " + Util.formatTime(m.durationMs)
        if (false) {
            foundDotAnim = loop(
                ObjectAnimator.ofPropertyValuesHolder(
                    b.dotFound,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.8f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.8f),
                    PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.4f)
                ).apply {
                    duration = 850
                    interpolator = AccelerateDecelerateInterpolator()
                }
            )
        }
        if (animate && firstShow) {
            val c = b.cardRoom
            c.alpha = 0f
            c.scaleX = 0.92f
            c.scaleY = 0.92f
            c.translationY = 44f * resources.displayMetrics.density
            c.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(520)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
            val inner = c.getChildAt(0) as? ViewGroup
            if (inner != null) {
                for (i in 0 until inner.childCount) {
                    val ch = inner.getChildAt(i)
                    ch.alpha = 0f
                    ch.translationY = dp(14f)
                    ch.animate().alpha(1f).translationY(0f)
                        .setStartDelay(180L + 90L * i)
                        .setDuration(420)
                        .setInterpolator(DecelerateInterpolator(1.8f))
                        .start()
                }
            }
        }
    }
    private fun pick() {
        val cm = meta
        if (roomVideoUrl.isNotEmpty() && cm != null) {
            startCloud(cm)
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_PICK)
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val m = meta
        if (m == null) {
            toast("Сначала введи код и подключись к комнате")
            return
        }
        Util.persist(this, uri)
        Util.readVideoInfoAsync(this, uri) { info ->
            if (isFinishing || isDestroyed) return@readVideoInfoAsync
            if (RoomVideo.matches(info.size, info.durationMs, info.hash, roomSize, m.durationMs, m.videoHash)) {
                store.addRecent(info)
                startWatch(info)
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Видео не совпадает")
                    .setMessage(
                        "В комнате: «" + m.videoName + "» (" + Util.formatTime(m.durationMs) + ").\n" +
                            "Выбрано: «" + info.name + "» (" + Util.formatTime(info.durationMs) +
                            ", " + Util.formatSize(info.size) + ").\n\n" +
                            "Синхронизация может работать неточно."
                    )
                    .setPositiveButton("Всё равно подключиться") { _, _ ->
                        store.addRecent(info)
                        startWatch(info)
                    }
                    .setNegativeButton("Выбрать другое") { _, _ -> pick() }
                    .show()
            }
        }
    }
    private fun startWatch(v: VideoInfo) {
        val code = roomCode
        val m = meta
        if (m != null && code.isNotEmpty()) {
            val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            if (m.createdBy.isNotEmpty() && m.createdBy != me) {
                store.addRecentRoom(
                    RecentRoom(
                        code = code,
                        videoName = m.videoName,
                        durationMs = m.durationMs,
                        ts = System.currentTimeMillis()
                    )
                )
            }
        }
        openScreen(
            Intent(this, WatchActivity::class.java).putVideo(v).putExtra("room", code),
            R.anim.rave_fade_in,
            R.anim.rave_fade_out
        )
    }
}
