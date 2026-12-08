package com.melnikgames.rave

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.database.ServerValue

internal class StickerVH(val box: FrameLayout, val iv: ImageView, val badge: TextView) : RecyclerView.ViewHolder(box)

/**
 * Панель стикеров, выезжает снизу поверх чата (чат с полем ввода поднимается над ней).
 * Нажатие отправляет стикер, удержание выбирает, «Удалить» убирает выбранный из моего списка.
 */
internal class StickerPanel(private val a: WatchActivity) {
    private val b get() = a.b
    private val d = a.resources.displayMetrics.density
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val red = 0xFFFF5252.toInt()
    private val textColor = ContextCompat.getColor(a, R.color.nm_text)
    private val dim = ContextCompat.getColor(a, R.color.nm_text_dim)
    private val accent = ContextCompat.getColor(a, R.color.nm_accent)
    private val accentSoft = ContextCompat.getColor(a, R.color.nm_accent_soft)
    private val stroke = ContextCompat.getColor(a, R.color.nm_stroke)
    private val surface2 = ContextCompat.getColor(a, R.color.nm_surface2)
    private val bgRes: Int = TypedValue().also {
        a.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
    }.resourceId

    private var root: LinearLayout? = null
    private lateinit var addBtn: TextView
    private lateinit var delBtn: TextView
    private lateinit var hintTv: TextView
    private lateinit var emptyTv: TextView
    private var selected: String? = null   // id выбранного стикера
    private var unlisten: (() -> Unit)? = null
    private var uploading = false
    private val adapter = StickerAdapter()

    private var shown = false
    private var shownAt = 0L
    private var panelH = 0
    private var progress = 0f
    private var anim: ValueAnimator? = null
    private var stickToBottom = false

    private val backCb = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            hide(true)
        }
    }

    // клавиатура открылась (нажали на поле ввода): панель закрываем сразу
    private val imeListener = ViewTreeObserver.OnGlobalLayoutListener {
        if (!shown || SystemClock.uptimeMillis() - shownAt < 700) return@OnGlobalLayoutListener
        val hostView = b.chatHost ?: return@OnGlobalLayoutListener
        val ins = ViewCompat.getRootWindowInsets(hostView)
        if (ins != null && ins.isVisible(WindowInsetsCompat.Type.ime())) hide(false)
    }

    init {
        (a as? ComponentActivity)?.let { it.onBackPressedDispatcher.addCallback(it, backCb) }
    }

    private fun dp(x: Int): Int = (x * d).toInt()

    private fun toast(msg: String) {
        if (!a.isFinishing && !a.isDestroyed) Toast.makeText(a, msg, Toast.LENGTH_SHORT).show()
    }

    private fun shape(fill: Int, strokeColor: Int, radiusDp: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(fill)
        g.cornerRadius = radiusDp * d
        g.setStroke((1 * d).toInt().coerceAtLeast(1), strokeColor)
        return g
    }

    private fun pill(label: String, color: Int): TextView {
        val t = TextView(a)
        t.text = label
        t.setTextColor(color)
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        t.setTypeface(t.typeface, Typeface.BOLD)
        t.gravity = Gravity.CENTER
        t.maxLines = 1
        t.minHeight = dp(36)
        t.setPadding(dp(12), 0, dp(12), 0)
        t.background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            shape(surface2, stroke, 12f),
            shape(surface2, stroke, 12f)
        )
        t.isClickable = true
        t.isFocusable = true
        return t
    }

    private fun build(): LinearLayout {
        val r = LinearLayout(a)
        r.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(NearlyDialog.BG_COLOR)
        val rad = 20 * d
        bg.cornerRadii = floatArrayOf(rad, rad, rad, rad, 0f, 0f, 0f, 0f)
        r.background = bg
        r.elevation = 8 * d
        r.isClickable = true   // касания не проваливаются в чат под панелью
        r.setPadding(dp(12), dp(10), dp(12), dp(8))

        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(a)
        title.text = "Стикеры"
        title.setTextColor(textColor)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        val tlp = LinearLayout.LayoutParams(0, WRAP, 1f)
        tlp.leftMargin = dp(4)
        head.addView(title, tlp)
        addBtn = pill("Добавить", accent)
        delBtn = pill("Удалить", dim)
        val alp = LinearLayout.LayoutParams(WRAP, WRAP)
        alp.rightMargin = dp(6)
        head.addView(addBtn, alp)
        head.addView(delBtn, LinearLayout.LayoutParams(WRAP, WRAP))
        val bot = ImageButton(a)
        bot.setImageResource(R.drawable.ic_bot)
        bot.imageTintList = ColorStateList.valueOf(dim)
        if (bgRes != 0) bot.setBackgroundResource(bgRes) else bot.background = null
        bot.contentDescription = "Бот Nearly"
        bot.setOnClickListener {
            try {
                a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/NearlyAgent")))
            } catch (e: Exception) {
                toast("Не удалось открыть Telegram")
            }
        }
        head.addView(bot, LinearLayout.LayoutParams(dp(40), dp(40)))
        val close = ImageButton(a)
        close.setImageResource(R.drawable.ic_close)
        if (bgRes != 0) close.setBackgroundResource(bgRes) else close.background = null
        close.contentDescription = a.getString(R.string.cancel)
        close.setOnClickListener { hide(true) }
        val clp = LinearLayout.LayoutParams(dp(40), dp(40))
        clp.leftMargin = dp(2)
        head.addView(close, clp)
        r.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        val rv = RecyclerView(a)
        rv.layoutManager = GridLayoutManager(a, 4)
        rv.adapter = adapter
        rv.overScrollMode = View.OVER_SCROLL_NEVER
        emptyTv = TextView(a)
        emptyTv.text = "Пока пусто. Нажми «Добавить» и выбери картинку из галереи."
        emptyTv.setTextColor(dim)
        emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        emptyTv.gravity = Gravity.CENTER
        emptyTv.setPadding(dp(24), 0, dp(24), 0)
        val body = FrameLayout(a)
        body.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
        body.addView(emptyTv, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        val blp = LinearLayout.LayoutParams(MATCH, 0, 1f)
        blp.topMargin = dp(6)
        r.addView(body, blp)

        hintTv = TextView(a)
        hintTv.setTextColor(dim)
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        hintTv.setPadding(dp(4), dp(4), dp(4), 0)
        r.addView(hintTv, LinearLayout.LayoutParams(MATCH, WRAP))

        delBtn.setOnClickListener {
            val s = selected
            val item = if (s == null) null else Stickers.items.firstOrNull { it.id == s }
            if (item == null) {
                toast("Удерживай стикер, чтобы выбрать его")
            } else {
                Stickers.delete(a.uid, item)
                selected = null
            }
        }
        addBtn.setOnClickListener {
            if (uploading) return@setOnClickListener
            if (Stickers.items.size >= Stickers.MAX) {
                toast("Можно не больше " + Stickers.MAX + " стикеров")
            } else {
                pickImage()
            }
        }
        return r
    }

    private fun refresh() {
        if (root == null) return
        val list = Stickers.items
        val sel = selected
        if (sel != null && list.none { it.id == sel }) selected = null
        adapter.items = list
        adapter.notifyDataSetChanged()
        emptyTv.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        hintTv.text = if (list.isEmpty()) "" else
            list.size.toString() + " / " + Stickers.MAX + "  ·  нажми, чтобы отправить, удерживай, чтобы выбрать"
        delBtn.setTextColor(if (selected != null) red else dim)
    }

    private fun toggleSelect(id: String) {
        selected = if (selected == id) null else id
        refresh()
    }

    private fun onTap(item: Stickers.Item) {
        if (selected != null) toggleSelect(item.id) else send(item.url)
    }

    private fun send(url: String) {
        if (a.uid.isEmpty() || a.isFinishing || a.isDestroyed) return
        val msg = hashMapOf<String, Any>(
            "uid" to a.uid,
            "name" to a.store.userName.take(60),
            "text" to "",
            "stickerUrl" to url,
            "ts" to ServerValue.TIMESTAMP
        )
        a.wChat.putReply(msg)
        Fb.room(a.roomId).child("messages").push().setValue(msg)
            .addOnFailureListener { e ->
                StickerLog.fail(a, "Firebase: стикер не записан в базу", e)
            }
        a.wChat.cancelReply()
    }

    // ---------- добавление из галереи ----------
    private fun beginPick() {
        a.wMedia.pickingPhoto = true
        a.handler.removeCallbacks(a.wMedia.pickTimeoutRunnable)
        a.handler.postDelayed(a.wMedia.pickTimeoutRunnable, WatchActivity.PHOTO_PICK_TIMEOUT_MS)
    }

    private fun endPick() {
        a.wMedia.pickingPhoto = false
        a.handler.removeCallbacks(a.wMedia.pickTimeoutRunnable)
    }

    private fun startUpload(uri: Uri) {
        uploading = true
        addBtn.text = "Загрузка…"
        addBtn.alpha = 0.6f
        Stickers.addFrom(a, a.uid, uri) { url, err ->
            uploading = false
            addBtn.text = "Добавить"
            addBtn.alpha = 1f
            if (url == null) {
                toast("Не получилось добавить: " + (err ?: "ошибка"))
            }
        }
    }

    private fun pickImage() {
        val reg = (a as? ComponentActivity)?.activityResultRegistry
        if (reg == null) {
            toast("Выбор картинки недоступен")
            return
        }
        val holder = arrayOfNulls<ActivityResultLauncher<String>>(1)
        val launcher = reg.register(
            "sticker_pick_" + System.nanoTime(),
            ActivityResultContracts.GetContent()
        ) { uri ->
            holder[0]?.unregister()
            endPick()
            if (uri != null) startUpload(uri)
        }
        holder[0] = launcher
        beginPick()
        try {
            launcher.launch("image/*")
        } catch (e: Exception) {
            holder[0]?.unregister()
            endPick()
            toast("Не удалось открыть галерею")
        }
    }

    // ---------- показ и скрытие ----------
    fun isOpen(): Boolean = shown

    fun toggle() {
        if (shown) hide(true) else show()
    }

    private fun hideKeyboard() {
        val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(b.editMessage.windowToken, 0)
    }

    private fun show() {
        if (shown || a.isFinishing || a.isDestroyed || a.uid.isEmpty()) return
        val host = b.chatHost ?: return
        val ph = minOf(dp(320), maxOf(dp(170), (host.height * 0.62f).toInt()))
        panelH = ph
        var r = root
        if (r == null) {
            r = build()
            root = r
            host.addView(r, FrameLayout.LayoutParams(MATCH, ph, Gravity.BOTTOM))
        } else {
            val lp = r.layoutParams
            if (lp.height != ph) {
                lp.height = ph
                r.layoutParams = lp
            }
        }
        hideKeyboard()
        stickToBottom = a.wChat.isNearBottom()
        anim?.cancel()
        selected = null
        Stickers.migrateLocal(a, a.uid)
        unlisten?.invoke()
        unlisten = Stickers.listen(a.uid) { refresh() }
        refresh()
        progress = 0f
        r.translationY = ph.toFloat()
        r.visibility = View.VISIBLE
        shown = true
        shownAt = SystemClock.uptimeMillis()
        backCb.isEnabled = true
        host.viewTreeObserver.addOnGlobalLayoutListener(imeListener)
        animateTo(1f)
    }

    fun hide(animate: Boolean) {
        val r = root ?: return
        if (!shown) return
        shown = false
        backCb.isEnabled = false
        unlisten?.invoke()
        unlisten = null
        val vto = b.chatHost?.viewTreeObserver
        if (vto != null && vto.isAlive) vto.removeOnGlobalLayoutListener(imeListener)
        if (animate) {
            animateTo(0f)
        } else {
            anim?.cancel()
            progress = 0f
            setProgress(0f)
            r.visibility = View.GONE
        }
    }

    private fun setProgress(f: Float) {
        val r = root ?: return
        r.translationY = (1f - f) * panelH
        val lp = b.chatArea.layoutParams as? FrameLayout.LayoutParams ?: return
        val m = (f * panelH).toInt()
        if (lp.bottomMargin != m) {
            lp.bottomMargin = m
            b.chatArea.layoutParams = lp
        }
    }

    private fun animateTo(target: Float) {
        anim?.cancel()
        val va = ValueAnimator.ofFloat(progress, target)
        va.duration = 220
        va.addUpdateListener {
            progress = it.animatedValue as Float
            setProgress(progress)
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (!shown) {
                    root?.visibility = View.GONE
                } else if (stickToBottom) {
                    val n = a.wChat.adapter.itemCount
                    if (n > 0) b.recyclerChat.scrollToPosition(n - 1)
                }
            }
        })
        anim = va
        va.start()
    }

    // ---------- сетка ----------
    private inner class StickerAdapter : RecyclerView.Adapter<StickerVH>() {
        var items: List<Stickers.Item> = emptyList()

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StickerVH {
            val box = FrameLayout(a)
            box.layoutParams = RecyclerView.LayoutParams(MATCH, dp(84))
            val iv = ImageView(a)
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setPadding(dp(6), dp(6), dp(6), dp(6))
            box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            val badge = TextView(a)
            badge.text = "▶"
            badge.setTextColor(0xFFFFFFFF.toInt())
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            badge.gravity = Gravity.CENTER
            val bgb = GradientDrawable()
            bgb.setColor(0x99000000.toInt())
            bgb.cornerRadius = 8 * d
            badge.background = bgb
            val blp = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.BOTTOM or Gravity.END)
            blp.rightMargin = dp(4)
            blp.bottomMargin = dp(4)
            box.addView(badge, blp)
            box.isClickable = true
            box.isFocusable = true
            return StickerVH(box, iv, badge)
        }

        override fun onBindViewHolder(h: StickerVH, position: Int) {
            val item = items[position]
            val url = Stickers.posterOf(item.url)
            h.iv.setImageDrawable(null)
            h.iv.tag = url
            h.badge.visibility = if (Stickers.isAnim(item.url)) View.VISIBLE else View.GONE
            Stickers.load(url) { bmp ->
                if (bmp != null && h.iv.tag == url) h.iv.setImageBitmap(bmp)
            }
            if (item.id == selected) {
                h.box.background = shape(accentSoft, accent, 12f)
            } else if (bgRes != 0) {
                h.box.setBackgroundResource(bgRes)
            } else {
                h.box.background = null
            }
            h.box.setOnClickListener { onTap(item) }
            h.box.setOnLongClickListener {
                toggleSelect(item.id)
                true
            }
        }
    }
}
