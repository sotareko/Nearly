package com.melnikgames.rave
import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener
class BlockedActivity : AppCompatActivity() {
    private var ref: DatabaseReference? = null
    private var listener: ValueEventListener? = null
    private val loops = ArrayList<Animator>()
    private val WHITE = 0xFFFFFFFF.toInt()
    private val SOFT = 0xAAFFFFFF.toInt()
    private val RED = 0xFFFF5252.toInt()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun col(res: Int) = ContextCompat.getColor(this, res)
    private fun rounded(fill: Int, stroke: Int, r: Int, sw: Int = 1) = GradientDrawable().apply {
        cornerRadius = dp(r).toFloat()
        setColor(fill)
        setStroke(dp(sw), stroke)
    }
    private fun glow(color: Int, size: Int): View = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(size) / 2f
            colors = intArrayOf(color, 0x00000000)
        }
    }
    private fun loop(a: ObjectAnimator, ms: Long) {
        a.duration = ms
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = ValueAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        loops.add(a)
    }
    private fun hideBars() {
        try {
            val c = WindowInsetsControllerCompat(window, window.decorView)
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } catch (e: Exception) {
        }
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SelectionMenu.attach(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.also {
                it.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val root = FrameLayout(this).apply { setBackgroundColor(col(R.color.bg_dark)) }
        val g1 = glow(0x667C4DFF, 420)
        root.addView(g1, FrameLayout.LayoutParams(dp(420), dp(420), Gravity.TOP or Gravity.START).also {
            it.leftMargin = -dp(140)
            it.topMargin = -dp(120)
        })
        val g2 = glow(0x55FF5252, 380)
        root.addView(g2, FrameLayout.LayoutParams(dp(380), dp(380), Gravity.BOTTOM or Gravity.END).also {
            it.rightMargin = -dp(130)
            it.bottomMargin = -dp(110)
        })
        loop(ObjectAnimator.ofFloat(g1, View.SCALE_X, 1f, 1.25f), 5200)
        loop(ObjectAnimator.ofFloat(g1, View.SCALE_Y, 1f, 1.25f), 5200)
        loop(ObjectAnimator.ofFloat(g2, View.SCALE_X, 1.2f, 0.95f), 6400)
        loop(ObjectAnimator.ofFloat(g2, View.SCALE_Y, 1.2f, 0.95f), 6400)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(48))
        }
        val appear = ArrayList<View>()
        val iconBox = FrameLayout(this)
        val ring = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x00000000)
                setStroke(dp(2), RED)
            }
        }
        iconBox.addView(ring, FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER))
        val disc = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(col(R.color.glass))
                setStroke(dp(2), RED)
            }
        }
        iconBox.addView(disc, FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER))
        val sign = TextView(this).apply {
            text = "⚠️"
            textSize = 54f
            gravity = Gravity.CENTER
            includeFontPadding = false
            cameraDistance = 9000f * resources.displayMetrics.density
            setShadowLayer(dp(10).toFloat(), 0f, dp(3).toFloat(), 0x99FF5252.toInt())
        }
        iconBox.addView(sign, FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER))
        column.addView(iconBox, LinearLayout.LayoutParams(dp(160), dp(160)))
        appear.add(iconBox)
        ObjectAnimator.ofFloat(sign, View.ROTATION_Y, 0f, 360f).also { a ->
            a.duration = 3200
            a.repeatCount = ValueAnimator.INFINITE
            a.repeatMode = ValueAnimator.RESTART
            a.interpolator = LinearInterpolator()
            a.start(); loops.add(a)
        }
        ObjectAnimator.ofFloat(ring, View.SCALE_X, 1f, 1.45f).also { a ->
            a.duration = 1800; a.repeatCount = ValueAnimator.INFINITE
            a.interpolator = DecelerateInterpolator(); a.start(); loops.add(a)
        }
        ObjectAnimator.ofFloat(ring, View.SCALE_Y, 1f, 1.45f).also { a ->
            a.duration = 1800; a.repeatCount = ValueAnimator.INFINITE
            a.interpolator = DecelerateInterpolator(); a.start(); loops.add(a)
        }
        ObjectAnimator.ofFloat(ring, View.ALPHA, 0.8f, 0f).also { a ->
            a.duration = 1800; a.repeatCount = ValueAnimator.INFINITE
            a.interpolator = DecelerateInterpolator(); a.start(); loops.add(a)
        }
        val title = TextView(this).apply {
            text = "Аккаунт заблокирован"
            textSize = 26f
            setTextColor(WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        column.addView(title, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(8) })
        appear.add(title)
        val msgCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = rounded(col(R.color.glass), col(R.color.glass_stroke), 20)
        }
        msgCard.addView(TextView(this).apply {
            text = "Твой аккаунт заблокирован из-за подозрительной активности."
            textSize = 16f
            setTextColor(WHITE)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
        })
        msgCard.addView(TextView(this).apply {
            text = "Если это ошибка, обратись к Мельнику. Как только блокировку снимут, приложение откроется само."
            textSize = 13f
            setTextColor(SOFT)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(10) })
        column.addView(msgCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(24) })
        appear.add(msgCard)
        val btn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(20), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(30).toFloat()
                setColor(WHITE)
            }
            elevation = dp(6).toFloat()
            isClickable = true
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }
                false
            }
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/captaincolors")))
                } catch (e: Exception) {
                }
            }
        }
        btn.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_telegram)
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        btn.addView(TextView(this).apply {
            text = "Написать Мельнику"
            textSize = 16f
            setTextColor(0xFF1F1F1F.toInt())
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btn.addView(TextView(this).apply {
            text = "›"
            textSize = 24f
            setTextColor(0xFF27A7E7.toInt())
            setTypeface(typeface, Typeface.BOLD)
        })
        column.addView(btn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(60)
        ).also { it.topMargin = dp(20) })
        appear.add(btn)
        val id = Blocked.deviceId(this)
        val idCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(col(R.color.glass), col(R.color.glass_stroke), 16)
            isClickable = true
            setOnClickListener {
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("device", id))
                    Toast.makeText(this@BlockedActivity, "ID скопирован", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                }
            }
        }
        idCard.addView(TextView(this).apply {
            text = "ID устройства · нажми, чтобы скопировать"
            textSize = 11f
            setTextColor(SOFT)
            gravity = Gravity.CENTER
        })
        idCard.addView(TextView(this).apply {
            text = id
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(col(R.color.purple_light))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(4) })
        column.addView(idCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(16) })
        appear.add(idCard)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val wrap = FrameLayout(this)
        wrap.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ))
        scroll.addView(wrap, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        root.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)
        hideBars()
        for ((i, v) in appear.withIndex()) {
            v.alpha = 0f
            v.translationY = dp(28).toFloat()
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(120L + i * 90L).setDuration(480)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        try {
            val r = Fb.db.getReference("blocked").child(Blocked.deviceId(this))
            val l = valueListener { snap ->
                if (!snap.exists() && !isFinishing) {
                    Blocked.setFlag(this, false)
                    startActivity(Intent(this, AuthActivity::class.java))
                    finishAffinity()
                }
            }
            ref = r
            listener = l
            r.addValueEventListener(l)
        } catch (e: Exception) {
        }
    }
    override fun onBackPressed() {
        finishAffinity()
    }
    override fun onDestroy() {
        for (a in loops) a.cancel()
        loops.clear()
        try {
            listener?.let { ref?.removeEventListener(it) }
        } catch (e: Exception) {
        }
        super.onDestroy()
    }
}
