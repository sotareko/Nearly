package com.melnikgames.rave
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.sin
class RestoreOverlay(ctx: Context) : FrameLayout(ctx) {
    private val d = resources.displayMetrics.density
    private val anim = RestoreAnimView(ctx)
    private val title = TextView(ctx)
    private val chips = ArrayList<TextView>()
    private val done = BooleanArray(3)
    private val names = arrayOf("Видео", "Позиция", "Чат")
    private var pulse: ObjectAnimator? = null
    init {
        isClickable = true
        isFocusable = true
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF0E0A1F.toInt(), 0xFF1A1236.toInt(), 0xFF0E0A1F.toInt())
        )
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        addView(
            col,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val sz = (200 * d).toInt()
        col.addView(anim, LinearLayout.LayoutParams(sz, sz))
        title.text = "\uD83D\uDC9C Восстанавливаем видео, позицию, чат..."
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        title.typeface = Typeface.DEFAULT_BOLD
        title.gravity = Gravity.CENTER
        title.setPadding((32 * d).toInt(), 0, (32 * d).toInt(), 0)
        val tlp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        tlp.topMargin = (18 * d).toInt()
        col.addView(title, tlp)
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER
        val rlp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        rlp.topMargin = (20 * d).toInt()
        col.addView(row, rlp)
        for (i in 0..2) {
            val tv = TextView(ctx)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            tv.gravity = Gravity.CENTER
            tv.setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginStart = (4 * d).toInt()
            lp.marginEnd = (4 * d).toInt()
            row.addView(tv, lp)
            chips.add(tv)
            styleChip(i, false)
        }
    }
    fun setStep(i: Int, ok: Boolean) {
        if (i < 0 || i > 2 || done[i] == ok) return
        done[i] = ok
        styleChip(i, true)
    }
    private fun styleChip(i: Int, animate: Boolean) {
        val tv = chips[i]
        val ok = done[i]
        tv.text = (if (ok) "\u2713  " else "\u2022  ") + names[i]
        tv.setTextColor(if (ok) 0xFFDDD6FE.toInt() else 0x99A8A1C7.toInt())
        val bg = GradientDrawable()
        bg.cornerRadius = 20f * d
        bg.setColor(if (ok) 0x338B5CF6 else 0x148B5CF6)
        bg.setStroke((1f * d).toInt().coerceAtLeast(1), if (ok) 0xAA8B5CF6.toInt() else 0x33A8A1C7)
        tv.background = bg
        if (animate && ok) {
            tv.animate().cancel()
            tv.scaleX = 0.8f
            tv.scaleY = 0.8f
            tv.animate().setStartDelay(0L).scaleX(1f).scaleY(1f).setDuration(320L)
                .setInterpolator(OvershootInterpolator(3f)).start()
        }
    }
    fun dismiss(onEnd: () -> Unit) {
        for (i in 0..2) setStep(i, true)
        animate().cancel()
        animate().setStartDelay(260L).alpha(0f).scaleX(1.06f).scaleY(1.06f)
            .setDuration(420L)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { onEnd() }
            .start()
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val a = ObjectAnimator.ofFloat(title, View.ALPHA, 1f, 0.55f)
        a.duration = 900L
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = ValueAnimator.REVERSE
        a.interpolator = LinearInterpolator()
        pulse = a
        a.start()
    }
    override fun onDetachedFromWindow() {
        pulse?.cancel()
        pulse = null
        animate().cancel()
        super.onDetachedFromWindow()
    }
}
class RestoreAnimView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF8B5CF6.toInt()
    }
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF8B5CF6.toInt()
    }
    private val arcP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dashP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFFC4B5FD.toInt()
        alpha = 110
        pathEffect = DashPathEffect(floatArrayOf(1f * d, 11f * d), 0f)
    }
    private val discP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val triP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val path = Path()
    private var t = 0f
    private var sweep: SweepGradient? = null
    private var disc: LinearGradient? = null
    private var loop: ValueAnimator? = null
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f
        sweep = SweepGradient(
            cx, cy,
            intArrayOf(0x008B5CF6, 0x558B5CF6, 0xFFC4B5FD.toInt()),
            floatArrayOf(0f, 0.6f, 1f)
        )
        disc = LinearGradient(
            cx - r * 0.4f, cy - r * 0.4f, cx + r * 0.4f, cy + r * 0.4f,
            0xFFA78BFA.toInt(), 0xFF6D28D9.toInt(), Shader.TileMode.CLAMP
        )
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 2600L
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
        loop = a
        a.start()
    }
    override fun onDetachedFromWindow() {
        loop?.cancel()
        loop = null
        super.onDetachedFromWindow()
    }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f
        val tau = 6.2831855f
        for (i in 0..2) {
            val p = (t + i / 3f) % 1f
            ringP.strokeWidth = 2f * d * (1f - p * 0.6f)
            ringP.alpha = ((1f - p) * (1f - p) * 150f).toInt()
            c.drawCircle(cx, cy, r * (0.42f + 0.58f * p), ringP)
        }
        val beat = 1f + 0.05f * sin(tau * t * 2f)
        glowP.alpha = 46
        c.drawCircle(cx, cy, r * 0.56f * beat, glowP)
        glowP.alpha = 28
        c.drawCircle(cx, cy, r * 0.70f * beat, glowP)
        c.save()
        c.rotate(-t * 360f, cx, cy)
        dashP.strokeWidth = 2.4f * d
        c.drawCircle(cx, cy, r * 0.88f, dashP)
        c.restore()
        c.save()
        c.rotate(t * 720f, cx, cy)
        arcP.strokeWidth = 4f * d
        arcP.shader = sweep
        c.drawCircle(cx, cy, r * 0.68f, arcP)
        arcP.shader = null
        c.drawCircle(cx + r * 0.68f, cy, 3.4f * d, dotP)
        c.restore()
        c.save()
        c.scale(beat, beat, cx, cy)
        discP.shader = disc
        c.drawCircle(cx, cy, r * 0.42f, discP)
        discP.shader = null
        val u = r * 0.40f
        triP.strokeWidth = u * 0.14f
        path.reset()
        path.moveTo(cx - u * 0.32f, cy - u * 0.42f)
        path.lineTo(cx + u * 0.40f, cy)
        path.lineTo(cx - u * 0.32f, cy + u * 0.42f)
        path.close()
        c.drawPath(path, triP)
        c.restore()
    }
}
