package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.graphics.ColorUtils
import java.io.File
import java.io.FileOutputStream
import java.util.Random
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private fun fill() = FrameLayout.LayoutParams(MATCH, MATCH)

/**
 * Новогодняя тема: сине-голубая палитра, ёлка на заднем плане, снег по всему экрану.
 * Включается переключателем под заголовком главного меню.
 */
object NewYearTheme {
    private const val PREFS = "nearly_theme"
    private const val KEY_ON = "newyear_on"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ON, false)

    fun setOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ON, on).apply()
    }


    /** Зовётся при старте приложения: заранее готовит ёлку, чтобы на экранах она была сразу. */
    fun preload(app: Context) = TreeArt.warm(app, isOn(app))

    fun install(
        ctx: Context,
        root: FrameLayout,
        hero: LinearLayout,
        glowTop: View,
        glowBottom: View,
        particles: View,
        tagline: TextView,
        cardCreate: View,
        cardJoin: View
    ) {
        Controller(ctx, root, hero, glowTop, glowBottom, particles, tagline, cardCreate, cardJoin).start()
    }

    /** Матрица поворота оттенка (сохраняет белый и серый). */
    internal fun hueMatrix(deg: Float): ColorMatrix {
        val rad = Math.toRadians(deg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return ColorMatrix(
            floatArrayOf(
                0.213f + c * 0.787f - s * 0.213f, 0.715f - c * 0.715f - s * 0.715f, 0.072f - c * 0.072f + s * 0.928f, 0f, 0f,
                0.213f - c * 0.213f + s * 0.143f, 0.715f + c * 0.285f + s * 0.140f, 0.072f - c * 0.072f - s * 0.283f, 0f, 0f,
                0.213f - c * 0.213f - s * 0.787f, 0.715f - c * 0.715f + s * 0.715f, 0.072f + c * 0.928f + s * 0.072f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    /** Фото и цветные значки не перекрашиваем: им возвращаем исходные цвета. */
    private fun keepsOriginalColors(v: ImageView): Boolean =
        v.scaleType == ImageView.ScaleType.CENTER_CROP ||
            (v.background == null && v.imageTintList == null && v.colorFilter == null && v.drawable != null)

    private fun protect(v: View, inv: Paint, glass: GlassFill) {
        if (v is com.google.android.material.card.MaterialCardView) glass.paint(v)
        if (v is ImageView && keepsOriginalColors(v)) {
            v.setLayerType(View.LAYER_TYPE_HARDWARE, inv)
            return
        }
        if (v is ViewGroup) {
            v.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) {
                    if (child != null) protect(child, inv, glass)
                }

                override fun onChildViewRemoved(parent: View?, child: View?) {}
            })
            for (i in 0 until v.childCount) protect(v.getChildAt(i), inv, glass)
        }
    }

    /**
     * Тема для экрана-формы (создание комнаты, вход, профиль): фон с ёлкой, снег и сине-голубая
     * палитра. Содержимое перекрашивается поворотом оттенка (фиолетовый -> синий).
     */
    fun applyScreen(act: Activity) {
        if (!isOn(act) || act.isFinishing) return
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        val root = content.getChildAt(0) as? FrameLayout ?: return
        for (i in 0 until root.childCount) if (root.getChildAt(i) is NewYearBackView) return

        val hue = Paint().apply { colorFilter = ColorMatrixColorFilter(hueMatrix(-45f)) }
        val inv = Paint().apply { colorFilter = ColorMatrixColorFilter(hueMatrix(45f)) }
        val body = ArrayList<View>()
        val glass = GlassFill(true)
        for (i in 0 until root.childCount) {
            val ch = root.getChildAt(i)
            if (ch is ImageView || ch.javaClass.simpleName == "AuroraView") ch.visibility = View.GONE else body.add(ch)
        }
        for (v in body) {
            protect(v, inv, glass)
            v.setLayerType(View.LAYER_TYPE_HARDWARE, hue)
        }
        root.addView(NewYearBackView(act, 0.38f), 0, fill())
        androidx.core.view.ViewCompat.requestApplyInsets(root)
        root.addView(SnowView(act), fill())
    }

    private class Controller(
        private val ctx: Context,
        private val root: FrameLayout,
        private val hero: LinearLayout,
        private val glowTop: View,
        private val glowBottom: View,
        private val particles: View,
        private val tagline: TextView,
        cardCreate: View,
        cardJoin: View
    ) {
        private val d = ctx.resources.displayMetrics.density
        private val tagColor = tagline.currentTextColor
        private val createInner: View? = (cardCreate as? ViewGroup)?.getChildAt(0)
        private val joinInner: View? = (cardJoin as? ViewGroup)?.getChildAt(0)
        private val createBg: Drawable? = createInner?.background
        private val joinBg: Drawable? = joinInner?.background
        private var back: NewYearBackView? = null
        private var snow: SnowView? = null
        private val glass = GlassFill(false)

        fun start() {
            val on = isOn(ctx)
            
            if (on) apply(true, false)
            watch()
        }

        private fun addToggle(initial: Boolean) {
            fun tint(on: Int, off: Int) = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off)
            )
            val sw = SwitchCompat(ctx).apply {
                isChecked = initial
                thumbTintList = tint(Color.WHITE, 0xFFB9AEDC.toInt())
                trackTintList = tint(0xFF38BDF8.toInt(), 0x33FFFFFF)
            }
            val label = TextView(ctx).apply {
                text = "❄️ Новый год"
                setTextColor(Color.WHITE)
                textSize = 14f
            }
            val pill = GradientDrawable().apply {
                cornerRadius = 22f * d
                setColor(0x1AFFFFFF)
                setStroke(maxOf(1, d.toInt()), 0x33FFFFFF)
            }
            val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = pill
                setPadding((14f * d).toInt(), (6f * d).toInt(), (8f * d).toInt(), (6f * d).toInt())
                addView(label, LinearLayout.LayoutParams(wrap, wrap).apply { marginEnd = (10f * d).toInt() })
                addView(sw, LinearLayout.LayoutParams(wrap, wrap))
                setOnClickListener { sw.toggle() }
            }
            sw.setOnCheckedChangeListener { _, on ->
                if (on) HalloweenTheme.disable(ctx)
                prefs(ctx).edit().putBoolean(KEY_ON, on).apply()
                apply(on, true)
            }
            ThemeLink.addRow(hero, row, d)
            ThemeLink.ny = java.lang.ref.WeakReference(sw)
        }

        private var shown = false

        /** Тему переключают в профиле: следим за настройкой и обновляем главный экран на лету. */
        private fun watch() {
            val p = prefs(ctx)
            val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == KEY_ON) {
                    val want = isOn(ctx)
                    if (want != shown) apply(want, false)
                }
            }
            p.registerOnSharedPreferenceChangeListener(l)
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    p.registerOnSharedPreferenceChangeListener(l)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    p.unregisterOnSharedPreferenceChangeListener(l)
                }
            })
        }

        private fun blueGrad(start: Int, end: Int): Drawable =
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply { cornerRadius = 24f * d }

        private fun apply(on: Boolean, animate: Boolean) {
            shown = on
            if (on) {
                if (back == null) {
                    back = NewYearBackView(ctx).also { root.addView(it, 0, fill()) }
                    snow = SnowView(ctx).also { root.addView(it, fill()) }
                    if (animate) {
                        back?.alpha = 0f
                        snow?.alpha = 0f
                    }
                }
                for (v in listOfNotNull<View>(back, snow)) {
                    v.animate().cancel()
                    if (animate) v.animate().alpha(1f).setDuration(450).start() else v.alpha = 1f
                }
                tagline.setTextColor(0xFFBFE6FF.toInt())
                createInner?.background = blueGrad(0xFF3B82F6.toInt(), 0xFF1E3A8A.toInt())
                joinInner?.background = blueGrad(0xFF38BDF8.toInt(), 0xFF2563EB.toInt())
            } else {
                val old = listOfNotNull<View>(back, snow)
                back = null
                snow = null
                for (v in old) {
                    v.animate().cancel()
                    if (animate) v.animate().alpha(0f).setDuration(350).withEndAction { root.removeView(v) }.start()
                    else root.removeView(v)
                }
                TreeArt.release()
                tagline.setTextColor(tagColor)
                createInner?.background = createBg
                joinInner?.background = joinBg
            }
            glass.set(root, on)
            val vis = if (on) View.GONE else View.VISIBLE
            glowTop.visibility = vis
            glowBottom.visibility = vis
            particles.visibility = vis
        }
    }
}

/**
 * Готовая ёлка. Рисуется один раз в размере экрана, лежит в памяти и в файле кэша, поэтому
 * на любом экране (и после перезапуска) показывается сразу, без ожидания и появления из прозрачности.
 */
internal object TreeArt {
    class Art(val bmp: Bitmap, val w: Int, val h: Int)

    private var art: Art? = null
    private var busy = false
    private val waiters = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    private fun dm(ctx: Context) = ctx.applicationContext.resources.displayMetrics
    private fun file(ctx: Context): File =
        dm(ctx).let { File(ctx.applicationContext.cacheDir, "ny_tree_${it.widthPixels}x${it.heightPixels}.png") }

    /** Ёлка из памяти или из файла кэша; null — её ещё ни разу не рисовали. */
    @Synchronized
    fun get(ctx: Context): Art? {
        val m = dm(ctx)
        art?.let { if (it.w == m.widthPixels && it.h == m.heightPixels) return it }
        val f = file(ctx)
        var b: Bitmap? = null
        if (f.exists()) {
            try {
                b = BitmapFactory.decodeFile(f.path)
            } catch (e: Throwable) {
            }
        }
        if (b == null || b.width != m.widthPixels || b.height != m.heightPixels) {
            f.delete()
            return null
        }
        return Art(b, b.width, b.height).also { art = it }
    }

    @Synchronized
    fun release() {
        art = null
    }

    /** Рисует ёлку в фоне (один раз на всё приложение) и зовёт [done] в главном потоке. */
    fun render(ctx: Context, done: () -> Unit) {
        val app = ctx.applicationContext
        synchronized(this) {
            waiters.add(done)
            if (busy) return
            busy = true
        }
        Thread {
            val m = dm(app)
            val bmp = TreeGeo(m.widthPixels, m.heightPixels, m.density).render()
            if (bmp != null) {
                synchronized(this) { art = Art(bmp, m.widthPixels, m.heightPixels) }
                try {
                    val f = file(app)
                    val tmp = File(f.path + ".tmp")
                    FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    tmp.renameTo(f)
                } catch (e: Throwable) {
                }
            }
            val ws = synchronized(this) {
                busy = false
                ArrayList(waiters).also { waiters.clear() }
            }
            main.post { ws.forEach { it() } }
        }.start()
    }

    /** Подготовка при запуске. Если тема выключена, в памяти ёлку не держим — только файл в кэше. */
    fun warm(app: Context, on: Boolean) {
        if (!on && file(app).exists()) return
        Thread {
            if (get(app) == null) {
                render(app) { if (!on) release() }
            } else if (!on) {
                release()
            }
        }.start()
    }
}

/** Геометрия ёлки для холста w×h (гирлянда, шары, звезда) и её рисование. */
private class TreeGeo(val w: Int, val h: Int, val d: Float) {
    val cx = w * 0.5f
    val th = h * 0.74f
    val bottomY = h * 0.94f - h * 0.008f
    val topY = bottomY - th
    val maxHalf = min(w * 0.50f, th * 0.30f)
    val hx = FloatArray(480)
    val hy = FloatArray(480)
    val hz = FloatArray(480)
    val bulbX: FloatArray
    val bulbY: FloatArray
    val bulbC: IntArray
    val starR = th * 0.035f
    val starCy = topY - starR * 0.1f
    val starGlowR = starR * 4f
    val starPath = Path()

    fun half(y: Float): Float = maxHalf * ((y - topY) / th).coerceIn(0f, 1f).pow(0.9f)

    init {
        // Спираль гирлянды вокруг ёлки (вид спереди с лёгкой перспективой)
        val n = hx.size
        for (i in 0 until n) {
            val s = i / (n - 1f)
            val y = topY + th * (0.07f + 0.88f * s)
            val ph = s * 2f * PI.toFloat() * 6f + 0.7f
            val hw = half(y) * 0.80f
            hx[i] = cx + hw * sin(ph)
            hy[i] = y + hw * 0.06f * cos(ph)
            hz[i] = cos(ph)
        }
        val colors = intArrayOf(
            0xFFFFE082.toInt(), 0xFF81D4FA.toInt(), 0xFFF8BBD0.toInt(), 0xFFB9F6CA.toInt(), 0xFFFF8A80.toInt()
        )
        val idx = (3 until n step 5).filter { hz[it] > 0.1f }
        bulbX = FloatArray(idx.size) { hx[idx[it]] }
        bulbY = FloatArray(idx.size) { hy[idx[it]] + 3f * d }
        bulbC = IntArray(idx.size) { colors[it % colors.size] }
        for (k in 0 until 10) {
            val ang = (-PI / 2.0 + k * PI / 5.0).toFloat()
            val rad = if (k % 2 == 0) starR else starR * 0.45f
            val px = cx + cos(ang) * rad
            val py = starCy + sin(ang) * rad
            if (k == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
        }
        starPath.close()
    }

    /** Рисует настоящую ель: ствол, ветви с лапами, хвоя, снег на ветках, провод гирлянды и шары. */
    fun render(): Bitmap? {
        val bmp = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (e: Throwable) {
            return null
        }
        try {
            val c = Canvas(bmp)
            val r = Random(77)
            val aa = Paint(Paint.ANTI_ALIAS_FLAG)

            // Ствол
            val tp = Path()
            tp.moveTo(cx - 1.5f * d, topY)
            tp.lineTo(cx + 1.5f * d, topY)
            tp.lineTo(cx + maxHalf * 0.09f, bottomY + th * 0.03f)
            tp.lineTo(cx - maxHalf * 0.09f, bottomY + th * 0.03f)
            tp.close()
            aa.color = 0xFF3A281C.toInt()
            c.drawPath(tp, aa)

            // Тёмная «сердцевина» кроны, чтобы не просвечивало небо
            val body = Path()
            val rowsF = 40
            body.moveTo(cx, topY)
            for (k in 1..rowsF) {
                val y = topY + th * k / rowsF
                body.lineTo(cx + half(y) * 0.52f, y)
            }
            for (k in rowsF downTo 1) {
                val y = topY + th * k / rowsF
                body.lineTo(cx - half(y) * 0.52f, y)
            }
            body.close()
            aa.color = 0xFF06241B.toInt()
            c.drawPath(body, aa)

            val shades = intArrayOf(
                0xFF082B21.toInt(), 0xFF0C3A2C.toInt(), 0xFF11513A.toInt(),
                0xFF176A49.toInt(), 0xFF22875F.toInt(), 0xFF4FB08F.toInt()
            )
            val bufs = Array(shades.size) { FB() }
            val wood = FB()
            val twigB = FB()
            val snowA = FB()
            val snowB = FB()
            fun strokePaint(wd: Float, col: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeWidth = wd
                color = col
            }
            val needleP = strokePaint(1.5f * d, shades[0])
            val woodP = strokePaint(2.4f * d, 0xFF2B1E15.toInt())
            val twigP = strokePaint(1.4f * d, 0xFF0B2A20.toInt())
            val snowPA = strokePaint(3.2f * d, 0xF2E6F2FF.toInt())
            val snowPB = strokePaint(1.8f * d, 0xFFFFFFFF.toInt())

            fun flush() {
                wood.flush(c, woodP)
                twigB.flush(c, twigP)
                for (k in shades.indices) {
                    needleP.color = shades[k]
                    bufs[k].flush(c, needleP)
                }
                snowA.flush(c, snowPA)
                snowB.flush(c, snowPB)
            }

            fun pickShade(lo: Int, hi: Int): Int {
                val f = r.nextFloat()
                return lo + min(hi - lo, (f * f * (hi - lo + 1)).toInt())
            }

            fun branch(
                x0: Float, y0: Float, side: Float, len: Float, droop: Float,
                lo: Int, hi: Int, snowy: Boolean
            ) {
                val ex = x0 + side * len
                val ey = y0 + len * droop
                val qx = x0 + side * len * 0.55f
                val qy = y0 - len * 0.04f

                var px = x0
                var py = y0
                for (s in 1..10) {
                    val t = s / 10f
                    val u = 1f - t
                    val x = u * u * x0 + 2f * u * t * qx + t * t * ex
                    val y = u * u * y0 + 2f * u * t * qy + t * t * ey
                    wood.line(px, py, x, y)
                    px = x
                    py = y
                }

                val nT = max(2, (len / (10f * d)).toInt())
                for (k in 0 until nT) {
                    val t = 0.1f + 0.88f * (k + r.nextFloat() * 0.6f) / nT
                    val u = 1f - t
                    val bx = u * u * x0 + 2f * u * t * qx + t * t * ex
                    val by = u * u * y0 + 2f * u * t * qy + t * t * ey
                    val tx = 2f * u * (qx - x0) + 2f * t * (ex - qx)
                    val ty = 2f * u * (qy - y0) + 2f * t * (ey - qy)
                    val ta = atan2(ty, tx)
                    for (sd in 0..1) {
                        val sg = if (sd == 0) 1f else -1f
                        val ang = ta + sg * (0.9f + r.nextFloat() * 0.4f)
                        var dx = cos(ang)
                        var dy = sin(ang) + 0.6f
                        val dl = sqrt(dx * dx + dy * dy)
                        dx /= dl
                        dy /= dl
                        val tl = max(8f * d, len * (0.15f + 0.12f * r.nextFloat()) * (1f - 0.5f * t))
                        val tex = bx + dx * tl
                        val tey = by + dy * tl
                        twigB.line(bx, by, tex, tey)
                        val m = max(3, min(9, (tl / (3.3f * d)).toInt()))
                        val tdir = atan2(dy, dx)
                        for (j in 1..m) {
                            val f = j / (m + 1f)
                            val nx = bx + (tex - bx) * f
                            val ny = by + (tey - by) * f
                            val nl = (6f + 3.5f * r.nextFloat()) * d * (1f - 0.4f * f)
                            for (ns in 0..1) {
                                val a2 = tdir + (if (ns == 0) 1f else -1f) * (0.7f + 0.4f * r.nextFloat())
                                val ndx = cos(a2)
                                val ndy = sin(a2) + 0.25f
                                bufs[pickShade(lo, hi)].line(nx, ny, nx + ndx * nl, ny + ndy * nl)
                            }
                        }
                    }
                }

                // Кисточка на конце лапы
                val ea = atan2(ey - qy, ex - qx)
                for (q in -2..2) {
                    val a3 = ea + q * 0.35f
                    bufs[hi].line(ex, ey, ex + cos(a3) * 8f * d, ey + sin(a3) * 8f * d + 2f * d)
                }

                // Снег на верхней стороне лапы
                if (snowy) {
                    var s = 0.18f
                    while (s < 0.95f) {
                        val u = 1f - s
                        val x = u * u * x0 + 2f * u * s * qx + s * s * ex
                        val y = u * u * y0 + 2f * u * s * qy + s * s * ey
                        val tx = 2f * u * (qx - x0) + 2f * s * (ex - qx)
                        val ty = 2f * u * (qy - y0) + 2f * s * (ey - qy)
                        val ang = atan2(ty, tx)
                        val seg = (6f + 10f * r.nextFloat()) * d
                        val sy = y - 2.2f * d
                        snowA.line(x, sy, x + cos(ang) * seg, sy + sin(ang) * seg)
                        snowB.line(
                            x, sy - 1.2f * d,
                            x + cos(ang) * seg * 0.7f, sy - 1.2f * d + sin(ang) * seg * 0.7f
                        )
                        s += 0.12f + 0.12f * r.nextFloat()
                    }
                }
            }

            val rows = 38
            for (pass in 0..1) {
                for (ri in rows - 1 downTo 0) {
                    val t = (ri + 0.5f) / rows
                    val y = topY + th * (0.02f + 0.98f * t)
                    val hw = half(y)
                    for (sd in 0..1) {
                        val side = if (sd == 0) -1f else 1f
                        val cnt = if (pass == 0) 1 else 2
                        for (bi in 0 until cnt) {
                            val len0 = if (pass == 0) hw * (0.50f + 0.35f * r.nextFloat())
                            else hw * (0.72f + 0.38f * r.nextFloat())
                            val len = max(len0, 6f * d)
                            val yy = y + (r.nextFloat() - 0.5f) * th / rows * 1.3f
                            val droop = if (pass == 0) 0.10f + 0.12f * r.nextFloat()
                            else 0.24f + 0.20f * r.nextFloat()
                            branch(
                                cx, yy, side, len, droop,
                                if (pass == 0) 0 else 2,
                                if (pass == 0) 2 else 5,
                                pass == 1 && r.nextFloat() < 0.45f
                            )
                        }
                        if (pass == 1) {
                            // Ветви, смотрящие на зрителя: закрывают середину кроны
                            for (ci in 0..1) {
                                val sc = side * (0.18f + 0.25f * r.nextFloat())
                                val lc = max(hw * (0.8f + 0.4f * r.nextFloat()), 6f * d)
                                val yc = y + (r.nextFloat() - 0.5f) * th / rows
                                branch(cx, yc, sc, lc, 0.45f + 0.35f * r.nextFloat(), 2, 4, false)
                            }
                        }
                    }
                    flush()
                }
            }

            // Макушка
            for (q in -3..3) {
                val a4 = (-PI / 2.0).toFloat() + q * 0.28f
                bufs[3].line(
                    cx, topY + 6f * d,
                    cx + cos(a4) * 16f * d, topY + 6f * d + sin(a4) * 16f * d
                )
            }
            flush()

            // Объём: справа и снизу темнее, слева лёгкий лунный отблеск
            val sh = Paint()
            sh.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            sh.shader = LinearGradient(
                cx - maxHalf, 0f, cx + maxHalf, 0f,
                intArrayOf(0x00000000, 0x00000000, 0x66030B1E),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, topY - 20f * d, w.toFloat(), h.toFloat(), sh)
            sh.shader = LinearGradient(
                0f, topY, 0f, bottomY,
                0x00000000, 0x55020A18,
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, topY - 20f * d, w.toFloat(), h.toFloat(), sh)
            sh.shader = LinearGradient(
                cx - maxHalf, 0f, cx - maxHalf * 0.3f, 0f,
                0x2A60B0FF, 0x0060B0FF,
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, topY - 20f * d, w.toFloat(), h.toFloat(), sh)

            // Провод гирлянды
            val wp = Path()
            var open = false
            for (k in hx.indices) {
                if (hz[k] > 0f) {
                    if (!open) {
                        wp.moveTo(hx[k], hy[k])
                        open = true
                    } else {
                        wp.lineTo(hx[k], hy[k])
                    }
                } else {
                    open = false
                }
            }
            aa.style = Paint.Style.STROKE
            aa.strokeWidth = 1.3f * d
            aa.color = 0xE0071812.toInt()
            c.drawPath(wp, aa)
            aa.style = Paint.Style.FILL

            // Ёлочные шары
            val oc = intArrayOf(
                0xFFD32F2F.toInt(), 0xFFF9A825.toInt(), 0xFF1E88E5.toInt(),
                0xFFCFD8DC.toInt(), 0xFFAD1457.toInt()
            )
            for (k in 0 until 16) {
                val tt = 0.18f + 0.78f * r.nextFloat()
                val y = topY + th * tt
                val hw2 = half(y)
                val x = cx + (r.nextFloat() * 2f - 1f) * hw2 * 0.78f
                val rad = (5f + 3.5f * r.nextFloat()) * d * (0.6f + 0.6f * tt)
                val base = oc[k % oc.size]
                aa.shader = RadialGradient(
                    x - rad * 0.35f, y - rad * 0.35f, rad * 1.5f,
                    intArrayOf(
                        ColorUtils.blendARGB(base, Color.WHITE, 0.65f),
                        base,
                        ColorUtils.blendARGB(base, Color.BLACK, 0.5f)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                c.drawCircle(x, y, rad, aa)
                aa.shader = null
                aa.color = 0xFFD9B44A.toInt()
                c.drawRect(x - rad * 0.25f, y - rad * 1.15f, x + rad * 0.25f, y - rad * 0.85f, aa)
            }
        } catch (e: Throwable) {
        }
        return bmp
    }
}

/** Простой буфер отрезков: рисуется одним вызовом drawLines. */
private class FB {
    var a = FloatArray(4096)
    var n = 0
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
        if (n + 4 > a.size) a = a.copyOf(a.size * 2)
        a[n] = x1
        a[n + 1] = y1
        a[n + 2] = x2
        a[n + 3] = y2
        n += 4
    }

    fun flush(c: Canvas, p: Paint) {
        if (n > 0) c.drawLines(a, 0, n, p)
        n = 0
    }
}

/** Фон: звёздное небо, ёлка с гирляндой и шарами, сугроб внизу. Ёлка берётся из [TreeArt]. */
internal class NewYearBackView(context: Context, private val dim: Float = 0f) : View(context) {
    private val d = resources.displayMetrics.density
    private val rnd = Random(2026)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val groundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val groundRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xCCEAF6FF.toInt()
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE9A8.toInt() }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val skyStar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val scrim = Paint().apply { color = 0xFF061236.toInt() }

    private val starCount = 70
    private val stX = FloatArray(starCount) { rnd.nextFloat() }
    private val stY = FloatArray(starCount) { rnd.nextFloat() * 0.6f }
    private val stR = FloatArray(starCount) { 0.5f + rnd.nextFloat() * 1.1f }
    private val stPh = FloatArray(starCount) { rnd.nextFloat() * 6.28f }
    private val stSp = FloatArray(starCount) { 0.8f + rnd.nextFloat() * 2.2f }

    private val groundPath = Path()
    private val ridgePath = Path()
    private val geo: TreeGeo
    private val bulbPh: FloatArray
    private val dst = Rect()
    private var art: TreeArt.Art?
    private var readyAt = 0L
    private var dead = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val m = context.applicationContext.resources.displayMetrics
        geo = TreeGeo(m.widthPixels, m.heightPixels, m.density)
        dst.set(0, 0, geo.w, geo.h)
        bulbPh = FloatArray(geo.bulbX.size) { rnd.nextFloat() * 6.28f }
        glowPaint.shader = RadialGradient(
            geo.cx, geo.starCy, geo.starGlowR,
            intArrayOf(0x88FFE9A8.toInt(), 0x00FFE9A8), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        // Обычно ёлка уже в памяти или в кэше на диске: тогда она на экране с первого кадра
        art = TreeArt.get(context)
        if (art == null) {
            TreeArt.render(context) {
                if (!dead) {
                    art = TreeArt.get(context)
                    readyAt = SystemClock.uptimeMillis()
                    postInvalidateOnAnimation()
                }
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val W = w.toFloat()
        val H = h.toFloat()
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, H,
            intArrayOf(0xFF06133A.toInt(), 0xFF0E3A85.toInt(), 0xFF2B7BD0.toInt(), 0xFF8FD0FF.toInt()),
            floatArrayOf(0f, 0.45f, 0.8f, 1f),
            Shader.TileMode.CLAMP
        )
        val groundTop = H * 0.94f
        groundPath.reset()
        ridgePath.reset()
        groundPath.moveTo(0f, H)
        val steps = 28
        for (s in 0..steps) {
            val x = W * s / steps
            val y = groundTop + sin(s * 0.55f + 0.6f) * H * 0.006f
            groundPath.lineTo(x, y)
            if (s == 0) ridgePath.moveTo(x, y) else ridgePath.lineTo(x, y)
        }
        groundPath.lineTo(W, H)
        groundPath.close()
        groundPaint.shader = LinearGradient(
            0f, groundTop, 0f, H, 0xFF7FB6F0.toInt(), 0xFF2B63B5.toInt(), Shader.TileMode.CLAMP
        )
        groundRim.strokeWidth = 2f * d
    }

    override fun onDetachedFromWindow() {
        dead = true
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return
        c.drawRect(0f, 0f, W, H, bgPaint)
        val now = SystemClock.uptimeMillis()
        val t = (now % 100000L) / 1000f
        for (i in 0 until starCount) {
            skyStar.alpha = ((0.35f + 0.65f * (0.5f + 0.5f * sin(t * stSp[i] + stPh[i]))) * 255f).toInt()
            c.drawCircle(stX[i] * W, stY[i] * H, stR[i] * d, skyStar)
        }

        var fade = 1f
        val a = art
        if (a != null) {
            val g = geo
            fade = ((now - readyAt) / 500f).coerceIn(0f, 1f)
            c.save()
            c.scale(W / g.w, H / g.h)
            bmpPaint.alpha = (fade * 255f).toInt()
            c.drawBitmap(a.bmp, null, dst, bmpPaint)
            for (i in g.bulbX.indices) {
                val al = (0.45f + 0.55f * (0.5f + 0.5f * sin(t * 2.2f + bulbPh[i]))) * fade
                dot.color = g.bulbC[i]
                dot.alpha = (al * 90f).toInt()
                c.drawCircle(g.bulbX[i], g.bulbY[i], 7f * d, dot)
                dot.alpha = (al * 255f).toInt()
                c.drawCircle(g.bulbX[i], g.bulbY[i], 2.3f * d, dot)
            }
            glowPaint.alpha = ((170f + 70f * sin(t * 1.8f)) * fade).toInt()
            c.drawCircle(g.cx, g.starCy, g.starGlowR, glowPaint)
            starPaint.alpha = (fade * 255f).toInt()
            c.drawPath(g.starPath, starPaint)
            c.restore()
        }

        c.drawPath(groundPath, groundPaint)
        c.drawPath(ridgePath, groundRim)
        if (dim > 0f) {
            scrim.alpha = (dim * 255f).toInt()
            c.drawRect(0f, 0f, W, H, scrim)
        }
        if (a != null && fade < 1f) postInvalidateOnAnimation() else postInvalidateDelayed(66L)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) postInvalidateOnAnimation()
    }
}

/** Снегопад поверх всего экрана. Касания пропускает насквозь. */
internal class SnowView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val n = 120
    private val rnd = Random()
    private val fx = FloatArray(n)
    private val fy = FloatArray(n)
    private val fr = FloatArray(n)
    private val fv = FloatArray(n)
    private val fa = FloatArray(n)
    private val ff = FloatArray(n)
    private val fp = FloatArray(n)
    private val fal = IntArray(n)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var vw = 0
    private var vh = 0
    private var last = 0L
    private var clock = 0f

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun spawn(i: Int, anywhere: Boolean) {
        val sizeDp = 0.9f + rnd.nextFloat() * rnd.nextFloat() * 3.6f
        fr[i] = sizeDp * d
        fv[i] = (24f + sizeDp * 16f + rnd.nextFloat() * 14f) * d
        fx[i] = rnd.nextFloat() * vw
        fy[i] = if (anywhere) rnd.nextFloat() * vh else -fr[i] * 2f
        fa[i] = (6f + rnd.nextFloat() * 16f) * d
        ff[i] = 0.6f + rnd.nextFloat() * 1.2f
        fp[i] = rnd.nextFloat() * 6.28f
        fal[i] = (235f - sizeDp * 28f).toInt().coerceIn(90, 235)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        vw = w
        vh = h
        if (w > 0 && h > 0) for (i in 0 until n) spawn(i, true)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        last = 0L
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            last = 0L
            postInvalidateOnAnimation()
        }
    }

    override fun onDraw(c: Canvas) {
        if (vw <= 0 || vh <= 0) return
        val now = SystemClock.uptimeMillis()
        var dt = if (last == 0L) 0f else (now - last) / 1000f
        last = now
        if (dt > 0.05f) dt = 0.05f
        clock += dt
        val wind = sin(clock * 0.35f) * 14f * d
        val span = vw + 4f * d * 5f
        for (i in 0 until n) {
            fy[i] += fv[i] * dt
            fx[i] += (cos(clock * ff[i] + fp[i]) * fa[i] + wind) * dt
            if (fy[i] - fr[i] > vh) spawn(i, false)
            if (fx[i] < -fr[i] * 2f) fx[i] += span
            if (fx[i] > vw + fr[i] * 2f) fx[i] -= span
            paint.alpha = fal[i]
            c.drawCircle(fx[i], fy[i], fr[i], paint)
        }
        postInvalidateOnAnimation()
    }
}


private val GLASS_DARK = 0xB0071230.toInt()

/** Цвет затемнённого «стекла»; на экранах-формах заранее поворачивается на +45°, т.к. там оттенок сдвигается на -45°. */
internal fun glassFill(screen: Boolean): Int {
    if (!screen) return GLASS_DARK
    val m = NewYearTheme.hueMatrix(45f).array
    val r = Color.red(GLASS_DARK)
    val g = Color.green(GLASS_DARK)
    val b = Color.blue(GLASS_DARK)
    fun ch(i: Int) = (m[i * 5] * r + m[i * 5 + 1] * g + m[i * 5 + 2] * b).toInt().coerceIn(0, 255)
    return Color.argb(Color.alpha(GLASS_DARK), ch(0), ch(1), ch(2))
}

/**
 * Затемняет полупрозрачные карточки («жидкое стекло») при новогодней теме, чтобы текст читался поверх ёлки.
 * Следит и за карточками, которые появятся позже (списки), а при выключении темы возвращает исходный цвет.
 */
internal class GlassFill(screen: Boolean) {
    private var on = screen
    private val fill = glassFill(screen)
    private val listener = object : ViewGroup.OnHierarchyChangeListener {
        override fun onChildViewAdded(parent: View?, child: View?) {
            if (child != null) walk(child)
        }

        override fun onChildViewRemoved(parent: View?, child: View?) {}
    }

    fun set(root: View, on: Boolean) {
        this.on = on
        walk(root)
    }

    fun paint(c: com.google.android.material.card.MaterialCardView) {
        val orig = c.getTag(R.id.ny_glass_orig) as? Int
        if (on) {
            if (orig == null) {
                val cur = c.cardBackgroundColor.defaultColor
                if (Color.alpha(cur) !in 1..0xA0) return
                c.setTag(R.id.ny_glass_orig, cur)
            }
            c.setCardBackgroundColor(fill)
        } else if (orig != null) {
            c.setCardBackgroundColor(orig)
        }
    }

    private fun walk(v: View) {
        if (v is com.google.android.material.card.MaterialCardView) paint(v)
        if (v is ViewGroup) {
            v.setOnHierarchyChangeListener(listener)
            for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
    }
}
