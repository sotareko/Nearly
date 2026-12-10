package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
class FireworksView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private class Rocket {
        var alive = false
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var targetY = 0f
        var ci = 0
        var type = 0
    }
    private class Spark {
        var alive = false
        var kind = 0 // 0 искра, 1 хвост ракеты, 2 вспышка, 4 ударная волна
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var life = 0f
        var maxLife = 1f
        var size = 2f
        var ci = 0
        var drag = 1.6f
        var grav = 70f
        var glitter = false
    }
    private class Star {
        var x = 0f
        var y = 0f
        var phase = 0f
        var speed = 1f
        var r = 1f
    }
    private class Bokeh {
        var x = 0f
        var y = 0f
        var speed = 0.02f
        var r = 0f
        var ci = 0
        var phase = 0f
    }
    private val d = resources.displayMetrics.density
    private val tau = (2.0 * PI).toFloat()
    private val rnd = Random(System.nanoTime())
    private val palette = intArrayOf(
        Color.parseColor("#B388FF"),
        Color.parseColor("#FF4DA6"),
        Color.parseColor("#7C4DFF"),
        Color.parseColor("#FFD166"),
        Color.parseColor("#4DD0E1"),
        Color.parseColor("#FF8A65"),
        Color.parseColor("#B388FF")
    )
    private val gold = 3
    private val rockets = Array(6) { Rocket() }
    private val sparks = Array(1400) { Spark() }
    private val stars = Array(70) { Star() }
    private val bokeh = Array(12) { Bokeh() }
    private val glows: Array<Bitmap> = Array(palette.size) { buildGlow(palette[it]) }
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        xfermode = add
    }
    private val glowPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = add }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var running = false
    private var last = 0L
    private var clock = 0f
    private var spawnIn = 0.2f
    init {
        setWillNotDraw(false)
        for (s in stars) {
            s.x = rnd.nextFloat()
            s.y = rnd.nextFloat()
            s.phase = rnd.nextFloat() * tau
            s.speed = 0.8f + rnd.nextFloat() * 2.2f
            s.r = (0.5f + rnd.nextFloat() * 1f) * d
        }
        for (b in bokeh) {
            b.x = rnd.nextFloat()
            b.y = rnd.nextFloat()
            b.speed = 0.008f + rnd.nextFloat() * 0.02f
            b.r = (30f + rnd.nextFloat() * 50f) * d
            b.ci = rnd.nextInt(palette.size)
            b.phase = rnd.nextFloat() * tau
        }
    }
    private fun buildGlow(c: Int): Bitmap {
        val s = 96
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        val core = Color.rgb((r + 510) / 3, (g + 510) / 3, (b + 510) / 3)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            s / 2f, s / 2f, s / 2f,
            intArrayOf(core, Color.argb(150, r, g, b), Color.argb(0, r, g, b)),
            floatArrayOf(0f, 0.22f, 1f),
            Shader.TileMode.CLAMP
        )
        cv.drawCircle(s / 2f, s / 2f, s / 2f, p)
        return bmp
    }
    private fun Canvas.glow(x: Float, y: Float, r: Float, ci: Int, a: Int) {
        if (a <= 0) return
        glowPaint.alpha = a.coerceAtMost(255)
        rect.set(x - r, y - r, x + r, y + r)
        drawBitmap(glows[ci], null, rect, glowPaint)
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        last = 0L
        postInvalidateOnAnimation()
    }
    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        running = visibility == VISIBLE
        if (running) {
            last = 0L
            postInvalidateOnAnimation()
        }
    }
    private fun emit(
        x: Float, y: Float, vx: Float, vy: Float,
        life: Float, size: Float, ci: Int,
        kind: Int = 0, drag: Float = 1.6f, grav: Float = 70f, glitter: Boolean = false
    ) {
        var s: Spark? = null
        for (c in sparks) {
            if (!c.alive) {
                s = c
                break
            }
        }
        if (s == null) return
        s.alive = true
        s.kind = kind
        s.x = x
        s.y = y
        s.vx = vx
        s.vy = vy
        s.life = life
        s.maxLife = life
        s.size = size
        s.ci = ci
        s.drag = drag
        s.grav = grav
        s.glitter = glitter
    }
    private fun launch() {
        val r = rockets.firstOrNull { !it.alive } ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        r.alive = true
        r.type = rnd.nextInt(6)
        r.ci = if (r.type == 4) gold else rnd.nextInt(palette.size)
        r.x = w * (0.12f + rnd.nextFloat() * 0.76f)
        r.y = h + 10f * d
        r.vx = (rnd.nextFloat() - 0.5f) * 40f * d
        r.vy = -h * (0.8f + rnd.nextFloat() * 0.35f)
        r.targetY = h * (0.12f + rnd.nextFloat() * 0.38f)
    }
    private fun explode(x: Float, y: Float, ci: Int, type: Int) {
        val base = (95f + rnd.nextFloat() * 95f) * d
        val second = (ci + 1 + rnd.nextInt(palette.size - 1)) % palette.size
        emit(x, y, 0f, 0f, 0.4f, 100f * d, ci, kind = 2)
        emit(x, y, 0f, 0f, 0.7f, 120f * d, second, kind = 4)
        when (type) {
            0 -> repeat(95) {
                val a = rnd.nextFloat() * tau
                val sp = base * (0.25f + 0.75f * sqrt(rnd.nextFloat()))
                emit(
                    x, y, cos(a) * sp, sin(a) * sp,
                    1.3f + rnd.nextFloat() * 0.9f,
                    (1.8f + rnd.nextFloat() * 1.8f) * d, ci,
                    glitter = rnd.nextInt(3) == 0
                )
            }
            1 -> {
                val rot = rnd.nextFloat() * tau
                val sq = 0.3f + rnd.nextFloat() * 0.7f
                val cr = cos(rot)
                val sr = sin(rot)
                val n = 72
                for (i in 0 until n) {
                    val a = i * tau / n
                    val ux = cos(a) * base
                    val uy = sin(a) * base * sq
                    emit(
                        x, y, ux * cr - uy * sr, ux * sr + uy * cr,
                        1.5f + rnd.nextFloat() * 0.5f, 2.4f * d, ci,
                        drag = 1.2f, glitter = i % 3 == 0
                    )
                }
            }
            2 -> {
                val n = 80
                for (i in 0 until n) {
                    val a = i * tau / n + rnd.nextFloat() * 0.05f
                    val outer = i % 2 == 0
                    val sp = if (outer) base else base * 0.55f
                    emit(
                        x, y, cos(a) * sp, sin(a) * sp,
                        1.4f + rnd.nextFloat() * 0.6f, 2.2f * d,
                        if (outer) ci else second, glitter = outer && i % 4 == 0
                    )
                }
            }
            3 -> { // сердце
                val k = base / 17f
                val n = 70
                for (i in 0 until n) {
                    val t = i * tau / n
                    val st = sin(t)
                    val hx = 16f * st * st * st
                    val hy = -(13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t))
                    emit(x, y, hx * k, hy * k, 1.9f, 2.6f * d, ci, drag = 0.9f, grav = 45f)
                }
            }
            4 -> repeat(75) { // золотая ива
                val a = rnd.nextFloat() * tau
                val sp = base * (0.3f + rnd.nextFloat() * 0.6f)
                emit(
                    x, y, cos(a) * sp, sin(a) * sp,
                    2.4f + rnd.nextFloat(), 2.2f * d, gold,
                    drag = 0.7f, grav = 38f, glitter = rnd.nextBoolean()
                )
            }
            else -> { // спираль
                val n = 90
                for (i in 0 until n) {
                    val a = i * 0.38f
                    val sp = base * (0.2f + 0.8f * i / n)
                    emit(
                        x, y, cos(a) * sp, sin(a) * sp,
                        1.6f + rnd.nextFloat() * 0.3f, 2.3f * d, ci,
                        drag = 1.1f, grav = 50f
                    )
                }
            }
        }
    }
    private fun update(dt: Float) {
        clock += dt
        spawnIn -= dt
        if (spawnIn <= 0f) {
            launch()
            if (rnd.nextInt(5) == 0) launch()
            spawnIn = 0.4f + rnd.nextFloat() * 0.9f
        }
        for (r in rockets) {
            if (!r.alive) continue
            r.x += r.vx * dt
            r.y += r.vy * dt
            emit(
                r.x, r.y,
                (rnd.nextFloat() - 0.5f) * 24f * d, 24f * d,
                0.5f, 2f * d, r.ci, kind = 1
            )
            if (r.y <= r.targetY) {
                r.alive = false
                explode(r.x, r.y, r.ci, r.type)
            }
        }
        for (s in sparks) {
            if (!s.alive) continue
            s.life -= dt
            if (s.life <= 0f) {
                s.alive = false
                if (s.glitter) {
                    repeat(2) {
                        emit(
                            s.x, s.y,
                            (rnd.nextFloat() - 0.5f) * 70f * d,
                            (rnd.nextFloat() - 0.5f) * 70f * d,
                            0.45f + rnd.nextFloat() * 0.3f, 1.2f * d, s.ci,
                            drag = 2.5f, grav = 50f
                        )
                    }
                }
                continue
            }
            if (s.kind == 0) {
                val k = (1f - s.drag * dt).coerceAtLeast(0f)
                s.vx *= k
                s.vy *= k
                s.vy += s.grav * d * dt
            }
            if (s.kind == 0 || s.kind == 1) {
                s.x += s.vx * dt
                s.y += s.vy * dt
            }
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
        last = now
        update(dt)
        for (b in bokeh) {
            b.y -= b.speed * dt
            if (b.y < -0.15f) {
                b.y = 1.15f
                b.x = rnd.nextFloat()
            }
            val px = (b.x + sin(clock * 0.2f + b.phase) * 0.03f) * w
            val a = (28f + 18f * sin(clock * 0.5f + b.phase)).toInt()
            canvas.glow(px, b.y * h, b.r, b.ci, a)
        }
        starPaint.color = Color.WHITE
        for (s in stars) {
            val a = (0.5f + 0.5f * sin(clock * s.speed + s.phase))
            starPaint.alpha = (30f + 130f * a).toInt()
            canvas.drawCircle(s.x * w, s.y * h, s.r * (0.7f + 0.5f * a), starPaint)
        }
        for (r in rockets) {
            if (r.alive) canvas.glow(r.x, r.y, 10f * d, r.ci, 255)
        }
        for (s in sparks) {
            if (!s.alive) continue
            val t = s.life / s.maxLife
            when (s.kind) {
                2 -> canvas.glow(s.x, s.y, s.size * (0.45f + (1f - t) * 0.8f), s.ci, (t * t * 230f).toInt())
                4 -> {
                    paint.style = Paint.Style.STROKE
                    paint.color = palette[s.ci]
                    paint.alpha = (t * 150f).toInt().coerceIn(0, 255)
                    paint.strokeWidth = (1f + 3f * t) * d
                    canvas.drawCircle(s.x, s.y, s.size * (1f - t * t), paint)
                }
                else -> {
                    if (s.kind == 0 && t < 0.3f && rnd.nextInt(3) == 0) continue // мерцание
                    val a = (min(1f, t * 2f) * 255f).toInt()
                    val tail = if (s.kind == 1) 0.03f else 0.055f
                    paint.style = Paint.Style.STROKE
                    paint.color = palette[s.ci]
                    paint.alpha = (a * 0.8f).toInt()
                    paint.strokeWidth = s.size
                    canvas.drawLine(s.x - s.vx * tail, s.y - s.vy * tail, s.x, s.y, paint)
                    val gr = s.size * (if (s.kind == 1) 2.4f else 3.4f)
                    canvas.glow(s.x, s.y, gr, s.ci, (a * 0.55f).toInt())
                }
            }
        }
        if (running) postInvalidateOnAnimation()
    }
}
