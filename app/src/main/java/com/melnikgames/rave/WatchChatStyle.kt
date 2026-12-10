package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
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
        0xFFA78BFA.toInt(), 0xFFF472B6.toInt(), 0xFFEAB308.toInt(), 0xFFF97316.toInt(),
        0xFFEF4444.toInt(), 0xFFEC4899.toInt(), 0xFFD946EF.toInt(), 0xFF64748B.toInt(),
        0xFF1F2937.toInt(), 0xFFFFFFFF.toInt()
    )
    private var wallpaperView: ImageView? = null
    private var wallpaperB64: String? = null
    private var wallpaperToken = 0
    private var myBubbleColor: Int? = null
    private var bubbleButton: ImageView? = null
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
        row.addView(styleButton(R.drawable.ic_style_wallpaper, "Обои чата", size, 0) { showWallpaperMenu() })
        val bb = styleButton(R.drawable.ic_style_bubble, "Цвет пузырей", size, gap) { showBubbleColorDialog() }
        bubbleButton = bb
        row.addView(bb)
        val rowLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        )
        rowLp.topMargin = gap
        rowLp.marginEnd = gap
        frame.addView(row, rowLp)
        refreshBubbleButton()
    }
    private fun styleButton(
        iconRes: Int,
        desc: String,
        size: Int,
        gap: Int,
        onClick: () -> Unit
    ): ImageView {
        val v = ImageView(a)
        v.setImageResource(iconRes)
        v.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = (size * 0.24f).toInt()
        v.setPadding(pad, pad, pad, pad)
        v.contentDescription = desc
        val lp = LinearLayout.LayoutParams(size, size)
        lp.marginStart = gap
        v.layoutParams = lp
        v.setOnClickListener { onClick() }
        paintStyleButton(v, null)
        return v
    }
    private fun paintStyleButton(v: ImageView, fill: Int?) {
        val d = a.resources.displayMetrics.density
        val shape = GradientDrawable()
        shape.shape = GradientDrawable.OVAL
        shape.setColor(fill ?: 0x99000000.toInt())
        if (fill != null) shape.setStroke((1 * d).toInt().coerceAtLeast(1), 0x33FFFFFF)
        val mask = GradientDrawable()
        mask.shape = GradientDrawable.OVAL
        mask.setColor(Color.WHITE)
        v.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, mask)
        v.setColorFilter(if (fill != null) contrastOn(fill) else Color.WHITE, PorterDuff.Mode.SRC_IN)
    }
    private fun contrastOn(c: Int): Int {
        val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        return if (lum > 0.62f) 0xFF111111.toInt() else Color.WHITE
    }
    private fun refreshBubbleButton() {
        val v = bubbleButton ?: return
        paintStyleButton(v, myBubbleColor)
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
                val ringColor = if (c == 0xFFFFFFFF.toInt()) 0xFF8B5CF6.toInt() else Color.WHITE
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
}
