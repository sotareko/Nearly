package com.melnikgames.rave
import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import com.melnikgames.rave.databinding.ActivityImportBinding
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
class ImportAnimator(private val b: ActivityImportBinding) {
    companion object {
        private const val LAVENDER = 0xFFC4B5FD.toInt()
        private const val PINK = 0xFFEC4899.toInt()
        private const val PURPLE = 0xFF8B5CF6.toInt()
        private const val GREEN = 0xFF34D399.toInt()
        private const val AMBER = 0xFFF59E0B.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val GLOW_IN_DELAY = 330L     // свечение начинает разгораться
        private const val GLOW_IN_MS = 900L        // ...и разгорается столько
        private const val RING_FIRST_DELAY = 650L  // первая волна — как только иконка села
        private const val SHINE_FIRST_DELAY = 800L // первый блик по плитке
        private const val SPARKS_DELAY = 450L      // искры начинают вылетать
    }
    private val ctx = b.root.context
    private val d = ctx.resources.displayMetrics.density
    private val idle = ArrayList<Animator>()
    private var visible = false
    private var hasIntro = false
    private var idleBuilt = false
    private var pendingCelebrate = false
    private var nextPulse: Animator? = null
    init {
        var p = b.iconFrame.parent
        while (p is ViewGroup) {
            p.clipChildren = false
            p.clipToPadding = false
            p = p.parent
        }
        installPressFeedback()
    }
    fun onStart() {
        visible = true
        if (!idleBuilt) {
            idleBuilt = true
            buildIdle()
        }
        for (a in idle) if (a.isPaused) a.resume()
        if (pendingCelebrate) {
            pendingCelebrate = false
            celebrate()
        }
    }
    fun onStop() {
        visible = false
        for (a in idle) if (a.isStarted && !a.isPaused) a.pause()
    }
    fun release() {
        for (a in idle) a.cancel()
        idle.clear()
    }
    fun playIntro() {
        hasIntro = true
        orbIn(b.orbTop, 0L)
        orbIn(b.orbBottom, 150L)
        b.headerRow.alpha = 0f
        b.headerRow.translationX = -28f * d
        b.headerRow.animate()
            .alpha(1f).translationX(0f)
            .setStartDelay(60).setDuration(460)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
        b.btnBack.scaleX = 0.4f
        b.btnBack.scaleY = 0.4f
        b.btnBack.animate()
            .scaleX(1f).scaleY(1f)
            .setStartDelay(160).setDuration(520)
            .setInterpolator(OvershootInterpolator(2.4f))
            .start()
        rise(b.txtHint, 16f, 140L)
        b.cardPick.alpha = 0f
        b.cardPick.scaleX = 0.92f
        b.cardPick.scaleY = 0.92f
        b.cardPick.translationY = 34f * d
        b.cardPick.animate()
            .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setStartDelay(220).setDuration(560)
            .setInterpolator(OvershootInterpolator(1.0f))
            .start()
        b.iconGlow.alpha = 0f
        b.iconGlow.scaleX = 0.3f
        b.iconGlow.scaleY = 0.3f
        b.iconTile.alpha = 0f
        b.iconTile.scaleX = 0f
        b.iconTile.scaleY = 0f
        b.iconTile.rotation = -28f
        b.iconTile.animate()
            .alpha(1f).scaleX(1f).scaleY(1f).rotation(0f)
            .setStartDelay(400).setDuration(700)
            .setInterpolator(OvershootInterpolator(2.2f))
            .start()
        rise(b.txtZoneTitle, 14f, 620L)
        rise(b.txtZoneSub, 14f, 680L)
        rise(b.btnPick, 20f, 740L)
        rise(b.btnNext, 40f, 820L, 520L, 0.45f)
    }
    private fun orbIn(orb: View, delay: Long) {
        orb.alpha = 0f
        orb.scaleX = 0.5f
        orb.scaleY = 0.5f
        orb.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setStartDelay(delay).setDuration(1300)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
    }
    private fun rise(v: View, dyDp: Float, delay: Long, dur: Long = 480L, targetAlpha: Float = 1f) {
        v.alpha = 0f
        v.translationY = dyDp * d
        v.animate()
            .alpha(targetAlpha).translationY(0f)
            .setStartDelay(delay).setDuration(dur)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }
    private fun buildIdle() {
        loop(b.orbTop, View.TRANSLATION_Y, 0f, 30f * d, 7000)
        loop(b.orbTop, View.TRANSLATION_X, 0f, -24f * d, 9000)
        loop(b.orbBottom, View.TRANSLATION_Y, 0f, -30f * d, 8000)
        loop(b.orbBottom, View.TRANSLATION_X, 0f, 30f * d, 10000)
        loop(b.iconFrame, View.TRANSLATION_Y, 0f, -9f * d, 2600)
        loop(b.iconFrame, View.ROTATION, -3.5f, 3.5f, 3400, symmetric = true)
        buildGlow()
        addRings(if (hasIntro) RING_FIRST_DELAY else 0L)
        addShine(if (hasIntro) SHINE_FIRST_DELAY else 600L)
        addSparks(if (hasIntro) SPARKS_DELAY else 0L)
    }
    private fun buildGlow() {
        var breathDelay = 0L
        if (hasIntro) {
            val appear = ObjectAnimator.ofPropertyValuesHolder(
                b.iconGlow,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.3f, 1f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.3f, 1f)
            )
            appear.startDelay = GLOW_IN_DELAY
            appear.duration = GLOW_IN_MS
            appear.interpolator = DecelerateInterpolator(1.5f)
            appear.start()
            idle.add(appear)
            val fade = ObjectAnimator.ofFloat(b.iconGlow, View.ALPHA, 0f, 1f)
            fade.startDelay = GLOW_IN_DELAY
            fade.duration = 600
            fade.interpolator = DecelerateInterpolator(1.2f)
            fade.start()
            idle.add(fade)
            breathDelay = GLOW_IN_DELAY + GLOW_IN_MS
        }
        val breath = ObjectAnimator.ofPropertyValuesHolder(
            b.iconGlow,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.14f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.14f)
        )
        breath.startDelay = breathDelay
        breath.duration = 2300
        breath.repeatCount = ObjectAnimator.INFINITE
        breath.repeatMode = ObjectAnimator.REVERSE
        breath.interpolator = AccelerateDecelerateInterpolator()
        breath.start()
        idle.add(breath)
    }
    private fun loop(v: View, prop: android.util.Property<View, Float>, from: Float, to: Float, ms: Long, symmetric: Boolean = false) {
        val a = ObjectAnimator.ofFloat(v, prop, from, to)
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        if (symmetric) a.currentPlayTime = ms / 2
        idle.add(a)
    }
    private fun makeRing(color: Int, strokeDp: Float): View {
        val ring = View(ctx)
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.RECTANGLE
        bg.cornerRadius = 24f * d
        bg.setColor(Color.TRANSPARENT)
        bg.setStroke(maxOf(1, (strokeDp * d).toInt()), color)
        ring.background = bg
        return ring
    }
    private fun ringParams(): FrameLayout.LayoutParams {
        val size = (96 * d).toInt()
        return FrameLayout.LayoutParams(size, size, Gravity.CENTER)
    }
    private fun addRings(firstDelay: Long) {
        for (i in 0 until 2) {
            val ring = makeRing(LAVENDER, 2f)
            ring.alpha = 0f
            b.iconFrame.addView(ring, 1, ringParams())
            val a = ObjectAnimator.ofPropertyValuesHolder(
                ring,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.8f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.8f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.6f, 0f)
            )
            a.duration = 2600
            a.repeatCount = ObjectAnimator.INFINITE
            a.repeatMode = ObjectAnimator.RESTART
            a.interpolator = DecelerateInterpolator(1.2f)
            a.startDelay = firstDelay + i * 1300L
            a.start()
            idle.add(a)
        }
    }
    private fun addShine(firstDelay: Long) {
        val size = (96 * d).toInt()
        val shine = ShineDrawable(24f * d)
        shine.setBounds(0, 0, size, size)
        b.iconTile.overlay.add(shine)
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 3800
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = LinearInterpolator()
        a.startDelay = firstDelay
        a.addUpdateListener {
            val f = it.animatedValue as Float
            shine.progress = if (f < 0.32f) f / 0.32f else -1f
        }
        a.start()
        idle.add(a)
    }
    private fun addSparks(delay: Long) {
        val colors = intArrayOf(LAVENDER, PINK, WHITE, PURPLE)
        val sizes = floatArrayOf(7f, 5f, 4f, 6f)
        val radii = floatArrayOf(66f, 72f, 62f, 70f)
        val speeds = floatArrayOf(2f, -1f, 3f, -2f)       // целые: цикл замыкается без скачка
        val twinkle = floatArrayOf(5f, 7f, 6f, 4f)
        val phases = floatArrayOf(0f, 0.25f, 0.5f, 0.75f)
        val sparks = ArrayList<View>()
        for (i in 0 until 4) {
            val v = View(ctx)
            val bg = GradientDrawable()
            bg.shape = GradientDrawable.OVAL
            bg.setColor(colors[i])
            v.background = bg
            v.alpha = 0f
            val s = (sizes[i] * d).toInt()
            b.iconFrame.addView(v, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
            sparks.add(v)
        }
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 20000
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = LinearInterpolator()
        a.startDelay = delay
        var firstFrame = -1L
        a.addUpdateListener { anim ->
            val now = SystemClock.uptimeMillis()
            if (firstFrame < 0L) firstFrame = now
            val ramp = min(1f, (now - firstFrame) / 800f)   // плавное появление искр
            val t = anim.animatedValue as Float
            for (i in sparks.indices) {
                val ang = 2.0 * PI * (t * speeds[i] + phases[i])
                val sn = sin(ang).toFloat()
                val v = sparks[i]
                v.translationX = cos(ang).toFloat() * radii[i] * d
                v.translationY = sn * radii[i] * d * 0.82f
                val depth = (sn + 1f) / 2f
                val sc = 0.8f + 0.35f * depth
                v.scaleX = sc
                v.scaleY = sc
                val tw = 0.5f + 0.5f * sin(2.0 * PI * (t * twinkle[i] + phases[i])).toFloat()
                v.alpha = ramp * (0.35f + 0.65f * tw)
            }
        }
        a.start()
        idle.add(a)
    }
    fun onVideoSelected(celebrate: Boolean) {
        startNextPulse()
        if (celebrate) {
            if (visible) celebrate() else pendingCelebrate = true
        }
    }
    private fun startNextPulse() {
        if (nextPulse != null) return
        val a = ObjectAnimator.ofPropertyValuesHolder(
            b.btnNext,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.035f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.035f)
        )
        a.duration = 1100
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        nextPulse = a
        idle.add(a)
        if (!visible) a.pause()
    }
    private fun celebrate() {
        val tile = b.iconTile
        tile.animate().cancel()
        tile.alpha = 1f
        tile.rotation = 0f
        tile.rotationY = 0f
        tile.cameraDistance = 480f * d
        tile.animate()
            .rotationY(360f).scaleX(1.18f).scaleY(1.18f)
            .setStartDelay(0).setDuration(560)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .withEndAction {
                tile.rotationY = 0f
                tile.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(460)
                    .setInterpolator(OvershootInterpolator(3.2f))
                    .start()
            }
            .start()
        burst()
        confetti()
    }
    private fun burst() {
        val ring = makeRing(GREEN, 3f)
        ring.alpha = 0.9f
        b.iconFrame.addView(ring, 1, ringParams())
        ring.animate()
            .scaleX(2.8f).scaleY(2.8f).alpha(0f)
            .setDuration(750)
            .setInterpolator(DecelerateInterpolator(1.4f))
            .withEndAction { b.iconFrame.removeView(ring) }
            .start()
    }
    private fun confetti() {
        val colors = intArrayOf(GREEN, LAVENDER, PINK, WHITE, AMBER, PURPLE)
        repeat(18) {
            val v = View(ctx)
            val bg = GradientDrawable()
            bg.shape = if (Random.nextBoolean()) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            bg.setColor(colors[Random.nextInt(colors.size)])
            if (bg.shape == GradientDrawable.RECTANGLE) bg.cornerRadius = 1.5f * d
            v.background = bg
            val s = (Random.nextInt(5, 10) * d).toInt()
            b.iconFrame.addView(v, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
            v.scaleX = 0.4f
            v.scaleY = 0.4f
            v.rotation = Random.nextInt(0, 180).toFloat()
            val ang = Random.nextDouble(0.0, 2.0 * PI)
            val dist = Random.nextInt(85, 150) * d
            v.animate()
                .translationX((cos(ang) * dist).toFloat())
                .translationY((sin(ang) * dist).toFloat() + 24f * d)
                .rotation(v.rotation + Random.nextInt(-240, 240))
                .scaleX(1f).scaleY(1f)
                .alpha(0f)
                .setStartDelay(Random.nextLong(0, 120))
                .setDuration(Random.nextLong(650, 1000))
                .setInterpolator(DecelerateInterpolator(1.3f))
                .withEndAction { b.iconFrame.removeView(v) }
                .start()
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun installPressFeedback() {
        b.cardPick.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    v.animate().scaleX(0.975f).scaleY(0.975f)
                        .setStartDelay(0).setDuration(90)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f)
                        .setStartDelay(0).setDuration(380)
                        .setInterpolator(OvershootInterpolator(3f))
                        .start()
            }
            false // клик продолжает работать
        }
    }
}
private class ShineDrawable(private val radius: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private var bandW = 1f
    var progress = -1f
        set(value) {
            if (field != value) {
                field = value
                invalidateSelf()
            }
        }
    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        clip.reset()
        clip.addRoundRect(RectF(bounds), radius, radius, Path.Direction.CW)
        bandW = max1(bounds.width() * 0.6f)
        paint.shader = LinearGradient(
            -bandW / 2f, 0f, bandW / 2f, 0f,
            intArrayOf(0x00FFFFFF, 0x70FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    private fun max1(v: Float): Float = if (v < 1f) 1f else v
    override fun draw(canvas: Canvas) {
        val p = progress
        val r = bounds
        if (p < 0f || p > 1f || r.isEmpty) return
        val e = p * p * (3f - 2f * p)
        val cx = r.left - bandW / 2f + e * (r.width() + bandW)
        val save = canvas.save()
        canvas.clipPath(clip)
        canvas.translate(cx, r.exactCenterY())
        canvas.rotate(20f)
        canvas.drawRect(-bandW / 2f, -r.height().toFloat(), bandW / 2f, r.height().toFloat(), paint)
        canvas.restoreToCount(save)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
