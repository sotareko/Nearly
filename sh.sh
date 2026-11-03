#!/bin/sh
# Хеллоуинская тема для Nearly (Rave). Без бэкапов и без python3.
# Запускать из корня проекта (там, где лежит папка app).

if [ ! -d app/src/main/java/com/melnikgames/rave ]; then
  cd "$(dirname "$0")" 2>/dev/null
fi
if [ ! -d app/src/main/java/com/melnikgames/rave ]; then
  echo "ОШИБКА: не нашёл app/src/main/java/com/melnikgames/rave. Запусти из корня проекта."
  exit 1
fi

SRC=app/src/main/java/com/melnikgames/rave
RES=app/src/main/res

echo "== 1/4  Создаю HalloweenTheme.kt =="
cat > "$SRC/HalloweenTheme.kt" << 'HWKT'
package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import java.lang.ref.WeakReference
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Сдвиг оттенка для экранов-форм: фиолетовый -> оранжевый, розовый -> ядовито-зелёный. */
internal const val HW_HUE = 125f
private const val HW_NY_KEY = "newyear_on"
private val HW_MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private fun hwFill() = FrameLayout.LayoutParams(HW_MATCH, HW_MATCH)
private fun hc(v: Long): Int = v.toInt()

/** Связь двух тем: включение одной выключает другую (переключатели главного экрана). */
internal object ThemeLink {
    var ny: WeakReference<SwitchCompat>? = null
    var hw: WeakReference<SwitchCompat>? = null
}

private val HW_GLASS = hc(0xB0140A1E)

/** Цвет затемнённого «стекла»; на экранах-формах заранее поворачивается назад, т.к. оттенок там сдвигается. */
internal fun hwGlassFill(screen: Boolean): Int {
    if (!screen) return HW_GLASS
    val m = NewYearTheme.hueMatrix(-HW_HUE).array
    val r = Color.red(HW_GLASS)
    val g = Color.green(HW_GLASS)
    val b = Color.blue(HW_GLASS)
    fun ch(i: Int) = (m[i * 5] * r + m[i * 5 + 1] * g + m[i * 5 + 2] * b).toInt().coerceIn(0, 255)
    return Color.argb(Color.alpha(HW_GLASS), ch(0), ch(1), ch(2))
}

/**
 * Хеллоуинская тема: ночное небо с луной, летучие мыши, призраки, туман, дом с привидениями,
 * мёртвое дерево, кладбище, светящиеся тыквы, паутина и паук. Поверх экрана летят искры.
 */
object HalloweenTheme {
    private const val PREFS = "nearly_theme"
    private const val KEY_ON = "halloween_on"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ON, false)

    internal fun setOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ON, on).apply()
    }

    internal fun clearNewYear(ctx: Context) {
        prefs(ctx).edit().putBoolean(HW_NY_KEY, false).apply()
    }

    /** Вызывается новогодней темой при её включении. */
    fun disable(ctx: Context) {
        setOn(ctx, false)
        val sw = ThemeLink.hw?.get()
        if (sw != null && sw.isChecked) sw.isChecked = false
    }

    fun preload(app: Context) {
        if (isOn(app)) HwArt.warm(app)
    }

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
        HwController(ctx, root, hero, glowTop, glowBottom, particles, tagline, cardCreate, cardJoin).start()
    }

    private fun keepsOriginalColors(v: ImageView): Boolean =
        v.scaleType == ImageView.ScaleType.CENTER_CROP ||
            (v.background == null && v.imageTintList == null && v.colorFilter == null && v.drawable != null)

    private fun protect(v: View, inv: Paint, glass: HwGlass) {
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

    /** Экраны-формы (создание комнаты, вход, импорт, профиль): ночной фон, искры и оранжево-зелёная палитра. */
    fun applyScreen(act: Activity) {
        if (!isOn(act) || act.isFinishing) return
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        val root = content.getChildAt(0) as? FrameLayout ?: return
        for (i in 0 until root.childCount) if (root.getChildAt(i) is HwBackView) return

        val hue = Paint().apply { colorFilter = ColorMatrixColorFilter(NewYearTheme.hueMatrix(HW_HUE)) }
        val inv = Paint().apply { colorFilter = ColorMatrixColorFilter(NewYearTheme.hueMatrix(-HW_HUE)) }
        val body = ArrayList<View>()
        val glass = HwGlass(true)
        for (i in 0 until root.childCount) {
            val ch = root.getChildAt(i)
            if (ch is ImageView || ch.javaClass.simpleName == "AuroraView") ch.visibility = View.GONE else body.add(ch)
        }
        for (v in body) {
            protect(v, inv, glass)
            v.setLayerType(View.LAYER_TYPE_HARDWARE, hue)
        }
        root.addView(HwBackView(act, 0.34f), 0, hwFill())
        root.addView(HwFxView(act), hwFill())
    }
}

private class HwController(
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
    private val createInner: View? = (cardCreate as? ViewGroup)?.getChildAt(0)
    private val joinInner: View? = (cardJoin as? ViewGroup)?.getChildAt(0)
    private var captured = false
    private var tagColor = 0
    private var createBg: Drawable? = null
    private var joinBg: Drawable? = null
    private var back: HwBackView? = null
    private var fx: HwFxView? = null
    private val glass = HwGlass(false)

    fun start() {
        val on = HalloweenTheme.isOn(ctx)
        addToggle(on)
        if (on) apply(true, false)
    }

    private fun addToggle(initial: Boolean) {
        fun tint(on: Int, off: Int) = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off)
        )
        val sw = SwitchCompat(ctx).apply {
            isChecked = initial
            thumbTintList = tint(Color.WHITE, hc(0xFFB9AEDC))
            trackTintList = tint(hc(0xFFFF8F00), 0x33FFFFFF)
        }
        val label = TextView(ctx).apply {
            text = "🎃  Хеллоуинская тема"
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
            if (on) {
                HalloweenTheme.clearNewYear(ctx)
                val ny = ThemeLink.ny?.get()
                if (ny != null && ny.isChecked) ny.isChecked = false
            }
            HalloweenTheme.setOn(ctx, on)
            apply(on, true)
        }
        ThemeLink.hw = WeakReference(sw)
        hero.addView(row, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = (8f * d).toInt() })
    }

    private fun grad(start: Int, end: Int): Drawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply { cornerRadius = 24f * d }

    private fun apply(on: Boolean, animate: Boolean) {
        if (on) {
            if (!captured) {
                captured = true
                tagColor = tagline.currentTextColor
                createBg = createInner?.background
                joinBg = joinInner?.background
            }
            if (back == null) {
                back = HwBackView(ctx).also { root.addView(it, 0, hwFill()) }
                fx = HwFxView(ctx).also { root.addView(it, hwFill()) }
                if (animate) {
                    back?.alpha = 0f
                    fx?.alpha = 0f
                }
            }
            for (v in listOfNotNull<View>(back, fx)) {
                v.animate().cancel()
                if (animate) v.animate().alpha(1f).setDuration(450).start() else v.alpha = 1f
            }
            tagline.setTextColor(hc(0xFFFFD9A0))
            createInner?.background = grad(hc(0xFFFF8F00), hc(0xFFBF360C))
            joinInner?.background = grad(hc(0xFF8E24AA), hc(0xFF3B0764))
        } else {
            val old = listOfNotNull<View>(back, fx)
            back = null
            fx = null
            for (v in old) {
                v.animate().cancel()
                if (animate) v.animate().alpha(0f).setDuration(350).withEndAction { root.removeView(v) }.start()
                else root.removeView(v)
            }
            HwArt.release()
            if (captured) {
                tagline.setTextColor(tagColor)
                createInner?.background = createBg
                joinInner?.background = joinBg
                captured = false
            }
        }
        glass.set(root, on)
        val vis = if (on) View.GONE else View.VISIBLE
        glowTop.visibility = vis
        glowBottom.visibility = vis
        particles.visibility = vis
    }
}

/** Затемняет полупрозрачные карточки при хеллоуинской теме, чтобы текст читался. */
internal class HwGlass(screen: Boolean) {
    private var on = screen
    private val fill = hwGlassFill(screen)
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
        val orig = c.getTag(R.id.hw_glass_orig) as? Int
        if (on) {
            if (orig == null) {
                val cur = c.cardBackgroundColor.defaultColor
                if (Color.alpha(cur) !in 1..0xA0) return
                c.setTag(R.id.hw_glass_orig, cur)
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

/** Готовая картинка фона (холм, дерево, дом, тыквы...). Рисуется один раз и лежит в памяти. */
internal object HwArt {
    private var bmp: Bitmap? = null
    private var bw = 0
    private var bh = 0

    @Synchronized
    fun obtain(ctx: Context): Bitmap? {
        val m = ctx.applicationContext.resources.displayMetrics
        val cur = bmp
        if (cur != null && bw == m.widthPixels && bh == m.heightPixels) return cur
        val b = HwRender.render(m.widthPixels, m.heightPixels, m.density)
        if (b != null) {
            bmp = b
            bw = m.widthPixels
            bh = m.heightPixels
        }
        return b
    }

    @Synchronized
    fun release() {
        bmp = null
    }

    fun warm(app: Context) {
        Thread { obtain(app) }.start()
    }
}

/** Геометрия сцены для холста w×h: луна, дом, окна, тыквы. */
private class HwGeo(val w: Int, val h: Int, val d: Float) {
    class Pump(val x: Float, val y: Float, val r: Float, val face: Path)

    val W = w.toFloat()
    val H = h.toFloat()
    val u = W * 0.009f
    val moonX = W * 0.72f
    val moonY = H * 0.16f
    val moonR = min(W * 0.17f, H * 0.095f)
    val houseX = W * 0.74f
    val winRects = ArrayList<RectF>()
    val doorRect = RectF()
    val pumpkins = ArrayList<Pump>()

    fun farY(f: Float): Float = H * (0.835f - 0.030f * sin(f * 2.6f + 2.1f) - 0.012f * Math.cos((f * 6f).toDouble()).toFloat())
    fun hillY(f: Float): Float = H * (0.890f - 0.026f * sin(f * 3.4f + 0.5f) - 0.010f * sin(f * 9f))
    fun nearY(f: Float): Float = H * (0.950f - 0.012f * sin(f * 5f + 1f))

    init {
        val bx = houseX
        val by = hillY(houseX / W) + u * 1.5f
        winRects.add(RectF(bx - 10f * u, by - 11f * u, bx - 6.5f * u, by - 6.5f * u))
        winRects.add(RectF(bx - 3f * u, by - 11f * u, bx + 0.5f * u, by - 6.5f * u))
        winRects.add(RectF(bx - 3.5f * u, by - 23f * u, bx - 0.5f * u, by - 19f * u))
        winRects.add(RectF(bx + 11.2f * u, by - 25f * u, bx + 13.8f * u, by - 20f * u))
        doorRect.set(bx + 3.2f * u, by - 8f * u, bx + 6.2f * u, by)

        val specs = arrayOf(
            floatArrayOf(0.17f, 0.095f), floatArrayOf(0.46f, 0.062f),
            floatArrayOf(0.62f, 0.040f), floatArrayOf(0.88f, 0.085f)
        )
        for (s in specs) {
            val r = W * s[1]
            val x = W * s[0]
            val y = nearY(s[0]) - r * 0.42f
            pumpkins.add(Pump(x, y, r, facePath(x, y, r)))
        }
    }

    private fun facePath(x: Float, y: Float, r: Float): Path {
        val p = Path()
        p.moveTo(x - 0.52f * r, y - 0.02f * r)
        p.lineTo(x - 0.16f * r, y - 0.02f * r)
        p.lineTo(x - 0.34f * r, y - 0.36f * r)
        p.close()
        p.moveTo(x + 0.16f * r, y - 0.02f * r)
        p.lineTo(x + 0.52f * r, y - 0.02f * r)
        p.lineTo(x + 0.34f * r, y - 0.36f * r)
        p.close()
        p.moveTo(x, y + 0.06f * r)
        p.lineTo(x - 0.09f * r, y + 0.24f * r)
        p.lineTo(x + 0.09f * r, y + 0.24f * r)
        p.close()
        val n = 8
        val xs = FloatArray(n + 1)
        val yu = FloatArray(n + 1)
        val yl = FloatArray(n + 1)
        for (k in 0..n) {
            val f = k / n.toFloat()
            val bell = 1f - (2f * f - 1f) * (2f * f - 1f)
            xs[k] = x - 0.58f * r + 1.16f * r * f
            val base = y + 0.34f * r + 0.16f * r * bell
            yu[k] = base - (if (k % 2 == 1) 0.10f * r else 0f)
            yl[k] = base + 0.20f * r - (if (k % 2 == 0) 0.10f * r else 0f)
        }
        p.moveTo(xs[0], yu[0])
        for (k in 1..n) p.lineTo(xs[k], yu[k])
        for (k in n downTo 0) p.lineTo(xs[k], yl[k])
        p.close()
        return p
    }
}

private object HwRender {
    fun render(w: Int, h: Int, d: Float): Bitmap? {
        val bmp = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (e: Throwable) {
            return null
        }
        try {
            draw(Canvas(bmp), HwGeo(w, h, d))
        } catch (e: Throwable) {
        }
        return bmp
    }

    private fun hill(g: HwGeo, f: (Float) -> Float): Path {
        val p = Path()
        p.moveTo(0f, g.H)
        val n = 48
        for (s in 0..n) {
            val x = g.W * s / n
            p.lineTo(x, f(s / n.toFloat()))
        }
        p.lineTo(g.W, g.H)
        p.close()
        return p
    }

    private fun branch(c: Canvas, p: Paint, r: Random, x: Float, y: Float, ang: Float, len: Float, wd: Float, depth: Int) {
        if (depth <= 0 || len < 2f) return
        val ex = x + cos(ang) * len
        val ey = y + sin(ang) * len
        p.strokeWidth = max(wd, 1f)
        c.drawLine(x, y, ex, ey, p)
        val kids = if (depth > 2 && r.nextFloat() < 0.3f) 3 else 2
        for (k in 0 until kids) {
            if (depth < 5 && r.nextFloat() < 0.16f) continue
            val spread = if (kids == 3) (k - 1) * (0.55f + 0.25f * r.nextFloat())
            else (if (k == 0) -1f else 1f) * (0.32f + 0.38f * r.nextFloat())
            val na = ang + spread + (r.nextFloat() - 0.5f) * 0.25f
            branch(c, p, r, ex, ey, na, len * (0.72f + 0.14f * r.nextFloat()), wd * 0.68f, depth - 1)
        }
    }

    private fun house(c: Canvas, g: HwGeo) {
        val u = g.u
        val bx = g.houseX
        val by = g.hillY(g.houseX / g.W) + u * 1.5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = hc(0xFF08020D)
        c.drawRect(bx - 13f * u, by - 15f * u, bx + 9f * u, by, p)
        c.drawRect(bx + 9f * u, by - 30f * u, bx + 16f * u, by, p)
        c.drawRect(bx - 8f * u, by - 28f * u, bx - 5.5f * u, by - 18f * u, p)
        val roof = Path()
        roof.moveTo(bx - 15f * u, by - 15f * u)
        roof.lineTo(bx - 2f * u, by - 29f * u)
        roof.lineTo(bx + 11f * u, by - 15f * u)
        roof.close()
        c.drawPath(roof, p)
        val tower = Path()
        tower.moveTo(bx + 8f * u, by - 30f * u)
        tower.lineTo(bx + 12.5f * u, by - 42f * u)
        tower.lineTo(bx + 17f * u, by - 30f * u)
        tower.close()
        c.drawPath(tower, p)
        // флюгер и крыльцо
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1f, u * 0.22f)
        c.drawLine(bx + 12.5f * u, by - 42f * u, bx + 12.5f * u, by - 46f * u, p)
        p.style = Paint.Style.FILL
        c.drawRect(bx + 1.5f * u, by - 1.2f * u, bx + 8f * u, by + 0.4f * u, p)
    }

    private fun tombstones(c: Canvas, g: HwGeo) {
        val u = g.u
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = hc(0xFF1E0C2C)
        val rf = RectF()
        val xs = floatArrayOf(0.30f, 0.37f, 0.50f, 0.57f, 0.07f)
        val hs = floatArrayOf(5.2f, 4.2f, 5.6f, 4.4f, 4.6f)
        val tilt = floatArrayOf(-8f, 6f, 4f, -6f, 9f)
        for (i in xs.indices) {
            val x = g.W * xs[i]
            val y = g.hillY(xs[i]) + u * 1.2f
            c.save()
            c.rotate(tilt[i], x, y)
            rf.set(x - 1.7f * u, y - hs[i] * u, x + 1.7f * u, y + u)
            c.drawRoundRect(rf, 1.7f * u, 1.7f * u, p)
            c.drawRect(x - 1.7f * u, y - hs[i] * u + 1.7f * u, x + 1.7f * u, y + u, p)
            c.restore()
        }
        // крест
        val cx = g.W * 0.44f
        val cy = g.hillY(0.44f) + u
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.7f
        p.strokeCap = Paint.Cap.SQUARE
        c.drawLine(cx, cy, cx, cy - 6.5f * u, p)
        c.drawLine(cx - 2f * u, cy - 4.5f * u, cx + 2f * u, cy - 4.5f * u, p)
    }

    private fun web(c: Canvas, g: HwGeo) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.color = hc(0x66FFFFFF)
        p.strokeWidth = max(1f, g.d * 0.9f)
        val rr = g.W * 0.44f
        val rays = 7
        for (i in 0..rays) {
            val a = (PI / 2.0 * i / rays).toFloat()
            c.drawLine(0f, 0f, cos(a) * rr, sin(a) * rr, p)
        }
        val rings = 7
        for (k in 1..rings) {
            val rad = rr * k / (rings + 0.6f)
            val path = Path()
            for (i in 0..rays) {
                val a = (PI / 2.0 * i / rays).toFloat()
                val x = cos(a) * rad
                val y = sin(a) * rad
                if (i == 0) path.moveTo(x, y)
                else {
                    val a0 = (PI / 2.0 * (i - 0.5) / rays).toFloat()
                    path.quadTo(cos(a0) * rad * 0.9f, sin(a0) * rad * 0.9f, x, y)
                }
            }
            c.drawPath(path, p)
        }
    }

    private fun pumpkin(c: Canvas, pp: HwGeo.Pump) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val x = pp.x
        val y = pp.y
        val r = pp.r
        val rf = RectF()
        p.color = hc(0x66000000)
        rf.set(x - 1.05f * r, y + 0.62f * r, x + 1.05f * r, y + 0.96f * r)
        c.drawOval(rf, p)
        val offs = floatArrayOf(-0.62f, 0.62f, -0.31f, 0.31f, 0f)
        val hs = floatArrayOf(0.66f, 0.66f, 0.78f, 0.78f, 0.84f)
        for (i in offs.indices) {
            val cx = x + offs[i] * r
            rf.set(cx - 0.5f * r, y - hs[i] * r, cx + 0.5f * r, y + hs[i] * r)
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(
                cx - 0.15f * r, y - 0.3f * r, r * 0.95f,
                intArrayOf(hc(0xFFFFB74D), hc(0xFFFF8F00), hc(0xFFC24A00)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            c.drawOval(rf, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = max(1f, 0.012f * r)
            p.color = hc(0x55702000)
            c.drawOval(rf, p)
        }
        p.style = Paint.Style.FILL
        val stem = Path()
        stem.moveTo(x - 0.08f * r, y - 0.78f * r)
        stem.lineTo(x - 0.05f * r, y - 1.02f * r)
        stem.quadTo(x + 0.05f * r, y - 1.14f * r, x + 0.24f * r, y - 1.04f * r)
        stem.lineTo(x + 0.11f * r, y - 0.78f * r)
        stem.close()
        p.color = hc(0xFF4F6B22)
        c.drawPath(stem, p)
        p.color = hc(0xFFFFC62E)
        c.drawPath(pp.face, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1f, 0.02f * r)
        p.color = hc(0xFF6B2500)
        c.drawPath(pp.face, p)
    }

    private fun draw(c: Canvas, g: HwGeo) {
        val W = g.W
        val H = g.H
        val u = g.u
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Луна: свечение, диск, кратеры, облака
        p.shader = RadialGradient(
            g.moonX, g.moonY, g.moonR * 3.4f,
            intArrayOf(hc(0x70FFB74D), hc(0x30FF8F00), hc(0x00FF8F00)),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(g.moonX, g.moonY, g.moonR * 3.4f, p)
        p.shader = RadialGradient(
            g.moonX - g.moonR * 0.3f, g.moonY - g.moonR * 0.3f, g.moonR * 1.6f,
            intArrayOf(hc(0xFFFFF8E1), hc(0xFFFFD27A), hc(0xFFE59A2F)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(g.moonX, g.moonY, g.moonR, p)
        p.shader = null
        p.color = hc(0x33A0561A)
        val cr = arrayOf(
            floatArrayOf(-0.35f, -0.20f, 0.18f), floatArrayOf(0.25f, 0.30f, 0.22f),
            floatArrayOf(0.30f, -0.35f, 0.12f), floatArrayOf(-0.20f, 0.40f, 0.10f), floatArrayOf(0f, 0f, 0.08f)
        )
        for (q in cr) c.drawCircle(g.moonX + q[0] * g.moonR, g.moonY + q[1] * g.moonR, q[2] * g.moonR, p)
        val rf = RectF()
        p.color = hc(0xB014052B)
        rf.set(g.moonX - 1.7f * g.moonR, g.moonY + 0.15f * g.moonR, g.moonX + 0.7f * g.moonR, g.moonY + 0.42f * g.moonR)
        c.drawOval(rf, p)
        p.color = hc(0x8814052B)
        rf.set(g.moonX - 0.2f * g.moonR, g.moonY - 0.55f * g.moonR, g.moonX + 1.9f * g.moonR, g.moonY - 0.30f * g.moonR)
        c.drawOval(rf, p)

        // Дальние холмы
        p.shader = LinearGradient(0f, H * 0.78f, 0f, H, hc(0xFF3A1458), hc(0xFF14062A), Shader.TileMode.CLAMP)
        c.drawPath(hill(g, g::farY), p)
        p.shader = null

        // Мёртвое дерево
        val rnd = Random(13)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG)
        tp.style = Paint.Style.STROKE
        tp.strokeCap = Paint.Cap.ROUND
        tp.color = hc(0xFF08020D)
        val tx = W * 0.12f
        val ty = g.hillY(0.12f) + u
        val up = (-PI / 2.0).toFloat()
        branch(c, tp, rnd, tx, ty, up + 0.10f, H * 0.045f, u * 2.4f, 8)

        house(c, g)
        tombstones(c, g)

        // Средний холм (закрывает основания дома, дерева и надгробий)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, H * 0.84f, 0f, H, hc(0xFF140620), hc(0xFF080210), Shader.TileMode.CLAMP)
        c.drawPath(hill(g, g::hillY), p)
        // Ближний холм
        p.shader = LinearGradient(0f, H * 0.92f, 0f, H, hc(0xFF0A0314), hc(0xFF04010A), Shader.TileMode.CLAMP)
        c.drawPath(hill(g, g::nearY), p)
        p.shader = null

        for (pp in g.pumpkins) pumpkin(c, pp)
        web(c, g)
    }
}

/** Летучая мышь. Размах крыльев задаёт [flap] от -1 до 1. */
private class HwBatShape {
    private val wing = Path()
    private val ear = Path()
    private val rf = RectF()

    fun draw(c: Canvas, p: Paint, x: Float, y: Float, s: Float, flap: Float) {
        val keep = p.color
        c.save()
        c.translate(x, y)
        for (side in 0..1) {
            c.save()
            if (side == 1) c.scale(-1f, 1f)
            val ty = -0.5f * s * flap
            wing.reset()
            wing.moveTo(0f, -0.06f * s)
            wing.quadTo(0.45f * s, -0.50f * s - 0.25f * s * flap, s, ty)
            wing.quadTo(0.84f * s, ty + 0.30f * s, 0.66f * s, ty * 0.55f + 0.20f * s)
            wing.quadTo(0.52f * s, 0.34f * s, 0.38f * s, 0.16f * s + ty * 0.2f)
            wing.quadTo(0.22f * s, 0.36f * s, 0f, 0.20f * s)
            wing.close()
            c.drawPath(wing, p)
            ear.reset()
            ear.moveTo(0.02f * s, -0.22f * s)
            ear.lineTo(0.07f * s, -0.38f * s)
            ear.lineTo(0.11f * s, -0.20f * s)
            ear.close()
            c.drawPath(ear, p)
            c.restore()
        }
        rf.set(-0.11f * s, -0.14f * s, 0.11f * s, 0.30f * s)
        c.drawOval(rf, p)
        c.drawCircle(0f, -0.17f * s, 0.09f * s, p)
        p.color = hc(0xFFFF3D00)
        c.drawCircle(-0.035f * s, -0.18f * s, 0.018f * s, p)
        c.drawCircle(0.035f * s, -0.18f * s, 0.018f * s, p)
        p.color = keep
        c.restore()
    }
}

/** Фон: ночь, луна, летучие мыши, призраки, туман, дом с горящими окнами, мерцающие тыквы, паук и молния. */
internal class HwBackView(context: Context, private val dim: Float = 0f) : View(context) {
    private val d = resources.displayMetrics.density
    private val rnd = Random(1031)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val skyStar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val scrim = Paint().apply { color = hc(0xFF0A0314) }
    private val flash = Paint().apply { color = hc(0xFFD1B3FF) }
    private val batPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hc(0xFF07020C) }
    private val bat = HwBatShape()
    private val winHalo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pumpHalo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val moonGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fog = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ghost = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ghostPath = Path()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rf = RectF()

    private val starCount = 60
    private val stX = FloatArray(starCount) { rnd.nextFloat() }
    private val stY = FloatArray(starCount) { rnd.nextFloat() * 0.6f }
    private val stR = FloatArray(starCount) { 0.5f + rnd.nextFloat() * 1.1f }
    private val stPh = FloatArray(starCount) { rnd.nextFloat() * 6.28f }
    private val stSp = FloatArray(starCount) { 0.8f + rnd.nextFloat() * 2.2f }

    private val batCount = 5
    private val batPh = FloatArray(batCount) { rnd.nextFloat() }
    private val batSp = FloatArray(batCount) { 0.025f + rnd.nextFloat() * 0.025f }
    private val batSz = FloatArray(batCount) { 0.05f + rnd.nextFloat() * 0.025f }
    private val batY = floatArrayOf(0.12f, 0.21f, 0.31f, 0.08f, 0.26f)
    private val fogY = floatArrayOf(0.80f, 0.865f, 0.91f, 0.945f)
    private val fogPh = FloatArray(4) { rnd.nextFloat() }

    private val geo: HwGeo
    private val pumpPh: FloatArray
    private val winPh: FloatArray
    private val dst = Rect()
    private val art: Bitmap?

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val m = context.applicationContext.resources.displayMetrics
        geo = HwGeo(m.widthPixels, m.heightPixels, m.density)
        dst.set(0, 0, geo.w, geo.h)
        pumpPh = FloatArray(geo.pumpkins.size) { rnd.nextFloat() * 6.28f }
        winPh = FloatArray(geo.winRects.size) { rnd.nextFloat() * 6.28f }
        art = HwArt.obtain(context)

        winHalo.shader = RadialGradient(
            0f, 0f, 1f, intArrayOf(hc(0xCCFFB300), hc(0x00FFB300)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        pumpHalo.shader = RadialGradient(
            0f, 0f, 1f, intArrayOf(hc(0xAAFF9800), hc(0x00FF9800)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        moonGlow.shader = RadialGradient(
            0f, 0f, 1f, intArrayOf(hc(0xFFFFC46B), hc(0x00FFC46B)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        fog.shader = RadialGradient(
            0f, 0f, 1f, intArrayOf(hc(0x66C9B6E8), hc(0x00C9B6E8)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        ghostPath.moveTo(-0.5f, 0f)
        ghostPath.arcTo(RectF(-0.5f, -0.5f, 0.5f, 0.5f), 180f, 180f)
        ghostPath.lineTo(0.5f, 0.82f)
        for (k in 1..4) {
            val x1 = 0.5f - k * 0.25f + 0.125f
            val x2 = 0.5f - k * 0.25f
            ghostPath.quadTo(x1, 0.82f + (if (k % 2 == 1) 0.2f else -0.2f), x2, 0.82f)
        }
        ghostPath.close()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(hc(0xFF04010C), hc(0xFF14052B), hc(0xFF3B0F4A), hc(0xFF8A2A3A), hc(0xFFD9591B)),
            floatArrayOf(0f, 0.38f, 0.64f, 0.84f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun tri(x: Float, a: Float, b: Float): Float {
        if (x < a || x > b) return 0f
        val k = (x - a) / (b - a)
        return 1f - Math.abs(2f * k - 1f)
    }

    private fun drawGhost(c: Canvas, x: Float, y: Float, s: Float, alpha: Int) {
        c.save()
        c.translate(x, y)
        c.scale(s, s)
        ghost.color = hc(0xFFE8F5E9)
        ghost.alpha = alpha
        c.drawPath(ghostPath, ghost)
        ghost.color = hc(0xFF1A0733)
        ghost.alpha = alpha
        rf.set(-0.24f, -0.10f, -0.08f, 0.14f)
        c.drawOval(rf, ghost)
        rf.set(0.08f, -0.10f, 0.24f, 0.14f)
        c.drawOval(rf, ghost)
        rf.set(-0.07f, 0.20f, 0.07f, 0.38f)
        c.drawOval(rf, ghost)
        c.restore()
    }

    override fun onDraw(c: Canvas) {
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return
        c.drawRect(0f, 0f, W, H, bgPaint)
        val now = SystemClock.uptimeMillis()
        val t = (now % 6000000L) / 1000f
        for (i in 0 until starCount) {
            skyStar.alpha = ((0.30f + 0.70f * (0.5f + 0.5f * sin(t * stSp[i] + stPh[i]))) * 255f).toInt()
            c.drawCircle(stX[i] * W, stY[i] * H, stR[i] * d, skyStar)
        }

        val g = geo
        c.save()
        c.scale(W / g.w, H / g.h)
        val a = art
        if (a != null) c.drawBitmap(a, null, dst, bmpPaint)

        // Пульсация лунного света
        moonGlow.alpha = (40f + 25f * sin(t * 1.1f)).toInt().coerceIn(0, 255)
        c.save()
        c.translate(g.moonX, g.moonY)
        c.scale(g.moonR * 3.2f, g.moonR * 3.2f)
        c.drawCircle(0f, 0f, 1f, moonGlow)
        c.restore()

        // Призраки (полупрозрачные, плывут за содержимым)
        val q1 = ((t + 7f) % 46f) / 46f
        drawGhost(
            c, -0.15f * g.W + q1 * 1.3f * g.W, g.H * 0.40f + sin(t * 1.2f) * g.H * 0.02f,
            g.W * 0.14f, (sin(PI.toFloat() * q1) * 56f).toInt().coerceIn(0, 255)
        )
        val q2 = ((t + 23f) % 61f) / 61f
        drawGhost(
            c, 1.15f * g.W - q2 * 1.3f * g.W, g.H * 0.60f + sin(t * 0.9f + 2f) * g.H * 0.018f,
            g.W * 0.11f, (sin(PI.toFloat() * q2) * 46f).toInt().coerceIn(0, 255)
        )

        // Летучие мыши
        for (i in 0 until batCount) {
            val sz = g.W * batSz[i]
            val len = g.W + 4f * sz
            val pos = (batPh[i] * len + t * batSp[i] * g.W) % len
            val x = if (i % 2 == 0) pos - 2f * sz else g.W + 2f * sz - pos
            val y = g.H * batY[i] + sin(t * 0.9f + batPh[i] * 6f) * g.H * 0.012f
            bat.draw(c, batPaint, x, y, sz, sin(t * (8f + i) + batPh[i] * 9f))
        }

        // Туман
        for (i in 0 until 4) {
            val len = g.W * 1.8f
            val x = ((t * (0.012f + 0.006f * i) * g.W + fogPh[i] * len) % len) - g.W * 0.4f
            val y = g.H * fogY[i] + sin(t * 0.3f + fogPh[i] * 6f) * g.H * 0.004f
            fog.alpha = 170 + 20 * i
            c.save()
            c.translate(x, y)
            c.scale(g.W * 0.55f, g.H * (0.035f + 0.008f * i))
            c.drawCircle(0f, 0f, 1f, fog)
            c.restore()
        }

        // Окна дома
        for (i in g.winRects.indices) {
            val r = g.winRects[i]
            val fl = 0.78f + 0.22f * sin(t * (2.1f + 0.6f * i) + winPh[i]) * sin(t * 0.7f + winPh[i])
            winHalo.alpha = (fl * 200f).toInt().coerceIn(0, 255)
            c.save()
            c.translate(r.centerX(), r.centerY())
            c.scale(g.u * 6f, g.u * 6f)
            c.drawCircle(0f, 0f, 1f, winHalo)
            c.restore()
            dot.color = hc(0xFFFFC107)
            dot.alpha = (fl * 255f).toInt().coerceIn(0, 255)
            c.drawRect(r, dot)
        }
        dot.color = hc(0xFFFF8F00)
        dot.alpha = 90
        c.drawRect(g.doorRect, dot)

        // Тыквы: мерцающий свет изнутри
        for (i in g.pumpkins.indices) {
            val pp = g.pumpkins[i]
            val fl = 0.8f + 0.2f * sin(t * (6f + i) + pumpPh[i]) * (0.6f + 0.4f * sin(t * 2.3f + pumpPh[i] * 3f))
            pumpHalo.alpha = (fl * 220f).toInt().coerceIn(0, 255)
            c.save()
            c.translate(pp.x, pp.y)
            c.scale(pp.r * 2.3f, pp.r * 2.3f)
            c.drawCircle(0f, 0f, 1f, pumpHalo)
            c.restore()
            dot.color = hc(0xFFFFF176)
            dot.alpha = (fl * 110f).toInt().coerceIn(0, 255)
            c.drawPath(pp.face, dot)
        }

        // Паук на нити
        val sx = g.W * 0.16f
        val sl = g.H * 0.07f + g.H * 0.025f * sin(t * 0.7f)
        val sway = sin(t * 0.9f) * g.W * 0.008f
        val bx = sx + sway
        val rr = g.W * 0.011f
        line.color = hc(0x99FFFFFF)
        line.strokeWidth = max(1f, d * 1.1f)
        c.drawLine(sx, 0f, bx, sl, line)
        line.color = hc(0xFF8E6BB8)
        line.strokeWidth = max(1f, d * 1.3f)
        for (sd in 0..1) {
            val sg = if (sd == 0) -1f else 1f
            for (i in 0..3) {
                val y0 = sl - 0.3f * rr + i * 0.35f * rr
                val mx = bx + sg * 1.6f * rr
                val my = y0 - 0.8f * rr + i * 0.1f * rr
                val ex = bx + sg * 2.5f * rr
                val ey = y0 + 0.9f * rr + i * 0.25f * rr
                c.drawLine(bx, y0, mx, my, line)
                c.drawLine(mx, my, ex, ey, line)
            }
        }
        dot.color = hc(0xFF22103A)
        dot.alpha = 255
        c.drawCircle(bx, sl, rr * 1.2f, dot)
        c.drawCircle(bx, sl + rr * 1.3f, rr * 0.75f, dot)
        line.color = hc(0xAA9C6BFF)
        line.strokeWidth = max(1f, d)
        c.drawCircle(bx, sl, rr * 1.2f, line.also { it.style = Paint.Style.STROKE })
        dot.color = hc(0xFFFF1744)
        c.drawCircle(bx - rr * 0.28f, sl + rr * 1.25f, rr * 0.14f, dot)
        c.drawCircle(bx + rr * 0.28f, sl + rr * 1.25f, rr * 0.14f, dot)
        c.restore()

        // Молния: редкая двойная вспышка по всему небу
        val lc = t % 13f
        val fa = max(tri(lc, 0f, 0.12f), 0.7f * tri(lc, 0.22f, 0.40f))
        if (fa > 0f) {
            flash.alpha = (fa * 64f).toInt().coerceIn(0, 255)
            c.drawRect(0f, 0f, W, H, flash)
        }
        if (dim > 0f) {
            scrim.alpha = (dim * 255f).toInt()
            c.drawRect(0f, 0f, W, H, scrim)
        }
        postInvalidateDelayed(33L)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) postInvalidateOnAnimation()
    }
}

/** Поверх экрана: летящие вверх искры и редкие летучие мыши. Касания пропускает насквозь. */
internal class HwFxView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val n = 70
    private val rnd = Random()
    private val ex = FloatArray(n)
    private val ey = FloatArray(n)
    private val er = FloatArray(n)
    private val ev = FloatArray(n)
    private val ea = FloatArray(n)
    private val ef = FloatArray(n)
    private val ep = FloatArray(n)
    private val ec = IntArray(n)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val batPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hc(0xFF07020C) }
    private val bat = HwBatShape()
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
        val s = 0.8f + rnd.nextFloat() * rnd.nextFloat() * 2.2f
        er[i] = s * d
        ev[i] = (12f + rnd.nextFloat() * 30f) * d
        ex[i] = rnd.nextFloat() * vw
        ey[i] = if (anywhere) rnd.nextFloat() * vh else vh + er[i] * 3f
        ea[i] = (6f + rnd.nextFloat() * 14f) * d
        ef[i] = 0.6f + rnd.nextFloat() * 1.2f
        ep[i] = rnd.nextFloat() * 6.28f
        val k = rnd.nextFloat()
        ec[i] = if (k < 0.72f) hc(0xFFFF9100) else if (k < 0.9f) hc(0xFFFFD54F) else hc(0xFF9CCC65)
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
        val pi = PI.toFloat()
        for (i in 0 until n) {
            ey[i] -= ev[i] * dt
            ex[i] += cos(clock * ef[i] + ep[i]) * ea[i] * dt
            if (ey[i] + er[i] * 3f < 0f) spawn(i, false)
            val k = (1f - ey[i] / vh).coerceIn(0f, 1f)
            val fl = 0.7f + 0.3f * sin(clock * 5f + ep[i])
            val al = (sin(pi * k) * 235f * fl).toInt().coerceIn(0, 255)
            glow.color = ec[i]
            glow.alpha = al / 4
            c.drawCircle(ex[i], ey[i], er[i] * 3.4f, glow)
            core.color = ec[i]
            core.alpha = al
            c.drawCircle(ex[i], ey[i], er[i], core)
        }
        for (b in 0..1) {
            val cyc = if (b == 0) 17f else 23f
            val off = if (b == 0) 4f else 11f
            val dur = 6.5f
            val tt = (clock + off) % cyc
            if (tt < dur) {
                val p = tt / dur
                val s = vw * 0.07f * (if (b == 0) 1f else 0.8f)
                val x = if (b == 0) -s + p * (vw + 2f * s) else vw + s - p * (vw + 2f * s)
                val y = vh * (if (b == 0) 0.22f else 0.58f) + sin(p * 10f + b) * vh * 0.03f - p * vh * 0.06f
                bat.draw(c, batPaint, x, y, s, sin(clock * 14f + b * 2f))
            }
        }
        postInvalidateOnAnimation()
    }
}
HWKT

echo "== 2/4  Создаю ресурс id =="
cat > "$RES/values/ids_halloween.xml" << 'HWXML'
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <item name="hw_glass_orig" type="id" />
</resources>
HWXML

echo "== 3/4  Подключаю тему к экранам =="
FAIL=0
check() {
  # $1 файл, $2 что должно появиться
  if grep -q "$2" "$1"; then
    echo "   ok: $1"
  else
    echo "   !! НЕ УДАЛОСЬ: $1 (искал: $2)"
    FAIL=1
  fi
}

# BaseActivity: тема на экранах-формах
if ! grep -q "HalloweenTheme.applyScreen" "$SRC/BaseActivity.kt"; then
  sed -i '/if (newYearScreen) NewYearTheme.applyScreen(this)/a\        if (newYearScreen) HalloweenTheme.applyScreen(this)' "$SRC/BaseActivity.kt"
fi
check "$SRC/BaseActivity.kt" "HalloweenTheme.applyScreen"

# MainActivity: переключатель и тема главного экрана
if ! grep -q "HalloweenTheme.install" "$SRC/MainActivity.kt"; then
  sed -i '/NewYearTheme.install(/a\        HalloweenTheme.install(this, b.root, b.blockHero, b.glowTop, b.glowBottom, b.particles, b.txtTagline, b.cardCreate, b.cardJoin)' "$SRC/MainActivity.kt"
fi
check "$SRC/MainActivity.kt" "HalloweenTheme.install"

# NearlyApp: заранее рисуем фон
if ! grep -q "HalloweenTheme.preload" "$SRC/NearlyApp.kt"; then
  sed -i '/NewYearTheme.preload(this)/a\        HalloweenTheme.preload(this)' "$SRC/NearlyApp.kt"
fi
check "$SRC/NearlyApp.kt" "HalloweenTheme.preload"

# NewYearTheme: взаимное выключение двух тем
if ! grep -q "HalloweenTheme.disable" "$SRC/NewYearTheme.kt"; then
  sed -i '/sw.setOnCheckedChangeListener { _, on ->/a\                if (on) HalloweenTheme.disable(ctx)' "$SRC/NewYearTheme.kt"
fi
check "$SRC/NewYearTheme.kt" "HalloweenTheme.disable"
if ! grep -q "ThemeLink.ny" "$SRC/NewYearTheme.kt"; then
  sed -i '/hero.addView(row, LinearLayout.LayoutParams(wrap, wrap)/a\            ThemeLink.ny = java.lang.ref.WeakReference(sw)' "$SRC/NewYearTheme.kt"
fi
check "$SRC/NewYearTheme.kt" "ThemeLink.ny"

# JoinActivity: цвет «стекла» полосы переключателя
if ! grep -q "hwGlassFill" "$SRC/JoinActivity.kt"; then
  sed -i 's|if (NewYearTheme.isOn(this@JoinActivity)) glassFill(true) else |if (NewYearTheme.isOn(this@JoinActivity)) glassFill(true) else if (HalloweenTheme.isOn(this@JoinActivity)) hwGlassFill(true) else |' "$SRC/JoinActivity.kt"
fi
check "$SRC/JoinActivity.kt" "hwGlassFill"

if [ "$FAIL" = "1" ]; then
  echo ""
  echo "Часть правок не применилась (файл отличается от присланного). Сборку не запускаю."
  exit 1
fi

echo ""
echo "=============================================="
echo " 🎃 Хеллоуинская тема добавлена"
echo "=============================================="
echo " Что появилось:"
echo "  • Переключатель «🎃 Хеллоуинская тема» на главном экране под новогодним."
echo "    Новогодняя и хеллоуинская темы выключают друг друга."
echo "  • Ночное небо: мерцающие звёзды, луна с кратерами и облаками, редкая молния."
echo "  • Летучие мыши, плывущие призраки, туман над холмами."
echo "  • Холмы, мёртвое дерево, дом с привидениями (окна мерцают), кладбище."
echo "  • Тыквы с резными лицами и мерцающим светом, паутина и паук на нити."
echo "  • Поверх экрана: летящие вверх искры и редкие летучие мыши."
echo "  • Главный экран: оранжевая и фиолетовая карточки, тёплая подпись,"
echo "    тёмное «стекло» у карточек."
echo "  • Те же экраны, что у новогодней: создание комнаты, вход, импорт видео, профиль."
echo "    Там палитра перекрашивается в оранжево-зелёную, фон затемнён для читаемости."
echo " Файлы:"
echo "  + $SRC/HalloweenTheme.kt"
echo "  + $RES/values/ids_halloween.xml"
echo "  ~ BaseActivity.kt, MainActivity.kt, NearlyApp.kt, NewYearTheme.kt, JoinActivity.kt"
echo "=============================================="

echo ""
if [ -d .git ]; then
  echo "== 4/4  Отправляю в GitHub (сборка запустится автоматически) =="
  git add -A
  git commit -m "Add Halloween theme" >/dev/null 2>&1 && echo "   коммит создан" || echo "   нет изменений для коммита"
  GH_TOKEN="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"
  if git push "https://sotareko:${GH_TOKEN}@github.com/sotareko/Nearly.git" HEAD; then
    echo "   готово: пуш выполнен, GitHub Actions соберёт проект"
  else
    echo "   !! git push не удался. Проверь доступ/ветку и сделай push вручную."
  fi
else
  echo "== 4/4  Папки .git здесь нет: сделай git add/commit/push вручную, чтобы запустить сборку =="
fi
