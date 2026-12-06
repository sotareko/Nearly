package com.melnikgames.rave

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** ScrollView, который не вырастает выше cap и сжимается вместе с окном, когда открыта клавиатура. */
private class CappedScroll(ctx: Context, private val cap: Int) : ScrollView(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = View.MeasureSpec.getMode(heightMeasureSpec)
        val size = View.MeasureSpec.getSize(heightMeasureSpec)
        val h = if (mode == View.MeasureSpec.UNSPECIFIED) cap else minOf(cap, size)
        super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
    }
}

object NewsDialog {
    private val BG = 0xFF1A1C1F.toInt()
    private val CARD = 0xFF24272B.toInt()
    private val LINE = 0xFF2F3338.toInt()
    private val EMPTY = 0xFF4A4F56.toInt()
    private val TEXT = 0xFFECEAE4.toInt()
    private val DIM = 0xFF959AA1.toInt()
    private val ACCENT = 0xFF4CC2A1.toInt()
    private val ON_ACCENT = 0xFF08201A.toInt()

    private var picked: ((Uri) -> Unit)? = null

    /** Зовётся из MainActivity, когда пользователь выбрал фото. */
    fun onPhotoPicked(uri: Uri) {
        picked?.invoke(uri)
    }

    private fun medium(): Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun show(a: Activity, pickPhoto: () -> Unit, onClose: () -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        val dm = a.resources.displayMetrics
        val d = dm.density
        fun dp(v: Int): Int = (v * d).toInt()

        fun box(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

        fun icon(res: Int, color: Int, size: Int, pad: Int): ImageView = ImageView(a).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(color)
            setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun ripple(v: View) {
            val tv = TypedValue()
            if (a.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
                v.setBackgroundResource(tv.resourceId)
            }
        }

        fun toast(s: String) = Toast.makeText(a, s, Toast.LENGTH_SHORT).show()

        fun round(v: View, r: Int) {
            v.clipToOutline = true
            v.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, o: Outline) {
                    o.setRoundRect(0, 0, view.width, view.height, dp(r).toFloat())
                }
            }
        }

        val canPost = News.canPublish()
        var open = true
        var busy = false
        var draft: String? = null
        var stopWatch: (() -> Unit)? = null

        val dlg = Dialog(a)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = box(BG, 20).also { it.setStroke(dp(1), LINE) }
        }

        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(10), dp(8), dp(2))
        }
        head.addView(TextView(a).apply {
            text = "Новости"
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = medium()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val close = icon(R.drawable.ic_close, DIM, 44, 11)
        ripple(close)
        close.contentDescription = "Закрыть"
        close.setOnClickListener { dlg.dismiss() }
        head.addView(close)
        root.addView(head)

        val scroll = CappedScroll(a, (dm.heightPixels * 0.68f).toInt()).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val body = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
            minimumHeight = dp(200)
        }
        scroll.addView(body, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val listBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

        if (canPost) {
            val input = EditText(a).apply {
                background = null
                hint = "Текст публикации"
                setHintTextColor(DIM)
                setTextColor(TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.TOP or Gravity.START
                minLines = 3
                setPadding(dp(2), dp(2), dp(2), dp(2))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                filters = arrayOf(InputFilter.LengthFilter(News.MAX_TEXT))
            }
            val preview = ImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(LINE)
            }
            round(preview, 10)
            val previewBox = FrameLayout(a).apply { visibility = View.GONE }
            previewBox.addView(preview, FrameLayout.LayoutParams(dp(96), dp(96)))
            val drop = ImageView(a).apply {
                setImageResource(R.drawable.ic_close)
                setBackgroundResource(R.drawable.bg_scrim_circle)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                contentDescription = "Убрать фото"
            }
            previewBox.addView(drop, FrameLayout.LayoutParams(dp(26), dp(26)).also {
                it.leftMargin = dp(70)
                it.topMargin = dp(4)
            })
            val attach = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, dp(12), 0)
                minimumHeight = dp(44)
                isClickable = true
                isFocusable = true
            }
            ripple(attach)
            attach.addView(icon(R.drawable.ic_news_photo, DIM, 26, 2))
            attach.addView(TextView(a).apply {
                text = "Фото"
                setTextColor(DIM)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(6), 0, 0, 0)
            })
            val send = TextView(a).apply {
                text = "Опубликовать"
                setTextColor(ON_ACCENT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = medium()
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = box(ACCENT, 12)
                isClickable = true
                isFocusable = true
            }

            fun refreshSend() {
                val ok = !busy && (input.text.toString().isNotBlank() || draft != null)
                send.isEnabled = ok
                send.alpha = if (ok) 1f else 0.4f
                send.text = if (busy) "Отправка" else "Опубликовать"
            }

            fun setDraft(b64: String?, bmp: Bitmap?) {
                draft = b64
                preview.setImageBitmap(bmp)
                previewBox.visibility = if (bmp != null) View.VISIBLE else View.GONE
                refreshSend()
            }

            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    refreshSend()
                }
            })
            drop.setOnClickListener { setDraft(null, null) }
            attach.setOnClickListener { if (!busy) pickPhoto() }

            picked = { uri ->
                Photos.encodeAsync(a, uri) { b64 ->
                    if (open) {
                        if (b64 == null) {
                            toast("Не удалось открыть фото")
                        } else {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            setDraft(b64, bmp)
                        }
                    }
                }
            }

            send.setOnClickListener {
                val text = input.text.toString().trim()
                val b64 = draft
                if (busy || (text.isEmpty() && b64 == null)) return@setOnClickListener
                busy = true
                refreshSend()
                fun finish(url: String) {
                    News.publish(text, url) { ok ->
                        busy = false
                        if (open) {
                            if (ok) {
                                input.setText("")
                                setDraft(null, null)
                            } else {
                                toast("Не удалось опубликовать")
                            }
                            refreshSend()
                        }
                    }
                }
                if (b64 == null) {
                    finish("")
                } else {
                    Uploader.uploadBase64(b64) { url, _ ->
                        if (url == null) {
                            busy = false
                            if (open) {
                                toast("Фото не загрузилось")
                                refreshSend()
                            }
                        } else {
                            finish(url)
                        }
                    }
                }
            }

            val composer = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = box(CARD, 14)
                setPadding(dp(14), dp(12), dp(10), dp(8))
            }
            composer.addView(input)
            composer.addView(previewBox, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
                it.topMargin = dp(8)
            })
            val actions = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            actions.addView(attach)
            actions.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
            actions.addView(send)
            composer.addView(actions, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
                it.topMargin = dp(6)
            })
            body.addView(composer)
            refreshSend()
        }

        body.addView(listBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
            if (canPost) it.topMargin = dp(12)
        })

        val dateFmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))

        fun note(res: Int?, msg: String): View = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(36), dp(8), dp(28))
            if (res != null) addView(icon(res, EMPTY, 44, 0))
            addView(TextView(a).apply {
                text = msg
                setTextColor(DIM)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                setPadding(0, if (res != null) dp(10) else 0, 0, 0)
            })
        }

        fun confirmDelete(p: News.Post) {
            NearlyDialog.show(a, "Удалить публикацию?", null, null, listOf(
                NearlyDialog.Action("Отмена"),
                NearlyDialog.Action("Удалить") {
                    News.delete(p.id) { ok -> if (!ok) toast("Не удалось удалить") }
                }
            ))
        }

        fun postView(p: News.Post): View {
            val card = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = box(CARD, 14)
                setPadding(dp(14), dp(12), dp(14), dp(14))
            }
            val top = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(TextView(a).apply {
                text = if (p.ts > 0L) dateFmt.format(Date(p.ts)) else ""
                setTextColor(DIM)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (canPost) {
                val del = icon(R.drawable.ic_delete, DIM, 32, 6)
                ripple(del)
                del.contentDescription = "Удалить публикацию"
                del.setOnClickListener { confirmDelete(p) }
                top.addView(del, LinearLayout.LayoutParams(dp(32), dp(32)).also { it.rightMargin = -dp(6) })
            }
            card.addView(top)
            if (p.photo.isNotEmpty()) {
                val img = ImageView(a).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(LINE)
                    isClickable = true
                    setOnClickListener { PhotoViewer.show(a, p.photo, News.proxyUrl(p.photo), null, null) }
                }
                round(img, 10)
                News.loadInto(img, p.photo)
                card.addView(img, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(190)).also { it.topMargin = dp(8) })
            }
            if (p.text.isNotEmpty()) {
                card.addView(TextView(a).apply {
                    text = p.text
                    setTextColor(TEXT)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setLineSpacing(dp(2).toFloat(), 1f)
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
                    it.topMargin = dp(if (p.photo.isNotEmpty()) 10 else 6)
                })
            }
            return card
        }

        fun render(posts: List<News.Post>?) {
            if (!open) return
            listBox.removeAllViews()
            if (posts == null) {
                listBox.addView(note(null, "Не удалось загрузить новости"))
            } else if (posts.isEmpty()) {
                listBox.addView(note(R.drawable.ic_news, "Публикаций пока нет"))
            } else {
                News.markSeen(a, posts[0].ts)
                for (p in posts) {
                    listBox.addView(postView(p), LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
                        it.bottomMargin = dp(8)
                    })
                }
            }
        }

        stopWatch = News.watch { render(it) }

        dlg.setOnDismissListener {
            open = false
            picked = null
            stopWatch?.invoke()
            onClose()
        }

        dlg.setContentView(root)
        dlg.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(minOf((dm.widthPixels * 0.92f).toInt(), dp(560)), ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            w.setWindowAnimations(0)
        }
        root.alpha = 0f
        root.translationY = dp(36).toFloat()
        dlg.show()
        root.animate().alpha(1f).translationY(0f).setDuration(220L)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }
}
