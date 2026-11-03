package com.melnikgames.rave
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
private val TAU = (2.0 * PI).toFloat()
internal class KeyMesh {
    var vc = 0
    var fc = 0
    var x = FloatArray(2048)
    var y = FloatArray(2048)
    var z = FloatArray(2048)
    var fs = IntArray(512)
    var fl = IntArray(512)
    var fnx = FloatArray(512)
    var fny = FloatArray(512)
    var fnz = FloatArray(512)
    var mat = IntArray(512)
    var curMat = 0
    var boundR = 1f
    fun begin(ax: Float, ay: Float, az: Float) {
        if (fc >= fs.size) {
            val n = fs.size * 2
            fs = fs.copyOf(n)
            fl = fl.copyOf(n)
            fnx = fnx.copyOf(n)
            fny = fny.copyOf(n)
            fnz = fnz.copyOf(n)
            mat = mat.copyOf(n)
        }
        fs[fc] = vc
        fl[fc] = 0
        fnx[fc] = ax
        fny[fc] = ay
        fnz[fc] = az
        mat[fc] = curMat
    }
    fun v(px: Float, py: Float, pz: Float) {
        if (vc >= x.size) {
            val n = x.size * 2
            x = x.copyOf(n)
            y = y.copyOf(n)
            z = z.copyOf(n)
        }
        x[vc] = px
        y[vc] = py
        z[vc] = pz
        vc++
        fl[fc]++
    }
    fun end() {
        fc++
    }
}
private fun addQuad(
    m: KeyMesh, nx: Float, ny: Float, nz: Float,
    ax: Float, ay: Float, az: Float,
    bx: Float, by: Float, bz: Float,
    cx: Float, cy: Float, cz: Float,
    dx: Float, dy: Float, dz: Float
) {
    m.begin(nx, ny, nz)
    m.v(ax, ay, az)
    m.v(bx, by, bz)
    m.v(cx, cy, cz)
    m.v(dx, dy, dz)
    m.end()
}
private fun addBox(m: KeyMesh, x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float) {
    addQuad(m, 0f, 0f, 1f, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1)
    addQuad(m, 0f, 0f, -1f, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0)
    addQuad(m, 1f, 0f, 0f, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1)
    addQuad(m, -1f, 0f, 0f, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0)
    addQuad(m, 0f, 1f, 0f, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0)
    addQuad(m, 0f, -1f, 0f, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1)
}
private fun torusPoint(m: KeyMesh, cx: Float, cy: Float, cz: Float, big: Float, small: Float, u: Float, v: Float) {
    val rr = big + small * cos(v)
    m.v(cx + rr * cos(u), cy + rr * sin(u), cz + small * sin(v))
}
private fun addTorus(m: KeyMesh, cx: Float, cy: Float, cz: Float, big: Float, small: Float, nu: Int, nv: Int) {
    for (i in 0 until nu) {
        val u0 = TAU * i / nu
        val u1 = TAU * (i + 1) / nu
        val um = (u0 + u1) / 2f
        for (j in 0 until nv) {
            val v0 = TAU * j / nv
            val v1 = TAU * (j + 1) / nv
            val vm = (v0 + v1) / 2f
            m.begin(cos(vm) * cos(um), cos(vm) * sin(um), sin(vm))
            torusPoint(m, cx, cy, cz, big, small, u0, v0)
            torusPoint(m, cx, cy, cz, big, small, u1, v0)
            torusPoint(m, cx, cy, cz, big, small, u1, v1)
            torusPoint(m, cx, cy, cz, big, small, u0, v1)
            m.end()
        }
    }
}
private fun addCylX(
    m: KeyMesh, x0: Float, x1: Float, cy: Float, cz: Float,
    rad: Float, n: Int, capL: Boolean, capR: Boolean
) {
    for (i in 0 until n) {
        val a0 = TAU * i / n
        val a1 = TAU * (i + 1) / n
        val am = (a0 + a1) / 2f
        m.begin(0f, cos(am), sin(am))
        m.v(x0, cy + rad * cos(a0), cz + rad * sin(a0))
        m.v(x1, cy + rad * cos(a0), cz + rad * sin(a0))
        m.v(x1, cy + rad * cos(a1), cz + rad * sin(a1))
        m.v(x0, cy + rad * cos(a1), cz + rad * sin(a1))
        m.end()
    }
    if (capL) {
        m.begin(-1f, 0f, 0f)
        for (i in 0 until n) {
            val a = TAU * i / n
            m.v(x0, cy + rad * cos(a), cz + rad * sin(a))
        }
        m.end()
    }
    if (capR) {
        m.begin(1f, 0f, 0f)
        for (i in n - 1 downTo 0) {
            val a = TAU * i / n
            m.v(x1, cy + rad * cos(a), cz + rad * sin(a))
        }
        m.end()
    }
}
internal fun buildKeyMesh(): KeyMesh {
    val m = KeyMesh()
    m.curMat = 0
    addTorus(m, -0.80f, 0f, 0f, 0.355f, 0.145f, 30, 12)
    addCylX(m, -0.42f, 0.97f, 0f, 0f, 0.095f, 14, false, true)
    m.curMat = 1
    addCylX(m, -0.285f, -0.20f, 0f, 0f, 0.15f, 16, true, true)
    addCylX(m, -0.14f, -0.06f, 0f, 0f, 0.125f, 16, true, true)
    m.curMat = 0
    addBox(m, 0.38f, 0.53f, -0.34f, -0.05f, -0.065f, 0.065f)
    addBox(m, 0.59f, 0.72f, -0.23f, -0.05f, -0.065f, 0.065f)
    addBox(m, 0.78f, 0.95f, -0.38f, -0.05f, -0.065f, 0.065f)
    var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
    for (i in 0 until m.vc) {
        minX = min(minX, m.x[i]); maxX = max(maxX, m.x[i])
        minY = min(minY, m.y[i]); maxY = max(maxY, m.y[i])
        minZ = min(minZ, m.z[i]); maxZ = max(maxZ, m.z[i])
    }
    val cx = (minX + maxX) / 2f
    val cy = (minY + maxY) / 2f
    val cz = (minZ + maxZ) / 2f
    var br = 0f
    for (i in 0 until m.vc) {
        m.x[i] -= cx
        m.y[i] -= cy
        m.z[i] -= cz
        br = max(br, sqrt(m.x[i] * m.x[i] + m.y[i] * m.y[i] + m.z[i] * m.z[i]))
    }
    m.boundR = br
    return m
}
class KeyView3D @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val dp = resources.displayMetrics.density
    private val mesh = buildKeyMesh()
    private val camDist = 6.5f
    private val rx = FloatArray(mesh.vc)
    private val ry = FloatArray(mesh.vc)
    private val rz = FloatArray(mesh.vc)
    private val sx = FloatArray(mesh.vc)
    private val sy = FloatArray(mesh.vc)
    private val depth = FloatArray(mesh.fc)
    private val fNx = FloatArray(mesh.fc)
    private val fNy = FloatArray(mesh.fc)
    private val fNz = FloatArray(mesh.fc)
    private val vis = IntArray(mesh.fc)
    private val path = Path()
    private val rect = RectF()
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val starPath = Path()
    private var scalePx = 1f
    private var ax = 0.45f
    private var ay = 0.6f
    private var az = 0.2f
    private var exX = 0f
    private var exY = 0f
    private var exZ = 0f
    private var gain = 1f
    private var time = 0f
    private var last = 0L
    private var bump = 0f
    private var bumpV = 0f
    private var burst = -1f
    private var spark = 0f
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastMoveTime = 0L
    private var velX = 0f
    private var velY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val rnd = java.util.Random(7L)
    private val spN = 9
    private val spRho = FloatArray(spN)
    private val spW = FloatArray(spN)
    private val spPh = FloatArray(spN)
    private val spInc = FloatArray(spN)
    private val spTilt = FloatArray(spN)
    private val spSize = FloatArray(spN)
    private val spTw = FloatArray(spN)
    private val spCol = IntArray(spN)
    private val l1x: Float
    private val l1y: Float
    private val l1z: Float
    private val l2x: Float
    private val l2y: Float
    private val l2z: Float
    private val hx: Float
    private val hy: Float
    private val hz: Float
    init {
        var lx = -0.45f; var ly = 0.65f; var lz = 0.75f
        var l = sqrt(lx * lx + ly * ly + lz * lz)
        l1x = lx / l; l1y = ly / l; l1z = lz / l
        lx = 0.7f; ly = -0.4f; lz = 0.3f
        l = sqrt(lx * lx + ly * ly + lz * lz)
        l2x = lx / l; l2y = ly / l; l2z = lz / l
        val hxx = l1x
        val hyy = l1y
        val hzz = l1z + 1f
        val hl = sqrt(hxx * hxx + hyy * hyy + hzz * hzz)
        hx = hxx / hl; hy = hyy / hl; hz = hzz / hl
        val cols = intArrayOf(0xFFFFFFFF.toInt(), 0xFFF9A8D4.toInt(), 0xFFC4B5FD.toInt(), 0xFFFDE68A.toInt())
        for (i in 0 until spN) {
            spRho[i] = 0.72f + rnd.nextFloat() * 0.24f
            spW[i] = (0.55f + rnd.nextFloat() * 0.9f) * (if (i % 2 == 0) 1f else -1f)
            spPh[i] = rnd.nextFloat() * TAU
            spInc[i] = 0.5f + rnd.nextFloat() * 0.9f
            spTilt[i] = rnd.nextFloat() * TAU
            spSize[i] = (3.5f + rnd.nextFloat() * 4.5f) * dp
            spTw[i] = 2.2f + rnd.nextFloat() * 3.2f
            spCol[i] = cols[i % cols.size]
        }
        val k = 0.2f
        starPath.moveTo(0f, -1f)
        starPath.lineTo(k, -k)
        starPath.lineTo(1f, 0f)
        starPath.lineTo(k, k)
        starPath.lineTo(0f, 1f)
        starPath.lineTo(-k, k)
        starPath.lineTo(-1f, 0f)
        starPath.lineTo(-k, -k)
        starPath.close()
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val def = (184 * dp).toInt()
        setMeasuredDimension(resolveSize(def, widthMeasureSpec), resolveSize(def, heightMeasureSpec))
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val half = min(w, h) / 2f
        val dmax = camDist / (camDist - mesh.boundR)
        scalePx = half * 0.88f / (mesh.boundR * dmax)
        glowPaint.shader = RadialGradient(
            w / 2f, h / 2f, half * 0.85f,
            intArrayOf(0x99FFC857.toInt(), 0x33FFB347, 0x00FFB347),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        last = 0L
        invalidate()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            last = 0L
            invalidate()
        }
    }
    fun kick(strength: Float = 1f) {
        val dir = if (rnd.nextBoolean()) 1f else -1f
        exY = (exY + 10f * strength * dir).coerceIn(-20f, 20f)
        exX = (exX + 4.5f * strength).coerceIn(-20f, 20f)
        exZ = (exZ - 3.5f * strength * dir).coerceIn(-20f, 20f)
        bumpV += 2.0f * min(strength, 1.6f)
        burst = 0f
        spark = 1.2f
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.x
                downY = e.y
                lastX = e.x
                lastY = e.y
                lastMoveTime = e.eventTime
                velX = 0f
                velY = 0f
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - lastX
                val dy = e.y - lastY
                lastX = e.x
                lastY = e.y
                if (!dragging && hypot(e.x - downX, e.y - downY) > slop) {
                    dragging = true
                    exX = 0f
                    exY = 0f
                    exZ = 0f
                }
                if (dragging) {
                    ay += dx * 0.011f
                    ax += dy * 0.011f
                    val dtS = max(1L, e.eventTime - lastMoveTime) / 1000f
                    velY = velY * 0.6f + (dx * 0.011f / dtS) * 0.4f
                    velX = velX * 0.6f + (dy * 0.011f / dtS) * 0.4f
                }
                lastMoveTime = e.eventTime
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragging) {
                    dragging = false
                    val stale = e.eventTime - lastMoveTime > 90L
                    exY = if (stale) 0f else velY.coerceIn(-18f, 18f)
                    exX = if (stale) 0f else velX.coerceIn(-18f, 18f)
                } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    kick(1f)
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }
    override fun performClick(): Boolean {
        return super.performClick()
    }
    private fun step() {
        val now = System.nanoTime()
        var dt = if (last == 0L) 0f else (now - last) / 1_000_000_000f
        last = now
        if (dt > 0.05f) dt = 0.05f
        time += dt
        val target = if (dragging) 0f else 1f
        gain += (target - gain) * min(1f, dt * 3f)
        if (!dragging) {
            val wX = 0.75f + 0.30f * sin(time * 0.9f)
            val wY = 1.55f + 0.45f * sin(time * 0.6f + 1f)
            val wZ = 0.50f + 0.25f * sin(time * 1.3f + 2f)
            ax += (wX * gain + exX) * dt
            ay += (wY * gain + exY) * dt
            az += (wZ * gain + exZ) * dt
            val dec = exp(-1.5f * dt)
            exX *= dec
            exY *= dec
            exZ *= dec
        }
        ax %= TAU
        ay %= TAU
        az %= TAU
        val acc = -90f * bump - 9f * bumpV
        bumpV += acc * dt
        bump += bumpV * dt
        if (burst >= 0f) {
            burst += dt / 1.1f
            if (burst > 1f) burst = -1f
        }
        if (spark > 0f) spark = max(0f, spark - dt * 1.1f)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        step()
        val cx = w / 2f
        val cy = h / 2f
        drawRings(canvas, cx, cy)
        glowPaint.alpha = (190 + 65 * sin(time * 2.2f)).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, min(w, h) / 2f, glowPaint)
        drawSparkles(canvas, cx, cy, true)
        drawKey(canvas, cx, cy)
        drawSparkles(canvas, cx, cy, false)
        if (isAttachedToWindow && windowVisibility == VISIBLE) postInvalidateOnAnimation()
    }
    private fun drawRings(canvas: Canvas, cx: Float, cy: Float) {
        val maxHalf = min(width, height) / 2f
        val h0 = min(48f * dp, maxHalf * 0.6f)
        for (i in 0 until 3) {
            val p = (time / 3.6f + i / 3f) % 1f
            val e = 1f - (1f - p) * (1f - p)
            val half = h0 + (maxHalf - h0 - 2f * dp) * e
            val fadeIn = min(1f, p / 0.08f)
            val a = (1f - p).pow(1.6f) * 0.55f * fadeIn
            ringPaint.strokeWidth = (2.6f - 1.6f * p) * dp
            ringPaint.color = if (i % 2 == 0) 0xFFEC4899.toInt() else 0xFFA78BFA.toInt()
            ringPaint.alpha = (a * 255f).toInt().coerceIn(0, 255)
            val rad = 24f * dp + (half - h0) * 0.7f
            rect.set(cx - half, cy - half, cx + half, cy + half)
            canvas.drawRoundRect(rect, rad, rad, ringPaint)
        }
        if (burst >= 0f) {
            val p = burst
            val e = 1f - (1f - p) * (1f - p) * (1f - p)
            val half = h0 + (maxHalf - h0 - 2f * dp) * e
            ringPaint.strokeWidth = (4.5f - 3.5f * p) * dp
            ringPaint.color = 0xFFFDE68A.toInt()
            ringPaint.alpha = ((1f - p) * 235f).toInt().coerceIn(0, 255)
            val rad = 24f * dp + (half - h0) * 0.8f
            rect.set(cx - half, cy - half, cx + half, cy + half)
            canvas.drawRoundRect(rect, rad, rad, ringPaint)
        }
    }
    private fun drawSparkles(canvas: Canvas, cx: Float, cy: Float, back: Boolean) {
        val half = min(width, height) / 2f
        for (i in 0 until spN) {
            val th = spPh[i] + spW[i] * time
            val rho = spRho[i] * half
            val ox = rho * cos(th)
            val oy = -rho * sin(th) * sin(spInc[i])
            val oz = sin(th) * cos(spInc[i])
            if ((oz < 0f) != back) continue
            val ct = cos(spTilt[i])
            val st = sin(spTilt[i])
            val px = cx + ox * ct - oy * st
            val py = cy + ox * st + oy * ct
            val tw = 0.5f + 0.5f * sin(time * spTw[i] + spPh[i] * 5f)
            val size = spSize[i] * (0.4f + 0.6f * tw) * (0.85f + 0.2f * oz) * (1f + spark * 0.8f)
            val alpha = (255f * (0.30f + 0.70f * tw) * (if (back) 0.65f else 1f)).toInt().coerceIn(0, 255)
            starPaint.color = spCol[i]
            starPaint.alpha = alpha / 4
            canvas.drawCircle(px, py, size * 1.5f, starPaint)
            starPaint.color = spCol[i]
            starPaint.alpha = alpha
            canvas.save()
            canvas.translate(px, py)
            canvas.rotate(45f * tw + th * 20f)
            canvas.scale(size, size)
            canvas.drawPath(starPath, starPaint)
            canvas.restore()
        }
    }
    private fun drawKey(canvas: Canvas, cx: Float, cy: Float) {
        val m = mesh
        val ca = cos(ax); val sa = sin(ax)
        val cb = cos(ay); val sb = sin(ay)
        val cc = cos(az); val sc = sin(az)
        val m00 = cc * cb; val m01 = cc * sb * sa - sc * ca; val m02 = cc * sb * ca + sc * sa
        val m10 = sc * cb; val m11 = sc * sb * sa + cc * ca; val m12 = sc * sb * ca - cc * sa
        val m20 = -sb;     val m21 = cb * sa;                val m22 = cb * ca
        val s = scalePx * (1f + bump)
        for (i in 0 until m.vc) {
            val x = m.x[i]; val y = m.y[i]; val z = m.z[i]
            val xr = m00 * x + m01 * y + m02 * z
            val yr = m10 * x + m11 * y + m12 * z
            val zr = m20 * x + m21 * y + m22 * z
            rx[i] = xr; ry[i] = yr; rz[i] = zr
            val p = camDist / (camDist - zr)
            sx[i] = cx + xr * p * s
            sy[i] = cy - yr * p * s
        }
        var n = 0
        for (f in 0 until m.fc) {
            val st = m.fs[f]
            val len = m.fl[f]
            var ccx = 0f; var ccy = 0f; var ccz = 0f
            for (k in 0 until len) {
                ccx += rx[st + k]; ccy += ry[st + k]; ccz += rz[st + k]
            }
            ccx /= len; ccy /= len; ccz /= len
            val bx = m.fnx[f]; val by = m.fny[f]; val bz = m.fnz[f]
            val nx = m00 * bx + m01 * by + m02 * bz
            val ny = m10 * bx + m11 * by + m12 * bz
            val nz = m20 * bx + m21 * by + m22 * bz
            if (nx * -ccx + ny * -ccy + nz * (camDist - ccz) > 0f) {
                fNx[f] = nx; fNy[f] = ny; fNz[f] = nz
                depth[f] = ccz
                vis[n++] = f
            }
        }
        for (i in 1 until n) {
            val key = vis[i]
            val kd = depth[key]
            var j = i - 1
            while (j >= 0 && depth[vis[j]] > kd) {
                vis[j + 1] = vis[j]
                j--
            }
            vis[j + 1] = key
        }
        for (q in 0 until n) {
            val f = vis[q]
            val st = m.fs[f]
            val len = m.fl[f]
            var px = 0f; var py = 0f
            for (k in 0 until len) {
                px += sx[st + k]; py += sy[st + k]
            }
            px /= len; py /= len
            var r2 = 0f
            for (k in 0 until len) {
                val dx = sx[st + k] - px
                val dy = sy[st + k] - py
                r2 = max(r2, dx * dx + dy * dy)
            }
            val grow = 1f + 0.9f / max(sqrt(r2), 1f)
            path.reset()
            for (k in 0 until len) {
                val X = px + (sx[st + k] - px) * grow
                val Y = py + (sy[st + k] - py) * grow
                if (k == 0) path.moveTo(X, Y) else path.lineTo(X, Y)
            }
            path.close()
            facePaint.color = shade(fNx[f], fNy[f], fNz[f], m.mat[f])
            canvas.drawPath(path, facePaint)
        }
    }
    private fun shade(nx: Float, ny: Float, nz: Float, mat: Int): Int {
        val d1 = max(0f, nx * l1x + ny * l1y + nz * l1z)
        val d2 = max(0f, nx * l2x + ny * l2y + nz * l2z)
        val sp = max(0f, nx * hx + ny * hy + nz * hz).pow(22f)
        val rim = (1f - max(0f, nz)).pow(3f)
        val e = max(0f, sin(ny * 4.6f + nx * 2.2f + 0.8f))
        val env = e * e
        val k = 0.24f + 0.74f * d1 + 0.30f * env
        val bR: Float
        val bG: Float
        val bB: Float
        if (mat == 0) {
            bR = 255f; bG = 200f; bB = 84f
        } else {
            bR = 255f; bG = 234f; bB = 180f
        }
        val r = bR * k + 124f * 0.32f * d2 + 255f * sp * 0.8f + 236f * rim * 0.40f
        val g = bG * k + 58f * 0.32f * d2 + 255f * sp * 0.8f + 72f * rim * 0.40f
        val b = bB * k + 237f * 0.32f * d2 + 255f * sp * 0.8f + 153f * rim * 0.40f
        return Color.rgb(
            r.toInt().coerceIn(0, 255),
            g.toInt().coerceIn(0, 255),
            b.toInt().coerceIn(0, 255)
        )
    }
}
