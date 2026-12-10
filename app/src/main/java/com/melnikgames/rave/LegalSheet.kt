package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
object LegalSheet {
    const val PRIVACY = 0
    const val TERMS = 1
    private const val TG = "@captaincolors"
    private const val TG_URL = "https://t.me/captaincolors"
    private val PRIVACY_TEXT = listOf(
        "Это приложение Nearly (далее — «Приложение») создано для совместного просмотра видео. Мы уважаем твою конфиденциальность и хотим, чтобы тебе было понятно, какие данные мы собираем и как их используем.",
        "#1. Какие данные мы собираем",
        "•Данные аккаунта Google: при входе через Google мы получаем твой UID (уникальный ID), имя, адрес электронной почты и ссылку на аватар. Это нужно, чтобы можно было заходить с любого устройства и не терять свой профиль.",
        "•Данные профиля: имя, фото, баннер, которые ты устанавливаешь самостоятельно.",
        "•Статистика: время совместного просмотра и список друзей (с кем ты смотришь). Это нужно для работы функции «Вместе просмотрено» и «Огоньки».",
        "•Сообщения в чате: текст сообщений, фото и стикеры, которые ты отправляешь в комнатах.",
        "•Технические данные: модель устройства и уникальный ID устройства (для защиты от спама и блокировок нарушителей).",
        "#2. Чего мы НЕ делаем",
        "•Мы не читаем твои личные сообщения (они доступны только участникам комнаты).",
        "•Мы не имеем доступа к твоим файлам на телефоне. Приложение запрашивает доступ к памяти только в момент, когда ты выбираешь видео, фото или стикер.",
        "•Мы не продаём твои данные рекламным сетям.",
        "#3. Где хранятся данные",
        "Все данные хранятся на защищённых серверах Google Firebase и облачного хранилища (S3). Передача данных защищена шифрованием (HTTPS).",
        "#4. Твои права",
        "Ты можешь в любой момент изменить или удалить свои данные:",
        "•Изменить имя и фото — в профиле приложения.",
        "•Очистить историю и выйти из аккаунта — в настройках профиля.",
        "•Удалить аккаунт и все данные можно в самом приложении: Профиль → «Удалить аккаунт». Если не получается, напиши нам в Telegram.",
        "#5. Контакты",
        "По любым вопросам, связанным с данными, пиши в Telegram: $TG."
    )
    private val TERMS_TEXT = listOf(
        "Добро пожаловать в Nearly! Используя наше Приложение, ты соглашаешься с этими правилами. Пожалуйста, прочитай их.",
        "#1. Для чего это приложение",
        "Приложение позволяет синхронизировать просмотр видео с друзьями и общаться в чате. Приложение не содержит встроенной библиотеки фильмов — ты смотришь свои собственные файлы, которые уже есть на твоём устройстве.",
        "#2. Твоя ответственность",
        "•Аккаунт: ты отвечаешь за безопасность своего Google-аккаунта. Не передавай доступ к нему третьим лицам.",
        "•Контент: ты несёшь ответственность за то, что отправляешь в чат. Запрещено отправлять спам, оскорбления, материалы 18+, экстремизм или любой другой незаконный контент.",
        "•Авторские права: тебе нужно иметь право просматривать выбранные тобой видео. Мы не несём ответственности за нарушение авторских прав пользователями.",
        "#3. Блокировка",
        "Мы оставляем за собой право заблокировать твой аккаунт или устройство (без предупреждения), если ты нарушаешь эти правила, спамишь или используешь скрипты/боты для взлома Приложения.",
        "#4. Отказ от гарантий",
        "Приложение предоставляется «как есть». Мы стараемся, чтобы всё работало идеально, но не гарантируем бесперебойную работу серверов, отсутствие ошибок или идеальную синхронизацию видео (она зависит от скорости твоего интернета).",
        "#5. Изменения",
        "Мы можем обновлять эти правила. Если изменения будут существенными, мы сообщим тебе об этом в приложении. Продолжая пользоваться Приложением, ты принимаешь новые правила.",
        "#6. Контакты",
        "Если у тебя есть вопросы, предложения или жалобы на пользователей, пиши в Telegram: $TG."
    )
    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()
    fun installConsent(act: Activity, tv: TextView) {
        val full = "Нажимая «Войти через Google», ты принимаешь Условия использования и Политику конфиденциальности"
        val sp = SpannableString(full)
        fun link(word: String, tab: Int) {
            val s = full.indexOf(word)
            if (s < 0) return
            sp.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    show(act, tab)
                }
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = 0xFF8B5CF6.toInt()
                    ds.isUnderlineText = true
                    ds.isFakeBoldText = true
                }
            }, s, s + word.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        link("Условия использования", TERMS)
        link("Политику конфиденциальности", PRIVACY)
        tv.text = sp
        tv.movementMethod = LinkMovementMethod.getInstance()
        tv.highlightColor = Color.TRANSPARENT
    }
    fun show(act: Activity, startTab: Int) {
        if (act.isFinishing || act.isDestroyed) return
        val d = BottomSheetDialog(act)
        val r = dp(act, 28).toFloat()
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF2E1065.toInt(), 0xFF140A33.toInt())
            ).apply {
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(dp(act, 1), 0x33C4B5FD)
            }
            setPadding(dp(act, 20), dp(act, 10), dp(act, 20), dp(act, 18))
        }
        val handle = View(act).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(act, 2).toFloat()
                setColor(0x55FFFFFF)
            }
        }
        root.addView(handle, LinearLayout.LayoutParams(dp(act, 40), dp(act, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(act, 16)
        })
        root.addView(TextView(act).apply {
            text = "Документы"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(act).apply {
            text = "Nearly · обновлено 27 октября 2026 г."
            setTextColor(0xFFA78BFA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(act, 2) })
        val tabs = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                cornerRadius = dp(act, 24).toFloat()
                setColor(0x1FFFFFFF)
            }
            setPadding(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4))
        }
        fun tab(label: String) = TextView(act).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(act, 11), 0, dp(act, 11))
        }
        val tabPrivacy = tab("Конфиденциальность")
        val tabTerms = tab("Условия")
        tabs.addView(tabPrivacy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tabs.addView(tabTerms, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(tabs, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(act, 16) })
        val content = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(act, 4), 0, dp(act, 8))
        }
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        val h = (act.resources.displayMetrics.heightPixels * 0.52f).toInt()
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h).apply {
            topMargin = dp(act, 8)
        })
        val ok = TextView(act).apply {
            text = "Понятно"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF7C3AED.toInt(), 0xFFEC4899.toInt())
            ).apply { cornerRadius = dp(act, 26).toFloat() }
            isClickable = true
            isFocusable = true
            setOnClickListener { d.dismiss() }
        }
        root.addView(ok, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 52)
        ).apply { topMargin = dp(act, 14) })
        var current = -1
        fun select(t: Int, animate: Boolean) {
            if (t == current) return
            current = t
            fun paint(v: TextView, on: Boolean) {
                if (on) {
                    v.background = GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(0xFF7C3AED.toInt(), 0xFFA855F7.toInt())
                    ).apply { cornerRadius = dp(act, 20).toFloat() }
                    v.setTextColor(Color.WHITE)
                } else {
                    v.background = null
                    v.setTextColor(0xFFC4B5FD.toInt())
                }
            }
            paint(tabPrivacy, t == PRIVACY)
            paint(tabTerms, t == TERMS)
            val fill = {
                render(act, content, if (t == PRIVACY) PRIVACY_TEXT else TERMS_TEXT)
                scroll.scrollTo(0, 0)
            }
            if (!animate) {
                fill()
            } else {
                content.animate().alpha(0f).translationY(dp(act, 10).toFloat())
                    .setDuration(110).withEndAction {
                        fill()
                        content.animate().alpha(1f).translationY(0f)
                            .setDuration(220).setInterpolator(DecelerateInterpolator()).start()
                    }.start()
            }
        }
        tabPrivacy.setOnClickListener { select(PRIVACY, true) }
        tabTerms.setOnClickListener { select(TERMS, true) }
        select(startTab, false)
        d.setContentView(root)
        d.setOnShowListener {
            val sheet = d.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (sheet != null) {
                sheet.setBackgroundColor(Color.TRANSPARENT)
                val bh = BottomSheetBehavior.from(sheet)
                bh.skipCollapsed = true
                bh.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        d.show()
    }
    private fun render(ctx: Context, box: LinearLayout, lines: List<String>) {
        box.removeAllViews()
        for ((i, raw) in lines.withIndex()) {
            when {
                raw.startsWith("#") -> box.addView(TextView(ctx).apply {
                    text = raw.substring(1)
                    setTextColor(0xFFE9D5FF.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
                    typeface = Typeface.DEFAULT_BOLD
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(ctx, 20); bottomMargin = dp(ctx, 4) })
                raw.startsWith("•") -> {
                    val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    val dot = View(ctx).apply {
                        background = GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            intArrayOf(0xFFA855F7.toInt(), 0xFFEC4899.toInt())
                        ).apply { shape = GradientDrawable.OVAL }
                    }
                    row.addView(dot, LinearLayout.LayoutParams(dp(ctx, 7), dp(ctx, 7)).apply {
                        topMargin = dp(ctx, 8)
                        marginEnd = dp(ctx, 12)
                    })
                    row.addView(body(ctx, raw.substring(1), true), LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ))
                    box.addView(row, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(ctx, 6) })
                }
                else -> box.addView(body(ctx, raw, false), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = if (i == 0) 0 else dp(ctx, 6) })
            }
        }
    }
    private fun body(ctx: Context, text: String, boldLead: Boolean): TextView {
        val sp = SpannableString(text)
        if (boldLead) {
            val c = text.indexOf(": ")
            if (c in 1..40) {
                sp.setSpan(StyleSpan(Typeface.BOLD), 0, c + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val at = text.indexOf(TG)
        if (at >= 0) {
            sp.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    try {
                        ctx.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(TG_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (e: Exception) {
                    }
                }
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = 0xFFF0ABFC.toInt()
                    ds.isUnderlineText = true
                    ds.isFakeBoldText = true
                }
            }, at, at + TG.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return TextView(ctx).apply {
            this.text = sp
            setTextColor(0xE6FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setLineSpacing(0f, 1.2f)
            movementMethod = LinkMovementMethod.getInstance()
            highlightColor = Color.TRANSPARENT
        }
    }
}
