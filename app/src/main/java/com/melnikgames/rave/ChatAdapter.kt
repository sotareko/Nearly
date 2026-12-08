package com.melnikgames.rave
import coil.load
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Base64
import android.util.LruCache
import android.util.TypedValue
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.core.content.ContextCompat
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.melnikgames.rave.databinding.ItemMessageInBinding
import com.melnikgames.rave.databinding.ItemMessageOutBinding
import com.melnikgames.rave.databinding.ItemMessageSystemBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
class ChatAdapter(
    private val myUid: () -> String,
    private val onReact: (String, String) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var onQuoteClick: ((String) -> Unit)? = null
    var onReport: ((ChatMessage) -> Unit)? = null
    var onAvatar: ((ChatMessage) -> Unit)? = null
    var onMessageMenu: ((ChatMessage) -> Unit)? = null
    // ---------- звезда: добавить стикер из чата себе / убрать свой ----------
    private var stickersUnlisten: (() -> Unit)? = null
    private var stickersLoaded = false
    private var stickersUid = ""
    private fun ensureStickerWatch() {
        val uid = myUid()
        if (uid.isEmpty()) return
        if (stickersUnlisten != null && stickersUid == uid) return
        stickersUnlisten?.invoke()
        stickersUid = uid
        stickersLoaded = false
        stickersUnlisten = Stickers.listen(uid) {
            stickersLoaded = true
            for (i in items.indices) {
                if (items[i].stickerUrl != null) notifyItemChanged(i, PAYLOAD_REACTIONS)
            }
        }
    }
    private fun toggleMySticker(ctx: Context, url: String) {
        val uid = myUid()
        if (uid.isEmpty()) return
        val cur = Stickers.items.firstOrNull { it.url == url }
        val msg: String
        if (cur != null) {
            Stickers.delete(uid, cur)
            msg = "Стикер убран из твоих"
        } else if (Stickers.items.size >= Stickers.MAX) {
            msg = "Можно не больше " + Stickers.MAX + " стикеров"
        } else {
            Stickers.save(uid, url)
            msg = "Стикер добавлен"
        }
        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
    private fun addStarChip(box: ReactionsLayout, ctx: Context, m: ChatMessage, h: Int) {
        val url = m.stickerUrl ?: return
        if (!url.startsWith(Stickers.MEDIA_PREFIX)) return
        ensureStickerWatch()
        if (!stickersLoaded) return
        val have = Stickers.items.any { it.url == url }
        val d = ctx.resources.displayMetrics.density
        val star = makeChip(ctx, "", h, 0xFFFFFFFF.toInt(), true)
        star.foreground = StarDrawable(ContextCompat.getColor(ctx, R.color.nm_text), 1.8f * d, 7.5f * d, have)
        star.contentDescription = if (have) "Убрать стикер из моих" else "Добавить стикер себе"
        star.setOnClickListener {
            star.animate().cancel()
            star.scaleX = 0.7f
            star.scaleY = 0.7f
            star.animate().scaleX(1f).scaleY(1f).setDuration(280)
                .setInterpolator(OvershootInterpolator(3f)).start()
            toggleMySticker(ctx, url)
        }
        box.addView(star, ViewGroup.LayoutParams(h, h))
    }
    companion object {
    private val REACTIONS = arrayOf(
        "❤️", "💞", "💘", "❤️‍🔥", "💋", "🩵", "💜",
        "😘", "😍", "🥰", "🤗", "🫶", "🫂", "🙏",
        "👍", "👎", "✅", "⛔", "🍻", "🔥", "🌟",
        "😏", "😝", "👅", "🍌", "🍓", "🧂", "🫰",
        "😳", "😵‍💫", "🥺", "🥹", "😨", "😔", "😞",
        "😣", "😭", "😒", "😠", "😤", "😡", "💢",
        "🌹", "🌲", "☃️", "🍔", "🏅", "💍", "✂️",
        "🫳"
    )
        private const val GRID_COLUMNS = 7
        private const val TYPE_IN = 0
        private const val TYPE_OUT = 1
        private const val TYPE_SYSTEM = 2
        private const val TYPE_TYPING = 3
        private const val PAYLOAD_REACTIONS = "reactions"
        private const val PRESS_SCALE = 0.96f
        private const val STICKER_MAX_DP = 160
        private const val PHOTO_MAX_W_DP = 240
        private const val PHOTO_MAX_H_DP = 320
        private const val PHOTO_RADIUS_DP = 16
        private const val CHIP_HEIGHT_DP = 28
        private const val PLUS_MIN_WIDTH_DP = 36
    }
    private val items = ArrayList<ChatMessage>()
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val renderedReactions = HashMap<String, Map<String, Long>>()
    private var recycler: RecyclerView? = null
    private var readUpTo = ""
    private var lastReadOutId = ""
    private var lastReadDirty = true
    private val imageCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).toInt().coerceIn(8 * 1024 * 1024, 48 * 1024 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val photoOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val r = PHOTO_RADIUS_DP * view.resources.displayMetrics.density
            outline.setRoundRect(0, 0, view.width, view.height, r)
        }
    }
    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        recycler = recyclerView
    }
    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (recycler === recyclerView) recycler = null
        stickersUnlisten?.invoke()
        stickersUnlisten = null
    }
    fun getItem(position: Int): ChatMessage? = items.getOrNull(position)
    fun indexOf(id: String): Int = if (id.isEmpty()) -1 else items.indexOfFirst { it.id == id }
    fun contains(id: String): Boolean = indexOf(id) >= 0
    private var bubbleColors: Map<String, Int> = emptyMap()
    fun setBubbleColors(colors: Map<String, Int>) {
        if (colors == bubbleColors) return
        bubbleColors = colors
        if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size, "bubble")
    }
    private fun bindBubbleColor(
        ctx: Context,
        bubble: View,
        txt: TextView,
        m: ChatMessage,
        out: Boolean
    ) {
        val c = if (m.uid.isNotEmpty()) bubbleColors[m.uid] else null
        val reply = bubble.findViewById<View>(R.id.layoutReply)
        val rName = bubble.findViewById<TextView>(R.id.txtReplyName)
        val rText = bubble.findViewById<TextView>(R.id.txtReplyText)
        val bar: View? = (reply as? ViewGroup)?.getChildAt(0)
        if (c == null) {
            bubble.backgroundTintList = null
            txt.setTextColor(
                ContextCompat.getColor(ctx, if (out) R.color.white else R.color.nm_text)
            )
            reply.background = ContextCompat.getDrawable(
                ctx, if (out) R.drawable.bg_reply_out else R.drawable.bg_reply_in
            )
            if (out) {
                rName.setTextColor(ContextCompat.getColor(ctx, R.color.white))
                rText.setTextColor(0xCCFFFFFF.toInt())
                bar?.setBackgroundColor(ContextCompat.getColor(ctx, R.color.white))
            } else {
                rName.setTextColor(ContextCompat.getColor(ctx, R.color.nm_accent))
                rText.setTextColor(ContextCompat.getColor(ctx, R.color.nm_text_dim))
                bar?.setBackgroundColor(ContextCompat.getColor(ctx, R.color.nm_accent))
            }
        } else {
            bubble.backgroundTintList = android.content.res.ColorStateList.valueOf(c)
            val r = Color.red(c)
            val g = Color.green(c)
            val bl = Color.blue(c)
            val lum = (0.299f * r + 0.587f * g + 0.114f * bl) / 255f
            val light = lum > 0.62f
            val main = if (light) 0xFF111111.toInt() else Color.WHITE
            val accentCol = if (light) 0xFF1F6B59.toInt() else Color.WHITE
            txt.setTextColor(main)
            rName.setTextColor(accentCol)
            rText.setTextColor(if (light) 0xB3111111.toInt() else 0xCCFFFFFF.toInt())
            bar?.setBackgroundColor(accentCol)
            val rb = GradientDrawable()
            rb.cornerRadius = 8f * ctx.resources.displayMetrics.density
            rb.setColor(if (light) 0x26000000 else 0x38FFFFFF)
            reply.background = rb
        }
    }
    fun lastMessageId(): String? = items.lastOrNull { it.id.isNotEmpty() }?.id
    fun setReadUpTo(id: String) {
        if (id.isEmpty() || id <= readUpTo) return
        readUpTo = id
        lastReadDirty = true
        if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size, "status")
    }
    private fun recomputeLastReadOut() {
        var res = ""
        val me = myUid()
        for (i in items.indices.reversed()) {
            val x = items[i]
            if (!x.system && x.id.isNotEmpty() && x.uid == me && x.id <= readUpTo) {
                res = x.id
                break
            }
        }
        lastReadOutId = res
        lastReadDirty = false
    }
    private fun outTime(ctx: Context, m: ChatMessage, time: String): CharSequence {
        if (m.system || m.id.isEmpty()) return time
        if (lastReadDirty) recomputeLastReadOut()
        val read = readUpTo.isNotEmpty() && m.id <= readUpTo
        val sb = SpannableStringBuilder(time)
        if (sb.isNotEmpty()) sb.append("  ")
        val start = sb.length
        sb.append(if (read) "✓✓" else "✓")
        if (read) {
            if (m.id == lastReadOutId) sb.append(" Прочитано")
            sb.setSpan(
                ForegroundColorSpan(ContextCompat.getColor(ctx, R.color.nm_accent)),
                start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return sb
    }
    fun canReply(position: Int): Boolean {
        val m = items.getOrNull(position) ?: return false
        return !m.system && m.id.isNotEmpty()
    }
    fun add(m: ChatMessage) {
        items.add(m)
        lastReadDirty = true
        notifyItemInserted(items.size - 1)
    }
    fun prepend(older: List<ChatMessage>): Int {
        val fresh = older.filter { it.id.isEmpty() || !contains(it.id) }
        if (fresh.isEmpty()) return 0
        items.addAll(0, fresh)
        lastReadDirty = true
        notifyItemRangeInserted(0, fresh.size)
        return fresh.size
    }
    fun addSystem(text: String) {
        add(ChatMessage("", "", "", text, System.currentTimeMillis(), null, emptyMap(), true))
    }
    fun updateText(id: String, text: String, edited: Long) {
        if (id.isEmpty()) return
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return
        val old = items[idx]
        if (old.text == text && old.edited == edited) return
        items[idx] = old.copy(text = text, edited = edited)
        notifyItemChanged(idx)
    }
    var onReactionGrow: ((String, String, Long) -> Unit)? = null
    fun updateReactions(id: String, reactions: Map<String, Long>) {
        if (id.isEmpty()) return
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return
        val old = items[idx]
        if (old.reactions == reactions) return
        items[idx] = old.copy(reactions = reactions)
        notifyItemChanged(idx, PAYLOAD_REACTIONS)
        if (reactions.values.sum() > old.reactions.values.sum()) haptic()
        for ((e, c) in reactions) {
            val p = old.reactions[e] ?: 0L
            if (c > p) { RfxLog.d("1 adapter grow " + e + " +" + (c - p) + " cb=" + (onReactionGrow != null)); onReactionGrow?.invoke(id, e, c - p) }
        }
    }
    fun flash(id: String) {
        val idx = indexOf(id)
        if (idx < 0) return
        val v = recycler?.findViewHolderForAdapterPosition(idx)?.itemView ?: return
        v.animate().cancel()
        v.animate().alpha(0.3f).setDuration(220).withEndAction {
            v.animate().alpha(1f).setDuration(500).start()
        }.start()
    }
    fun clear() {
        items.clear()
        renderedReactions.clear()
        readUpTo = ""
        lastReadOutId = ""
        lastReadDirty = true
        imageCache.evictAll()
        notifyDataSetChanged()
    }
    private fun haptic() {
        val v = recycler ?: return
        val type = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.KEYBOARD_TAP
        v.performHapticFeedback(type)
    }
    class InHolder(val b: ItemMessageInBinding) : RecyclerView.ViewHolder(b.root)
    class OutHolder(val b: ItemMessageOutBinding) : RecyclerView.ViewHolder(b.root)
    class SystemHolder(val b: ItemMessageSystemBinding) : RecyclerView.ViewHolder(b.root)
    override fun getItemViewType(position: Int): Int {
        if (position >= items.size) return TYPE_TYPING
        val m = items[position]
        return when {
            m.system -> TYPE_SYSTEM
            m.uid == myUid() -> TYPE_OUT
            else -> TYPE_IN
        }
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_OUT -> OutHolder(ItemMessageOutBinding.inflate(inflater, parent, false))
            TYPE_TYPING -> TypingHolder(ItemMessageInBinding.inflate(inflater, parent, false))
            TYPE_SYSTEM -> SystemHolder(ItemMessageSystemBinding.inflate(inflater, parent, false))
            else -> InHolder(ItemMessageInBinding.inflate(inflater, parent, false))
        }
    }
    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.contains(PAYLOAD_REACTIONS)) {
            val m = items[position]
            when (holder) {
                is InHolder -> bindReactions(holder.b.txtReactions, m, false)
                is OutHolder -> bindReactions(holder.b.txtReactions, m, true)
                else -> {}
            }
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is TypingHolder) {
            bindTyping(holder, position - items.size)
            return
        }
        val m = items[position]
        val time = (if (m.ts > 0) timeFormat.format(Date(m.ts)) else "") + (if (m.edited > 0L) " · изм." else "")
        holder.itemView.scaleX = 1f
        holder.itemView.scaleY = 1f
        holder.itemView.alpha = 1f
        when (holder) {
            is InHolder -> {
                Avatars.bind(holder.b.imgAvatar, m.uid, m.name)
                holder.b.imgAvatar.setOnClickListener { if (m.id.isNotEmpty() && !m.system && m.uid.isNotEmpty()) onAvatar?.invoke(m) }
                holder.b.imgAvatar.animate().cancel()
                holder.b.imgAvatar.scaleX = 1f
                holder.b.imgAvatar.scaleY = 1f
                holder.b.imgAvatar.setOnTouchListener { v, ev ->
                    if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                        v.animate().cancel()
                        v.animate().scaleX(0.84f).scaleY(0.84f).setDuration(90).start()
                    } else if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                        v.animate().cancel()
                        v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(2f)).start()
                    }
                    false
                }
                AdminCrown.set(holder.b.txtName, m.name, m.uid)
                bindContent(holder.b.txtText, holder.b.imgSticker, m)
                bindReply(
                    holder.b.layoutBubble, holder.b.layoutReply,
                    holder.b.txtReplyName, holder.b.txtReplyText, holder.b.txtText, m
                )
                bindReactions(holder.b.txtReactions, m, false)
                holder.b.txtTime.text = time
                bindClicks(holder.itemView, m, false)
                bindReport(holder.b, m)
                bindBubbleColor(holder.itemView.context, holder.b.layoutBubble, holder.b.txtText, m, false)
            }
            is OutHolder -> {
                bindContent(holder.b.txtText, holder.b.imgSticker, m)
                bindReply(
                    holder.b.layoutBubble, holder.b.layoutReply,
                    holder.b.txtReplyName, holder.b.txtReplyText, holder.b.txtText, m
                )
                bindReactions(holder.b.txtReactions, m, true)
                holder.b.txtTime.text = time
                bindClicks(holder.itemView, m, true)
                bindBubbleColor(holder.itemView.context, holder.b.layoutBubble, holder.b.txtText, m, true)
                holder.b.txtTime.text = outTime(holder.itemView.context, m, time)
            }
            is SystemHolder -> {
                holder.b.txtSystem.text = m.text
            }
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun bindClicks(v: View, m: ChatMessage, out: Boolean) {
        v.setOnLongClickListener(null)
        v.isLongClickable = false
        v.setOnClickListener(null)
        if (m.id.isEmpty()) {
            v.setOnTouchListener(null)
            v.isClickable = false
            return
        }
        v.isClickable = true
        v.isLongClickable = true
        v.setOnLongClickListener {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            v.animate().cancel()
            v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            onMessageMenu?.invoke(m)
            true
        }
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.pivotX = if (out) view.width.toFloat() else 0f
                    view.pivotY = view.height / 2f
                    view.animate().cancel()
                    view.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE).setDuration(90).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().cancel()
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140)
                        .setInterpolator(OvershootInterpolator(2f)).start()
                }
            }
            false
        }
    }
    private fun bindReport(v: ItemMessageInBinding, m: ChatMessage) {
        v.layoutMeta.visibility = View.VISIBLE
        val ok = m.id.isNotEmpty() && !m.system && m.uid.isNotEmpty()
        v.btnReport.visibility = if (ok) View.VISIBLE else View.GONE
        v.btnReport.imageTintList = v.txtTime.textColors
        v.btnReport.setOnClickListener { onReport?.invoke(m) }
    }
    private fun showPicker(ctx: Context, id: String) {
        val act = ctx as? android.app.Activity
        if (act == null) {
            showPickerLegacy(ctx, id)
            return
        }
        ReactionPicker.show(act, REACTIONS.toList()) { e -> onReact(id, e) }
    }
    private fun showPickerLegacy(ctx: Context, id: String) {
        val density = ctx.resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val cell = (44 * density).toInt()
        val grid = GridLayout(ctx).apply {
            columnCount = GRID_COLUMNS
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val tvAttr = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tvAttr, true)
        val bgRes = tvAttr.resourceId
        var dialog: androidx.appcompat.app.AlertDialog? = null
        for (e in REACTIONS) {
            val tv = TextView(ctx).apply {
                text = e
                textSize = 28f
                gravity = Gravity.CENTER
                layoutParams = GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f)
                ).apply {
                    width = 0
                    height = cell
                }
                if (bgRes != 0) setBackgroundResource(bgRes)
                isClickable = true
                isFocusable = true
            }
            tv.setOnClickListener {
                dialog?.dismiss()
                onReact(id, e)
            }
            grid.addView(tv)
        }
        dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.reactions_title)
            .setView(grid)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog?.show()
    }
    private val emojiColors = HashMap<String, Int>()
    private fun emojiColor(e: String): Int {
        val known = emojiColors[e]
        if (known != null) return known
        var res = 0
        try {
            val size = 64
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.textSize = 48f
            p.textAlign = Paint.Align.CENTER
            val fm = p.fontMetrics
            cv.drawText(e, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p)
            val px = IntArray(size * size)
            bmp.getPixels(px, 0, size, 0, 0, size, size)
            bmp.recycle()
            val hsv = FloatArray(3)
            var r = 0f
            var g = 0f
            var b = 0f
            var w = 0f
            for (c in px) {
                if (Color.alpha(c) < 128) continue
                Color.colorToHSV(c, hsv)
                val wt = 0.1f + hsv[1] * hsv[2]
                r += Color.red(c) * wt
                g += Color.green(c) * wt
                b += Color.blue(c) * wt
                w += wt
            }
            if (w > 0f) {
                Color.colorToHSV(Color.rgb((r / w).toInt(), (g / w).toInt(), (b / w).toInt()), hsv)
                if (hsv[1] < 0.15f) {
                    res = 0xFFBBBBBB.toInt()
                } else {
                    hsv[1] = maxOf(hsv[1], 0.55f)
                    hsv[2] = maxOf(hsv[2], 0.8f)
                    res = Color.HSVToColor(hsv)
                }
            }
        } catch (ex: Exception) {
        }
        if (res == 0) res = 0xFFB8B8C8.toInt()
        emojiColors[e] = res
        return res
    }
    private fun makeChip(ctx: Context, label: String, h: Int, color: Int, plus: Boolean): TextView {
        val d = ctx.resources.displayMetrics.density
        val tv = TextView(ctx)
        tv.text = if (plus) "" else label
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (plus) 18f else 13f)
        if (plus) tv.setTypeface(tv.typeface, Typeface.BOLD)
        tv.gravity = Gravity.CENTER
        tv.includeFontPadding = false
        tv.setTextColor(ContextCompat.getColor(ctx, R.color.nm_text))
        val bg = GradientDrawable()
        if (plus) {
            bg.shape = GradientDrawable.OVAL
            tv.setPadding(0, 0, 0, 0)
            tv.minWidth = h
            tv.minimumWidth = h
        } else {
            bg.cornerRadius = h / 2f
            tv.setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
        }
        val fillA = if (plus) 0x33 else 0x4D
        val strokeA = if (plus) 0x80 else 0xB3
        bg.setColor(Color.argb(fillA, Color.red(color), Color.green(color), Color.blue(color)))
        bg.setStroke(
            (1.2f * d).toInt().coerceAtLeast(1),
            Color.argb(strokeA, Color.red(color), Color.green(color), Color.blue(color))
        )
        tv.background = bg
        if (plus) tv.foreground = PlusDrawable(ContextCompat.getColor(ctx, R.color.nm_text), 2f * d, 6f * d)
        tv.isClickable = true
        return tv
    }
    private fun bindReactions(box: ReactionsLayout, m: ChatMessage, out: Boolean) {
        box.alignEnd = out
        box.removeAllViews()
        if (m.id.isEmpty()) {
            box.visibility = View.GONE
            return
        }
        box.visibility = View.VISIBLE
        var par: android.view.ViewParent? = box.parent
        while (par is ViewGroup) {
            par.clipChildren = false
            par = par.parent
        }
        val ctx = box.context
        val d = ctx.resources.displayMetrics.density
        val h = (CHIP_HEIGHT_DP * d).toInt()
        val cur = HashMap<String, Long>()
        for ((e, c) in m.reactions) if (c > 0) cur[e] = c
        val prev = renderedReactions[m.id]
        renderedReactions[m.id] = cur
        val sorted = cur.entries.sortedWith(
            compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key }
        )
        for (en in sorted) {
            val e = en.key
            val c = en.value
            val custom = CustomReactions.isCustom(e)
            val chip = makeChip(ctx, if (custom) c.toString() else "$e $c", h, if (custom) 0xFFB8B8C8.toInt() else emojiColor(e), false)
            if (custom) CustomReactions.attach(chip, e, (18 * d).toInt())
            chip.setOnClickListener { onReact(m.id, e) }
            box.addView(chip, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h))
            if (prev != null && prev[e] != c) pop(chip)
        }
        val plus = makeChip(ctx, "+", h, 0xFFFFFFFF.toInt(), true)
        plus.contentDescription = ctx.getString(R.string.reactions_title)
        plus.setOnClickListener {
            plus.animate().cancel()
            plus.animate()
                .scaleX(0.75f).scaleY(0.75f).rotationBy(90f)
                .setDuration(110)
                .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                .withEndAction {
                    plus.animate()
                        .scaleX(1f).scaleY(1f)
                        .setDuration(260)
                        .setInterpolator(OvershootInterpolator(3f))
                        .start()
                }
                .start()
            showPicker(ctx, m.id)
        }
        box.addView(plus, ViewGroup.LayoutParams(h, h))
        addStarChip(box, ctx, m, h)
    }
    private fun pop(v: View) {
        v.post {
            v.pivotX = v.width / 2f
            v.pivotY = v.height / 2f
            v.scaleX = 0.5f
            v.scaleY = 0.5f
            v.animate()
                .scaleX(1f).scaleY(1f)
                .setDuration(380)
                .setInterpolator(OvershootInterpolator(2.5f))
                .start()
        }
    }
    private fun bindReply(
        bubble: View,
        reply: View,
        nameTv: TextView,
        textTv: TextView,
        txt: TextView,
        m: ChatMessage
    ) {
        val replyId = m.replyToId
        val hasReply = !replyId.isNullOrEmpty()
        if (hasReply) {
            nameTv.text = m.replyToName ?: ""
            textTv.text = m.replyToText ?: ""
            reply.visibility = View.VISIBLE
            val lp = reply.layoutParams as ViewGroup.MarginLayoutParams
            val d = reply.resources.displayMetrics.density
            lp.bottomMargin = if (txt.visibility == View.VISIBLE) 0 else (8 * d).toInt()
            reply.layoutParams = lp
            reply.setOnClickListener { onQuoteClick?.invoke(replyId!!) }
        } else {
            reply.visibility = View.GONE
            reply.setOnClickListener(null)
            reply.isClickable = false
        }
        bubble.visibility = if (hasReply || txt.visibility == View.VISIBLE) View.VISIBLE else View.GONE
    }
    private fun applySize(img: ImageView, isPhoto: Boolean) {
        val d = img.resources.displayMetrics.density
        if (isPhoto) {
            img.maxWidth = (PHOTO_MAX_W_DP * d).toInt()
            img.maxHeight = (PHOTO_MAX_H_DP * d).toInt()
            img.outlineProvider = photoOutline
            img.clipToOutline = true
        } else {
            img.maxWidth = (STICKER_MAX_DP * d).toInt()
            img.maxHeight = (STICKER_MAX_DP * d).toInt()
            img.clipToOutline = false
        }
    }
    private fun bindContent(txt: TextView, img: ImageView, m: ChatMessage) {
        img.tag = null
        img.setOnClickListener(null)
        img.setOnLongClickListener(null)
        img.isLongClickable = false
        img.isClickable = false
        txt.setOnClickListener(null)
        txt.isClickable = false
        val url = (m.photoUrl ?: m.stickerUrl)?.let { Stickers.chatUrl(it) }
        val legacy = m.photoBase64 ?: m.stickerBase64
        if (url != null) {
            val isPhoto = m.photoUrl != null
            if (isPhoto) img.setOnClickListener {
                val u = if (directBlocked) (proxyUrl(url) ?: url) else url
                PhotoViewer.show(img.context, u, if (u == url) proxyUrl(url) else url, null, img.drawable)
            }
            applySize(img, isPhoto)
            img.visibility = View.VISIBLE
            txt.visibility = View.GONE
            if (isPhoto) img.setOnLongClickListener { onMessageMenu?.invoke(m); true }
            loadChatImage(txt, img, m, url)
        } else if (legacy != null) {
            val isPhoto = m.photoBase64 != null
            val bmp = decodeImage(m.id, legacy)
            if (bmp != null && isPhoto) img.setOnClickListener { PhotoViewer.show(img.context, null, null, bmp, null) }
            if (bmp != null) {
                applySize(img, isPhoto)
                img.setImageBitmap(bmp)
                img.visibility = View.VISIBLE
                txt.visibility = View.GONE
            } else {
                img.setImageDrawable(null)
                img.visibility = View.GONE
                img.clipToOutline = false
                txt.text = txt.context.getString(if (isPhoto) R.string.photo_label else R.string.sticker_label)
                txt.visibility = View.VISIBLE
            }
        } else {
            img.setImageDrawable(null)
            img.visibility = View.GONE
            img.clipToOutline = false
            txt.text = m.text
            txt.visibility = View.VISIBLE
        }
    }
    private val S3_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private val PROXY_PREFIX = "https://rave-upload.melnikovsko.workers.dev/f/"
    private var directBlocked = false
    private fun proxyUrl(url: String): String? {
        if (!url.startsWith(S3_PREFIX)) return null
        return PROXY_PREFIX + url.substring(S3_PREFIX.length)
    }
    private fun loadChatImage(txt: TextView, img: ImageView, m: ChatMessage, url: String) {
        img.tag = url
        val target = if (directBlocked) (proxyUrl(url) ?: url) else url
        img.load(target, Stickers.loaderFor(img.context, url)) {
            listener(
                onSuccess = { _, _ ->
                    if (img.tag == url) {
                        txt.setOnClickListener(null)
                        txt.isClickable = false
                        if (txt.visibility == View.VISIBLE) {
                            txt.visibility = View.GONE
                            if (m.replyToId.isNullOrEmpty()) (txt.parent as? View)?.visibility = View.GONE
                        }
                    }
                },
                onError = { _, result ->
                    if (img.tag == url) {
                        val t = result.throwable
                        val why = t.javaClass.simpleName + (t.message?.let { ": " + it.take(100) } ?: "")
                        val alt = if (target == url) proxyUrl(url) else null
                        val netFail = t is javax.net.ssl.SSLException ||
                                t is java.net.SocketException ||
                                t is java.net.UnknownHostException ||
                                t is java.net.SocketTimeoutException
                        if (alt != null && netFail) {
                            directBlocked = true
                            StickerLog.add("img", "прямая ссылка недоступна (" + why + "), пробуем прокси: " + alt)
                            loadChatImage(txt, img, m, url)
                        } else {
                            if (target != url) directBlocked = false
                            val kind = if (m.photoUrl != null) "Фото" else "Стикер"
                            StickerLog.add("img", kind + " не загрузилось: " + why + " | " + target)
                            img.setImageDrawable(null)
                            img.visibility = View.GONE
                            txt.text = "⚠ " + kind + " не загрузилось\n" + why +
                                    (if (target != url) " (через прокси)" else "") + "\n" +
                                    url.substringAfterLast('/').take(16) + "…\nНажми, чтобы повторить"
                            txt.visibility = View.VISIBLE
                            (txt.parent as? View)?.visibility = View.VISIBLE
                            txt.setOnClickListener {
                                txt.setOnClickListener(null)
                                txt.isClickable = false
                                txt.text = "Повторная загрузка…"
                                img.visibility = View.VISIBLE
                                loadChatImage(txt, img, m, url)
                            }
                        }
                    }
                }
            )
        }
    }
    private fun decodeImage(id: String, base64: String): Bitmap? {
        if (id.isNotEmpty()) {
            val cached = imageCache.get(id)
            if (cached != null) return cached
        }
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bmp != null && id.isNotEmpty()) imageCache.put(id, bmp)
            bmp
        } catch (e: Exception) { null }
    }
    class Typer(val uid: String, val name: String)
    class TypingHolder(val b: ItemMessageInBinding) : RecyclerView.ViewHolder(b.root) {
        val dots = TypingDotsDrawable(b.root.resources.displayMetrics.density)
    }
    private val typers = ArrayList<Typer>()
    fun setTypers(list: List<Typer>) {
        val ids = list.map { it.uid }
        val base = items.size
        for (i in typers.indices.reversed()) {
            if (typers[i].uid !in ids) {
                typers.removeAt(i)
                notifyItemRemoved(base + i)
            }
        }
        for (t in list) {
            val idx = typers.indexOfFirst { it.uid == t.uid }
            if (idx < 0) {
                typers.add(t)
                notifyItemInserted(base + typers.size - 1)
            } else if (typers[idx].name != t.name) {
                typers[idx] = t
                notifyItemChanged(base + idx)
            }
        }
    }
    private fun bindTyping(h: TypingHolder, i: Int) {
        val t = typers.getOrNull(i) ?: return
        val ctx = h.itemView.context
        val v = h.b
        Avatars.bind(v.imgAvatar, t.uid, t.name)
        AdminCrown.set(v.txtName, t.name, t.uid)
        v.imgSticker.setImageDrawable(null)
        v.imgSticker.visibility = View.GONE
        v.txtReactions.removeAllViews()
        v.txtReactions.visibility = View.GONE
        v.layoutMeta.visibility = View.GONE
        v.layoutReply.visibility = View.GONE
        v.layoutBubble.visibility = View.VISIBLE
        v.txtText.text = ""
        v.txtText.visibility = View.VISIBLE
        bindBubbleColor(
            ctx, v.layoutBubble, v.txtText,
            ChatMessage("", t.uid, t.name, "", 0L, null, emptyMap(), false), false
        )
        val c = if (t.uid.isNotEmpty()) bubbleColors[t.uid] else null
        val dotColor = if (c == null) {
            ContextCompat.getColor(ctx, R.color.nm_text_dim)
        } else {
            val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
            if (lum > 0.62f) 0xFF111111.toInt() else Color.WHITE
        }
        h.dots.setDotColor(dotColor)
        v.txtText.setCompoundDrawablesRelativeWithIntrinsicBounds(h.dots, null, null, null)
        v.txtText.compoundDrawablePadding = 0
        val item = h.itemView
        item.setOnTouchListener(null)
        item.isClickable = false
        item.animate().cancel()
        if (item.tag != t.uid) {
            item.tag = t.uid
            item.alpha = 0f
            item.scaleX = 0.8f
            item.scaleY = 0.8f
            item.post {
                item.pivotX = 0f
                item.pivotY = item.height / 2f
                item.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320)
                    .setInterpolator(OvershootInterpolator(2.2f)).start()
            }
        } else {
            item.alpha = 1f
            item.scaleX = 1f
            item.scaleY = 1f
        }
    }
    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
        super.onViewAttachedToWindow(holder)
        if (holder is TypingHolder) holder.dots.start()
    }
    override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) {
        super.onViewDetachedFromWindow(holder)
        if (holder is TypingHolder) holder.dots.stop()
    }
    override fun getItemCount(): Int = items.size + typers.size
}
