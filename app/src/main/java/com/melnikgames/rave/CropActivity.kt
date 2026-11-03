package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
class CropActivity : Activity() {
    private lateinit var cropView: CropView
    private lateinit var btnDone: Button
    private var aw = 1
    private var ah = 1
    private var busy = false
    private val ui = Handler(Looper.getMainLooper())
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        aw = intent.getIntExtra("aw", 1).coerceAtLeast(1)
        ah = intent.getIntExtra("ah", 1).coerceAtLeast(1)
        val uri = intent.data
        if (uri == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        try {
            cacheDir.listFiles()?.forEach { if (it.name.startsWith("crop_")) it.delete() }
        } catch (e: Exception) {
        }
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.fitsSystemWindows = true
        cropView = CropView(this, aw.toFloat() / ah.toFloat())
        root.addView(
            cropView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val hint = TextView(this)
        hint.text = "Двигайте и масштабируйте фото"
        hint.setTextColor(Color.WHITE)
        hint.textSize = 15f
        hint.gravity = Gravity.CENTER
        val hlp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        hlp.gravity = Gravity.TOP
        hlp.topMargin = dp(16)
        root.addView(hint, hlp)
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        val btnCancel = Button(this)
        btnCancel.text = "Отмена"
        btnDone = Button(this)
        btnDone.text = "Готово"
        btnDone.isEnabled = false
        val blp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        blp.setMargins(dp(8), 0, dp(8), 0)
        bar.addView(btnCancel, blp)
        bar.addView(btnDone, LinearLayout.LayoutParams(blp))
        val barLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        barLp.gravity = Gravity.BOTTOM
        barLp.setMargins(dp(8), 0, dp(8), dp(16))
        root.addView(bar, barLp)
        setContentView(root)
        btnCancel.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }
        btnDone.setOnClickListener {
            if (busy) return@setOnClickListener
            busy = true
            btnDone.isEnabled = false
            val outW: Int
            val outH: Int
            if (aw == ah) {
                outW = 512
                outH = 512
            } else {
                outW = 1440
                outH = 1440 * ah / aw
            }
            val bmp = try {
                cropView.getCropped(outW, outH)
            } catch (e: Throwable) {
                null
            }
            if (bmp == null) {
                busy = false
                btnDone.isEnabled = true
                Toast.makeText(this, "Не удалось обрезать", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Thread {
                var path: String? = null
                try {
                    val f = File(cacheDir, "crop_" + System.currentTimeMillis() + ".jpg")
                    FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    path = f.absolutePath
                } catch (e: Exception) {
                }
                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    if (path == null) {
                        busy = false
                        btnDone.isEnabled = true
                        Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_SHORT).show()
                    } else {
                        setResult(RESULT_OK, Intent().putExtra("cropPath", path))
                        finish()
                    }
                }
            }.start()
        }
        Thread {
            val bmp = loadBitmap(uri)
            ui.post {
                if (isFinishing || isDestroyed) return@post
                if (bmp == null) {
                    Toast.makeText(this, "Не удалось открыть фото", Toast.LENGTH_SHORT).show()
                    setResult(RESULT_CANCELED)
                    finish()
                } else {
                    cropView.setBitmap(bmp)
                    btnDone.isEnabled = true
                }
            }
        }.start()
    }
    private fun loadBitmap(uri: Uri): Bitmap? = try {
        Img.decode(this, uri) { w, h -> maxOf(w, h) > 2048 }
    } catch (e: Throwable) {
        null
    }
}
class CropView(ctx: Context, private val aspect: Float) : View(ctx) {
    private var bmp: Bitmap? = null
    private var scale = 1f
    private var minScale = 1f
    private var tx = 0f
    private var ty = 0f
    private var lastX = 0f
    private var lastY = 0f
    private val frame = RectF()
    private val drawMatrix = Matrix()
    private val dens = ctx.resources.displayMetrics.density
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint().apply { color = 0xB0000000.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * dens
    }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 1f * dens
    }
    private val scaleDetector = ScaleGestureDetector(ctx,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoomBy(d.scaleFactor, d.focusX, d.focusY)
                return true
            }
        })
    fun setBitmap(b: Bitmap) {
        bmp = b
        resetImage()
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val m = 24f * dens
        var fw = w - 2 * m
        var fh = fw / aspect
        val maxH = h * 0.75f
        if (fh > maxH) {
            fh = maxH
            fw = fh * aspect
        }
        frame.set((w - fw) / 2f, (h - fh) / 2f, (w + fw) / 2f, (h + fh) / 2f)
        resetImage()
    }
    private fun resetImage() {
        val b = bmp ?: return
        if (frame.width() <= 0f) return
        minScale = maxOf(frame.width() / b.width, frame.height() / b.height)
        scale = minScale
        tx = frame.centerX() - b.width * scale / 2f
        ty = frame.centerY() - b.height * scale / 2f
        invalidate()
    }
    private fun clamp() {
        val b = bmp ?: return
        val sw = b.width * scale
        val sh = b.height * scale
        tx = minOf(frame.left, maxOf(frame.right - sw, tx))
        ty = minOf(frame.top, maxOf(frame.bottom - sh, ty))
    }
    private fun zoomBy(f: Float, fx: Float, fy: Float) {
        if (bmp == null) return
        val ns = (scale * f).coerceIn(minScale, minScale * 8f)
        val real = ns / scale
        tx = fx - (fx - tx) * real
        ty = fy - (fy - ty) * real
        scale = ns
        clamp()
        invalidate()
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && e.pointerCount == 1) {
                    tx += e.x - lastX
                    ty += e.y - lastY
                    clamp()
                    invalidate()
                }
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = if (e.actionIndex == 0) 1 else 0
                lastX = e.getX(idx)
                lastY = e.getY(idx)
            }
        }
        return true
    }
    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        drawMatrix.reset()
        drawMatrix.postScale(scale, scale)
        drawMatrix.postTranslate(tx, ty)
        canvas.drawBitmap(b, drawMatrix, paint)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, frame.top, shade)
        canvas.drawRect(0f, frame.bottom, w, h, shade)
        canvas.drawRect(0f, frame.top, frame.left, frame.bottom, shade)
        canvas.drawRect(frame.right, frame.top, w, frame.bottom, shade)
        val fw = frame.width()
        val fh = frame.height()
        for (i in 1..2) {
            canvas.drawLine(frame.left + fw * i / 3f, frame.top, frame.left + fw * i / 3f, frame.bottom, grid)
            canvas.drawLine(frame.left, frame.top + fh * i / 3f, frame.right, frame.top + fh * i / 3f, grid)
        }
        canvas.drawRect(frame, border)
        if (aspect == 1f) canvas.drawOval(frame, border)
    }
    fun getCropped(w: Int, h: Int): Bitmap? {
        val b = bmp ?: return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)
        val m = Matrix()
        m.postScale(scale, scale)
        m.postTranslate(tx, ty)
        m.postTranslate(-frame.left, -frame.top)
        val k = w / frame.width()
        m.postScale(k, k)
        c.drawBitmap(b, m, paint)
        return out
    }
}
