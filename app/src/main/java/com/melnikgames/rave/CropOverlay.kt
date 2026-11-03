package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
class FreeCropView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private var bmp: Bitmap? = null
    private val img = RectF()
    private val tmp = RectF()
    private var cl = 0f
    private var ct = 0f
    private var cr = 1f
    private var cb = 1f
    private var mode = 0
    private var lx = 0f
    private var ly = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint().apply { color = 0xB3000000.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
    }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f * d
        strokeCap = Paint.Cap.ROUND
    }
    fun setBitmap(b: Bitmap) {
        bmp = b
        resetCrop()
        layoutImage()
        invalidate()
    }
    fun resetCrop() {
        cl = 0f
        ct = 0f
        cr = 1f
        cb = 1f
        invalidate()
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        layoutImage()
    }
    private fun layoutImage() {
        val b = bmp ?: return
        if (width <= 0 || height <= 0) return
        val m = 16f * d
        val s = minOf((width - 2 * m) / b.width, (height - 2 * m) / b.height)
        if (s <= 0f) return
        val w = b.width * s
        val h = b.height * s
        img.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
    }
    private fun fill(r: RectF) {
        r.set(
            img.left + cl * img.width(),
            img.top + ct * img.height(),
            img.left + cr * img.width(),
            img.top + cb * img.height()
        )
    }
    private fun hit(x: Float, y: Float): Int {
        fill(tmp)
        val s = 30f * d
        val inY = y > tmp.top - s && y < tmp.bottom + s
        val inX = x > tmp.left - s && x < tmp.right + s
        var f = 0
        if (inY && Math.abs(x - tmp.left) < s) f = f or 1
        if (inX && Math.abs(y - tmp.top) < s) f = f or 2
        if (inY && Math.abs(x - tmp.right) < s) f = f or 4
        if (inX && Math.abs(y - tmp.bottom) < s) f = f or 8
        if ((f and 1) != 0 && (f and 4) != 0) {
            f = if (Math.abs(x - tmp.left) < Math.abs(x - tmp.right)) f and 4.inv() else f and 1.inv()
        }
        if ((f and 2) != 0 && (f and 8) != 0) {
            f = if (Math.abs(y - tmp.top) < Math.abs(y - tmp.bottom)) f and 8.inv() else f and 2.inv()
        }
        if (f == 0 && tmp.contains(x, y)) f = 16
        return f
    }
    private fun applyMove(ddx: Float, ddy: Float) {
        if (img.width() <= 0f || img.height() <= 0f) return
        val dx = ddx / img.width()
        val dy = ddy / img.height()
        val minX = minOf(0.9f, 56f * d / img.width())
        val minY = minOf(0.9f, 56f * d / img.height())
        if (mode == 16) {
            val w = cr - cl
            val h = cb - ct
            cl = (cl + dx).coerceIn(0f, maxOf(0f, 1f - w))
            cr = cl + w
            ct = (ct + dy).coerceIn(0f, maxOf(0f, 1f - h))
            cb = ct + h
            return
        }
        if ((mode and 1) != 0) cl = (cl + dx).coerceIn(0f, maxOf(0f, cr - minX))
        if ((mode and 4) != 0) cr = (cr + dx).coerceIn(minOf(1f, cl + minX), 1f)
        if ((mode and 2) != 0) ct = (ct + dy).coerceIn(0f, maxOf(0f, cb - minY))
        if ((mode and 8) != 0) cb = (cb + dy).coerceIn(minOf(1f, ct + minY), 1f)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bmp == null || img.width() <= 0f) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mode = hit(e.x, e.y)
                lx = e.x
                ly = e.y
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (mode != 0) {
                    applyMove(e.x - lx, e.y - ly)
                    lx = e.x
                    ly = e.y
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> mode = 0
        }
        return true
    }
    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        if (img.width() <= 0f) return
        canvas.drawBitmap(b, null, img, paint)
        fill(tmp)
        val w = width.toFloat()
        val h = height.toFloat()
        val l = tmp.left
        val t = tmp.top
        val r = tmp.right
        val bt = tmp.bottom
        canvas.drawRect(0f, 0f, w, t, shade)
        canvas.drawRect(0f, bt, w, h, shade)
        canvas.drawRect(0f, t, l, bt, shade)
        canvas.drawRect(r, t, w, bt, shade)
        val fw = r - l
        val fh = bt - t
        for (i in 1..2) {
            canvas.drawLine(l + fw * i / 3f, t, l + fw * i / 3f, bt, grid)
            canvas.drawLine(l, t + fh * i / 3f, r, t + fh * i / 3f, grid)
        }
        canvas.drawRect(tmp, border)
        val arm = 22f * d
        canvas.drawLine(l, t, l + arm, t, handle)
        canvas.drawLine(l, t, l, t + arm, handle)
        canvas.drawLine(r, t, r - arm, t, handle)
        canvas.drawLine(r, t, r, t + arm, handle)
        canvas.drawLine(l, bt, l + arm, bt, handle)
        canvas.drawLine(l, bt, l, bt - arm, handle)
        canvas.drawLine(r, bt, r - arm, bt, handle)
        canvas.drawLine(r, bt, r, bt - arm, handle)
        val mx = (l + r) / 2f
        val my = (t + bt) / 2f
        val e = 14f * d
        canvas.drawLine(mx - e, t, mx + e, t, handle)
        canvas.drawLine(mx - e, bt, mx + e, bt, handle)
        canvas.drawLine(l, my - e, l, my + e, handle)
        canvas.drawLine(r, my - e, r, my + e, handle)
    }
    fun getCropped(): Bitmap? {
        val b = bmp ?: return null
        val x = (cl * b.width).toInt().coerceIn(0, b.width - 1)
        val y = (ct * b.height).toInt().coerceIn(0, b.height - 1)
        val w = ((cr - cl) * b.width).toInt().coerceIn(1, b.width - x)
        val h = ((cb - ct) * b.height).toInt().coerceIn(1, b.height - y)
        return Bitmap.createBitmap(b, x, y, w, h)
    }
}
class ChatCropOverlay(
    private val act: Activity,
    private val anchor: View,
    private val src: Uri,
    private val onDone: (Uri?) -> Unit
) : FrameLayout(act) {
    private val ui = Handler(Looper.getMainLooper())
    private val cropView = FreeCropView(act)
    private val btnDone = Button(act)
    private var host: FrameLayout? = null
    private var closed = false
    private var busy = false
    private val gl = ViewTreeObserver.OnGlobalLayoutListener { place() }
    init {
        val d = resources.displayMetrics.density
        setBackgroundColor(0xFF0E0A1F.toInt())
        isClickable = true
        isFocusable = true
        val cvLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        cvLp.topMargin = (24 * d).toInt()
        cvLp.bottomMargin = (56 * d).toInt()
        addView(cropView, cvLp)
        val hint = TextView(act)
        hint.text = "Тяните углы и края рамки"
        hint.setTextColor(0xFFA8A1C7.toInt())
        hint.textSize = 12f
        hint.gravity = Gravity.CENTER
        val hlp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        hlp.gravity = Gravity.TOP
        hlp.topMargin = (6 * d).toInt()
        addView(hint, hlp)
        val bar = LinearLayout(act)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        val btnCancel = Button(act)
        btnCancel.text = "Отмена"
        btnCancel.isAllCaps = false
        btnCancel.textSize = 14f
        btnCancel.minWidth = 0
        btnCancel.minimumWidth = 0
        val btnReset = Button(act)
        btnReset.text = "Сброс"
        btnReset.isAllCaps = false
        btnReset.textSize = 14f
        btnReset.minWidth = 0
        btnReset.minimumWidth = 0
        btnDone.text = "Готово"
        btnDone.isAllCaps = false
        btnDone.textSize = 14f
        btnDone.minWidth = 0
        btnDone.minimumWidth = 0
        btnDone.isEnabled = false
        val blp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        blp.setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        bar.addView(btnCancel, LinearLayout.LayoutParams(blp))
        bar.addView(btnReset, LinearLayout.LayoutParams(blp))
        bar.addView(btnDone, LinearLayout.LayoutParams(blp))
        val barLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (56 * d).toInt()
        )
        barLp.gravity = Gravity.BOTTOM
        barLp.setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        addView(bar, barLp)
        btnCancel.setOnClickListener { close(null) }
        btnReset.setOnClickListener { cropView.resetCrop() }
        btnDone.setOnClickListener { doCrop() }
    }
    fun attachTo(h: FrameLayout) {
        host = h
        try {
            val imm = act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val tok = act.currentFocus?.windowToken ?: h.windowToken
            if (tok != null) imm.hideSoftInputFromWindow(tok, 0)
        } catch (e: Exception) {
        }
        h.addView(this, FrameLayout.LayoutParams(maxOf(1, anchor.width), maxOf(1, anchor.height)))
        place()
        h.viewTreeObserver.addOnGlobalLayoutListener(gl)
        Thread {
            try {
                act.cacheDir.listFiles()?.forEach { if (it.name.startsWith("chat_crop_")) it.delete() }
            } catch (e: Exception) {
            }
            val bmp = loadBitmap()
            ui.post {
                if (closed) return@post
                if (bmp == null) {
                    toast("Не удалось открыть фото")
                    close(null)
                } else {
                    cropView.setBitmap(bmp)
                    btnDone.isEnabled = true
                }
            }
        }.start()
    }
    fun dismiss() {
        if (closed) return
        closed = true
        detachFromHost()
    }
    private fun close(result: Uri?) {
        if (closed) return
        closed = true
        detachFromHost()
        onDone(result)
    }
    private fun detachFromHost() {
        val h = host ?: return
        host = null
        try {
            val vto = h.viewTreeObserver
            if (vto.isAlive) vto.removeOnGlobalLayoutListener(gl)
        } catch (e: Exception) {
        }
        h.removeView(this)
    }
    private fun place() {
        val h = host ?: return
        if (closed) return
        if (!anchor.isShown || anchor.width <= 0 || anchor.height <= 0) {
            if (visibility != View.GONE) visibility = View.GONE
            return
        }
        if (visibility != View.VISIBLE) visibility = View.VISIBLE
        val a = IntArray(2)
        val o = IntArray(2)
        anchor.getLocationInWindow(a)
        h.getLocationInWindow(o)
        val nl = a[0] - o[0]
        val nt = a[1] - o[1]
        val lp = (layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(anchor.width, anchor.height)
        if (lp.width == anchor.width && lp.height == anchor.height &&
            lp.leftMargin == nl && lp.topMargin == nt
        ) return
        lp.width = anchor.width
        lp.height = anchor.height
        lp.leftMargin = nl
        lp.topMargin = nt
        lp.gravity = Gravity.TOP or Gravity.START
        layoutParams = lp
    }
    private fun doCrop() {
        if (busy || closed) return
        busy = true
        btnDone.isEnabled = false
        val bmp = try {
            cropView.getCropped()
        } catch (e: Throwable) {
            null
        }
        if (bmp == null) {
            busy = false
            btnDone.isEnabled = true
            toast("Не удалось обрезать")
            return
        }
        Thread {
            var out: Uri? = null
            try {
                val f = File(act.cacheDir, "chat_crop_" + System.currentTimeMillis() + ".jpg")
                FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                out = Uri.fromFile(f)
            } catch (e: Exception) {
            }
            val res = out
            ui.post {
                if (closed) return@post
                if (res == null) {
                    busy = false
                    btnDone.isEnabled = true
                    toast("Не удалось сохранить")
                } else {
                    close(res)
                }
            }
        }.start()
    }
    private fun toast(msg: String) {
        Toast.makeText(act, msg, Toast.LENGTH_SHORT).show()
    }
    private fun loadBitmap(): Bitmap? {
        return try {
            val cr = act.contentResolver
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            cr.openInputStream(src)?.use { BitmapFactory.decodeStream(it, null, o) }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / s > 2048) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            val bm = cr.openInputStream(src)?.use { BitmapFactory.decodeStream(it, null, o2) }
                ?: return null
            var deg = 0
            try {
                cr.openInputStream(src)?.use { st ->
                    val ex = ExifInterface(st)
                    when (ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> deg = 90
                        ExifInterface.ORIENTATION_ROTATE_180 -> deg = 180
                        ExifInterface.ORIENTATION_ROTATE_270 -> deg = 270
                    }
                }
            } catch (e: Exception) {
            }
            if (deg == 0) {
                bm
            } else {
                val m = Matrix()
                m.postRotate(deg.toFloat())
                val rot = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
                if (rot !== bm) bm.recycle()
                rot
            }
        } catch (e: Throwable) {
            null
        }
    }
}
