package com.melnikgames.rave
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
import com.melnikgames.rave.WatchActivity.Companion.PHOTO_PICK_TIMEOUT_MS
internal class WatchChatStyle(private val a: WatchActivity) {
    companion object {
        const val REQUEST_WALLPAPER = 4102
    }
    private val b get() = a.b
    private val handler get() = a.handler
    private val BUBBLE_PALETTE = intArrayOf(
        0xFF8B5CF6.toInt(), 0xFF6366F1.toInt(), 0xFF3B82F6.toInt(), 0xFF06B6D4.toInt(),
        0xFF10B981.toInt(), 0xFF84CC16.toInt(), 0xFFEAB308.toInt(), 0xFFF97316.toInt(),
        0xFFEF4444.toInt(), 0xFFEC4899.toInt(), 0xFFD946EF.toInt(), 0xFF64748B.toInt(),
        0xFF1F2937.toInt(), 0xFFFFFFFF.toInt()
    )
    private var wallpaperView: ImageView? = null
    private var wallpaperB64: String? = null
    private var wallpaperToken = 0
    private var myBubbleColor: Int? = null
    private var bubbleButton: StyleIconView? = null
    fun setupChatStyle() {
        val d = a.resources.displayMetrics.density
        val prefs = a.getSharedPreferences("rave_ui", Context.MODE_PRIVATE)
        myBubbleColor = if (prefs.contains("bubble_color")) prefs.getInt("bubble_color", 0) else null
        val area = b.chatArea
        val rv = b.recyclerChat
        val idx = area.indexOfChild(rv)
        if (idx < 0) return
        val rvLp = rv.layoutParams
        area.removeView(rv)
        val frame = FrameLayout(a)
        area.addView(frame, idx, rvLp)
        val wp = ImageView(a)
        wp.scaleType = ImageView.ScaleType.CENTER_CROP
        wp.setColorFilter(0x59000000, android.graphics.PorterDuff.Mode.SRC_ATOP)
        wp.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        wp.visibility = View.GONE
        frame.addView(
            wp,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        wallpaperView = wp
        frame.addView(
            rv,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val size = (36 * d).toInt()
        val gap = (6 * d).toInt()
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(styleIcon(StyleIconView.WALLPAPER, "Обои чата", size, 0) { showWallpaperMenu() })
        val bb = styleIcon(StyleIconView.BUBBLE, "Цвет пузырей", size, gap) { showBubbleColorDialog() }
        bubbleButton = bb
        row.addView(bb)
        val gb = styleIcon(StyleIconView.GRADIENT, "Градиентный фон", size, gap) {
            setGradientEnabled(!gradientEnabled)
        }
        gradientToggleView = gb
        row.addView(gb)
        val rowLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        )
        rowLp.topMargin = gap
        rowLp.marginEnd = gap
        frame.addView(row, rowLp)
        refreshGradientToggle()
        refreshBubbleButton()
    }
    private fun styleIcon(
        kind: Int,
        desc: String,
        size: Int,
        gap: Int,
        onClick: () -> Unit
    ): StyleIconView {
        val v = StyleIconView(a, kind)
        v.contentDescription = desc
        val lp = LinearLayout.LayoutParams(size, size)
        lp.marginStart = gap
        v.layoutParams = lp
        v.setOnClickListener { onClick() }
        return v
    }
    private fun refreshBubbleButton() {
        bubbleButton?.setAccent(myBubbleColor)
    }
    fun attachChatStyle(room: DatabaseReference) {
        a.listen(room.child("wallpaper"), a.wValueListener { s ->
            applyWallpaper(s.child("data").value as? String)
        })
        a.listen(room.child("style").child("bubble"), a.wValueListener { s ->
            val map = HashMap<String, Int>()
            for (c in s.children) {
                val k = c.key ?: continue
                val v = (c.value as? Number)?.toLong()?.toInt() ?: continue
                map[k] = v
            }
            a.adapter.setBubbleColors(map)
        })
        val mine = myBubbleColor
        if (mine != null && a.uid.isNotEmpty()) {
            room.child("style").child("bubble").child(a.uid).setValue(mine)
        }
    }
    private val backdrop: ChatBackdropDrawable by lazy {
        ChatBackdropDrawable().also { b.chatArea.background = it }
    }
    private fun applyWallpaper(b64: String?) {
        if (b64 == wallpaperB64) return
        wallpaperB64 = b64
        val data: String = b64 ?: ""
        val token = ++wallpaperToken
        if (data.isEmpty()) {
            backdrop.setWallpaper(null)
            return
        }
        Thread {
            var bmp: android.graphics.Bitmap? = null
            try {
                bmp = SafeBitmap.decode(data, 1600)
            } catch (e: Exception) {
            } catch (e: OutOfMemoryError) {
            }
            val result = bmp
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed || token != wallpaperToken) return@runOnUiThread
                backdrop.setWallpaper(result)
            }
        }.start()
    }
    private fun showWallpaperMenu() {
        val has = !wallpaperB64.isNullOrEmpty()
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(Pair("Выбрать из галереи", { openWallpaperPicker() }))
        if (has) items.add(Pair("Убрать обои", { removeWallpaper() }))
        NearlyDialog.list(a, "Обои чата", "Видны всем в комнате", items)
    }
    private fun openWallpaperPicker() {
        val m = a.wMedia
        m.pickingPhoto = true
        handler.removeCallbacks(m.pickTimeoutRunnable)
        handler.postDelayed(m.pickTimeoutRunnable, PHOTO_PICK_TIMEOUT_MS)
        try {
            Photos.pick(a, REQUEST_WALLPAPER, "Выбери обои")
        } catch (e: Exception) {
            m.pickingPhoto = false
            handler.removeCallbacks(m.pickTimeoutRunnable)
            a.wToast(a.getString(R.string.photo_failed))
        }
    }
    fun handleWallpaperResult(resultCode: Int, data: Intent?) {
        val m = a.wMedia
        m.pickingPhoto = false
        handler.removeCallbacks(m.pickTimeoutRunnable)
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        a.wToast("Обработка обоев…")
        Photos.encodeAsync(a, uri) { base64 ->
            if (a.isFinishing || a.isDestroyed) return@encodeAsync
            if (base64 == null) {
                a.wToast(a.getString(R.string.photo_failed))
            } else {
                publishWallpaper(base64)
            }
        }
    }
    private fun publishWallpaper(base64: String) {
        if (a.uid.isEmpty()) return
        val m = hashMapOf<String, Any>(
            "data" to base64,
            "by" to a.uid,
            "ts" to ServerValue.TIMESTAMP
        )
        Fb.room(a.roomId).child("wallpaper").setValue(m)
            .addOnFailureListener { a.wToast("Не удалось сохранить обои") }
    }
    private fun removeWallpaper() {
        Fb.room(a.roomId).child("wallpaper").removeValue()
    }
    private fun showBubbleColorDialog() {
        val d = a.resources.displayMetrics.density
        val margin = (3 * d).toInt()
        val cellTotal = NearlyDialog.contentWidthPx(a) / 7
        val circle = cellTotal - margin * 2
        val grid = android.widget.GridLayout(a)
        grid.columnCount = 7
        var dlg: android.app.Dialog? = null
        for (c in BUBBLE_PALETTE) {
            val v = View(a)
            val shape = android.graphics.drawable.GradientDrawable()
            shape.shape = android.graphics.drawable.GradientDrawable.OVAL
            shape.setColor(c)
            if (c == myBubbleColor) {
                val ringColor = if (c == 0xFFFFFFFF.toInt()) 0xFF4CC2A1.toInt() else Color.WHITE
                shape.setStroke((3 * d).toInt(), ringColor)
            } else {
                shape.setStroke((1 * d).toInt(), 0x33FFFFFF)
            }
            v.background = shape
            val lp = android.widget.GridLayout.LayoutParams()
            lp.width = circle
            lp.height = circle
            lp.setMargins(margin, margin, margin, margin)
            v.layoutParams = lp
            v.setOnClickListener {
                dlg?.dismiss()
                setMyBubbleColor(c)
            }
            grid.addView(v)
        }
        dlg = NearlyDialog.show(
            a,
            "Цвет сообщений",
            "Твои сообщения увидят все в комнате",
            grid,
            listOf(
                NearlyDialog.Action("Сбросить") { setMyBubbleColor(null) },
                NearlyDialog.Action("Отмена")
            )
        )
    }
    private fun setMyBubbleColor(c: Int?) {
        val prefs = a.getSharedPreferences("rave_ui", Context.MODE_PRIVATE)
        if (c == null) {
            prefs.edit().remove("bubble_color").apply()
        } else {
            prefs.edit().putInt("bubble_color", c).apply()
        }
        myBubbleColor = c
        refreshBubbleButton()
        if (a.uid.isEmpty()) return
        val ref = Fb.room(a.roomId).child("style").child("bubble").child(a.uid)
        if (c == null) ref.removeValue() else ref.setValue(c)
    }
    private val GRADIENT_INTERVAL_MS = 3000L
    private var gradientEnabled = false
    private var gradientToggleView: StyleIconView? = null
    private var gradDrawable: GradientDrawable? = null
    private var gradAnim: ValueAnimator? = null
    private var gradCur = intArrayOf(0xFF0F1113.toInt(), 0xFF0F1113.toInt())
    private var gradExecutor: java.util.concurrent.ExecutorService? = null
    @Volatile private var gradSampling = false
    private var gradLastBucket = -1L
    private val gradientRunnable = object : Runnable {
        override fun run() {
            sampleGradient()
            handler.postDelayed(this, GRADIENT_INTERVAL_MS)
        }
    }
    fun setupGradientToggle() {
        val prefs = a.getSharedPreferences("rave_ui", Context.MODE_PRIVATE)
        gradientEnabled = prefs.getBoolean("chat_gradient", false)
        refreshGradientToggle()
    }
    private fun refreshGradientToggle() {
        gradientToggleView?.alpha = if (gradientEnabled) 1f else 0.35f
    }
    private fun setGradientEnabled(on: Boolean) {
        gradientEnabled = on
        a.getSharedPreferences("rave_ui", Context.MODE_PRIVATE).edit().putBoolean("chat_gradient", on).apply()
        refreshGradientToggle()
        if (on) {
            a.wToast("Градиентный фон: вкл")
            if (a.attached) startGradient()
        } else {
            a.wToast("Градиентный фон: выкл")
            stopGradient()
            backdrop.setBase(null)
            gradDrawable = null
            gradientToggleView?.setGradient(0, 0)
            gradCur = intArrayOf(0xFF0F1113.toInt(), 0xFF0F1113.toInt())
        }
    }
    fun startGradient() {
        if (!gradientEnabled) return
        gradLastBucket = -1L
        handler.removeCallbacks(gradientRunnable)
        handler.post(gradientRunnable)
    }
    fun stopGradient() {
        handler.removeCallbacks(gradientRunnable)
        gradAnim?.cancel()
        gradAnim = null
        gradLastBucket = -1L
        gradSampling = false
        gradExecutor?.shutdownNow()
        gradExecutor = null
    }
    private fun sampleGradient() {
        if (!gradientEnabled || !a.attached || gradSampling) return
        val p = a.player ?: return
        val posMs = maxOf(0L, p.currentPosition)
        val bucket = posMs / 2000L
        if (bucket == gradLastBucket) return
        gradLastBucket = bucket
        gradSampling = true
        val uri = Uri.parse(a.video.uri)
        val app = a.applicationContext
        val ex = gradExecutor ?: java.util.concurrent.Executors.newSingleThreadExecutor()
            .also { gradExecutor = it }
        try {
            ex.execute {
                var colors: IntArray? = null
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(app, uri)
                    val frame: Bitmap? = if (Build.VERSION.SDK_INT >= 27) {
                        r.getScaledFrameAtTime(
                            posMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 48, 48
                        )
                    } else {
                        r.getFrameAtTime(posMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                    if (frame != null) {
                        colors = frameColors(frame)
                        frame.recycle()
                    }
                } catch (e: Exception) {
                } catch (e: OutOfMemoryError) {
                } finally {
                    try { r.release() } catch (e: Exception) { }
                }
                gradSampling = false
                val c = colors
                if (c != null) {
                    a.runOnUiThread {
                        if (!a.isFinishing && !a.isDestroyed) applyGradient(c[0], c[1])
                    }
                }
            }
        } catch (e: Exception) {
            gradSampling = false
        }
    }
    private fun frameColors(src: Bitmap): IntArray {
        val s = Bitmap.createScaledBitmap(src, 8, 8, true)
        val px = IntArray(64)
        s.getPixels(px, 0, 8, 0, 0, 8, 8)
        if (s !== src) s.recycle()
        val hsv = FloatArray(3)
        val acc = FloatArray(8) // top r,g,b,w, bottom r,g,b,w
        for (i in 0 until 64) {
            val c = px[i]
            Color.colorToHSV(c, hsv)
            val w = 0.15f + hsv[1] * hsv[2]
            val o = if (i < 32) 0 else 4
            acc[o] += Color.red(c) * w
            acc[o + 1] += Color.green(c) * w
            acc[o + 2] += Color.blue(c) * w
            acc[o + 3] += w
        }
        return intArrayOf(
            muteColor(acc[0] / acc[3], acc[1] / acc[3], acc[2] / acc[3]),
            muteColor(acc[4] / acc[7], acc[5] / acc[7], acc[6] / acc[7])
        )
    }
    private fun muteColor(r: Float, g: Float, bl: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(Color.rgb(r.toInt(), g.toInt(), bl.toInt()), hsv)
        hsv[1] = minOf(1f, hsv[1] * 1.15f)
        hsv[2] = hsv[2].coerceIn(0.14f, 0.40f)
        return Color.HSVToColor(hsv)
    }
    private fun applyGradient(top: Int, bottom: Int) {
        if (!gradientEnabled || !a.attached) return
        val gd = gradDrawable ?: GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, gradCur.copyOf()
        ).also { gradDrawable = it }
        backdrop.setBase(gd)
        gradAnim?.cancel()
        val from = gradCur.copyOf()
        val ev = ArgbEvaluator()
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = 1500L
        anim.addUpdateListener { va ->
            val f = va.animatedFraction
            val cur = intArrayOf(
                ev.evaluate(f, from[0], top) as Int,
                ev.evaluate(f, from[1], bottom) as Int
            )
            gradCur = cur
            gd.setColors(cur)
            gradientToggleView?.setGradient(cur[0], cur[1])
        }
        gradAnim = anim
        anim.start()
    }
}
