package com.melnikgames.rave
import android.animation.ObjectAnimator
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
class TutorialActivity : BaseActivity() {
    override val closeEnter: Int get() = R.anim.fade_in
    override val closeExit: Int get() = R.anim.slide_down
    private lateinit var pager: RecyclerView
    private lateinit var lm: LinearLayoutManager
    private lateinit var snap: PagerSnapHelper
    private lateinit var dots: LinearLayout
    private lateinit var btnBack: MaterialButton
    private lateinit var btnNext: MaterialButton
    private val floaters = ArrayList<ObjectAnimator>()
    private var current = 0
    private var count = 0
    private var closing = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SelectionMenu.attach(this)
        setContentView(R.layout.activity_tutorial)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val root = findViewById<View>(R.id.tutorialRoot)
        val content = findViewById<View>(R.id.tutorialContent)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
        val adapter = TutorialPagerAdapter(
            resources.getStringArray(R.array.tutorial_icons),
            resources.getStringArray(R.array.tutorial_titles),
            resources.getStringArray(R.array.tutorial_texts)
        )
        count = adapter.itemCount
        current = (savedInstanceState?.getInt("step", 0) ?: 0).coerceIn(0, maxOf(count - 1, 0))
        pager = findViewById(R.id.tutorialPager)
        dots = findViewById(R.id.tutorialDots)
        btnBack = findViewById(R.id.btnTutBack)
        btnNext = findViewById(R.id.btnTutNext)
        lm = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        pager.layoutManager = lm
        pager.adapter = adapter
        pager.itemAnimator = null
        snap = PagerSnapHelper()
        snap.attachToRecyclerView(pager)
        lm.scrollToPositionWithOffset(current, 0)
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                transform()
            }
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) syncCurrent(true)
            }
        })
        pager.post { transform() }
        buildDots()
        btnBack.setOnClickListener {
            if (current > 0) pager.smoothScrollToPosition(current - 1)
        }
        btnNext.setOnClickListener {
            if (current < count - 1) pager.smoothScrollToPosition(current + 1) else closeWithAnim()
        }
        findViewById<View>(R.id.btnSkip).setOnClickListener { closeWithAnim() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                closeWithAnim()
            }
        })
        startFloating()
        updateUi(false)
        if (savedInstanceState == null) playIntro()
    }
    private fun dp(v: Int): Float = v * resources.displayMetrics.density
    private fun syncCurrent(animate: Boolean) {
        val v = snap.findSnapView(lm) ?: return
        val p = lm.getPosition(v)
        if (p != current) {
            current = p
            updateUi(animate)
        }
    }
    private fun transform() {
        val w = pager.width.toFloat()
        if (w <= 0f) return
        val center = w / 2f
        for (i in 0 until pager.childCount) {
            val c = pager.getChildAt(i)
            val o = ((c.left + c.width / 2f) - center) / w
            val a = Math.abs(o).coerceAtMost(1f)
            val card = c.findViewById<View>(R.id.stepCard) ?: continue
            val s = 1f - 0.08f * a
            card.scaleX = s
            card.scaleY = s
            card.alpha = 1f - 0.6f * a
            c.findViewById<View>(R.id.stepIconWrap)?.translationX = o * dp(70)
            c.findViewById<View>(R.id.stepIcon)?.rotation = o * 40f
            c.findViewById<View>(R.id.stepTitle)?.translationX = o * dp(36)
            c.findViewById<View>(R.id.stepText)?.translationX = o * dp(16)
        }
    }
    private fun buildDots() {
        dots.removeAllViews()
        for (i in 0 until count) {
            val d = View(this)
            d.layoutParams = LinearLayout.LayoutParams(dp(24).toInt(), dp(24).toInt())
            d.setBackgroundResource(R.drawable.bg_tutorial_dot)
            d.setOnClickListener { pager.smoothScrollToPosition(i) }
            dots.addView(d)
        }
    }
    private fun updateUi(animate: Boolean) {
        for (i in 0 until dots.childCount) {
            val d = dots.getChildAt(i)
            d.isSelected = i == current
            val s = if (i == current) 1.3f else 1f
            if (animate) {
                d.animate().scaleX(s).scaleY(s).setDuration(220).start()
            } else {
                d.scaleX = s
                d.scaleY = s
            }
        }
        btnBack.visibility = if (current == 0) View.INVISIBLE else View.VISIBLE
        btnNext.setText(if (current >= count - 1) R.string.tutorial_done else R.string.tutorial_next)
    }
    private fun playIntro() {
        val ids = intArrayOf(R.id.btnSkip, R.id.tutorialPager, R.id.tutorialDots, R.id.tutorialButtons)
        ids.forEachIndexed { i, id ->
            val v = findViewById<View>(id)
            v.alpha = 0f
            v.translationY = dp(28)
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(80L + 70L * i)
                .setDuration(460)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        }
    }
    private fun closeWithAnim() {
        if (closing) return
        closing = true
        val c = findViewById<View>(R.id.tutorialContent)
        c.animate()
            .alpha(0f)
            .translationY(dp(28))
            .setDuration(220)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { finish() }
            .start()
    }
    private fun startFloating() {
        val top = findViewById<View>(R.id.tutGlowTop)
        val bottom = findViewById<View>(R.id.tutGlowBottom)
        float(top, "translationY", 0f, dp(30), 7000)
        float(top, "translationX", 0f, -dp(24), 9000)
        float(bottom, "translationY", 0f, -dp(30), 8000)
        float(bottom, "translationX", 0f, dp(30), 10000)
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
    override fun onStart() {
        super.onStart()
        for (a in floaters) if (a.isPaused) a.resume()
    }
    override fun onStop() {
        super.onStop()
        for (a in floaters) if (a.isStarted && !a.isPaused) a.pause()
    }
    override fun onDestroy() {
        for (a in floaters) a.cancel()
        floaters.clear()
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("step", current)
    }
    override fun onPause() {
        super.onPause()
        if (isFinishing) Store(this).setTutorialSeen(true)
    }
}
