package com.melnikgames.rave
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.app.Activity
import android.content.Intent
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlin.random.Random
object SplashAnimator {
    private const val RING_DONE_MS = 1000L
    private const val SWAP_DELAY_MS = 250L
    private const val SWAP_DURATION_MS = 350L
    private const val PHRASE_HOLD_MS = 1000L
    private const val EXIT_FADE_MS = 300L
    private val PHRASES = listOf(
        "Смотрим вместе в любой точке мира",
        "Расстояния нет, когда есть кино",
        "Попкорн готов? Тогда начинаем",
        "Один экран на двоих — пусть и в разных городах",
        "Лучшее кино — то, которое смотришь с другом",
        "Выключай свет, включай Nearly",
        "Сегодня вечером — только ты и кино",
        "Синхронно, как будто сидите на одном диване",
        "Пусть этот вечер будет уютным",
        "Один кадр на двоих",
        "Время смотреть вместе",
        "С хорошей компанией любой фильм лучше",
        "Диван далеко, а друг рядом",
        "Сначала чай, потом кино",
        "Самое время для твоего киновечера",
        "Друзья ближе, чем кажется",
        "Тише, сейчас будет самое интересное",
        "Всё начинается с одного нажатия на play",
        "Не торопись — фильм подождёт",
        "Уютный вечер уже загружается",
        "Возьми плед — остальное мы синхронизируем",
        "Твои люди — твоё кино",
        "Эмоции лучше делить на двоих",
        "Смеяться вместе веселее",
        "Любимое видео — любимый человек рядом",
        "Вечер, друзья и хорошее видео",
        "Никаких «ты уже дошёл до этой сцены?»",
        "Одни и те же мгновения в разных городах",
        "Поставь на паузу — мы подождём друга",
        "Кино начинается, когда вы оба готовы",
        "Любимое место, любимый снэк, любимый друг",
        "Минута тишины перед отличным фильмом",
        "Лучшие сцены уже ждут тебя",
        "Мир подождёт — сейчас кино",
        "Отложи дела, пора отдыхать",
        "Каждый вечер может стать киновечером",
        "Дружба — это когда смотришь одно и то же",
        "Не пропускай титры — там бывают сюрпризы",
        "Спокойный вечер начинается здесь",
        "Новый просмотр — новые воспоминания",
        "Вместе веселее, вместе уютнее",
        "Мы синхронизируем — ты наслаждайся",
        "Только без спойлеров, договорились?",
        "Идеальный момент создать комнату",
        "Позови друга — и поехали",
        "Секунда в секунду, кадр в кадр",
        "Покажи другу то, что любишь сам",
        "Время, проведённое вместе, — самое ценное",
        "Немного магии для твоего вечера",
        "Свет приглушён, звук включён",
        "Смех, реакции, комментарии — как вживую",
        "Лучшее место в зале — рядом с другом",
        "Поехали смотреть",
        "Сегодня точно что-нибудь посмотрим",
        "Нажми play — остальное сделаем мы",
        "Хороший фильм ищет хорошего зрителя",
        "Три, два, один… кино!",
        "Не забудь про любимую кружку",
        "Пусть сегодня будет без дедлайнов",
        "Всё по-настоящему, даже на расстоянии"
    )
    private fun pickPhrase(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("splash_prefs", Context.MODE_PRIVATE)
        val last = prefs.getInt("last_phrase", -1)
        var i = Random.nextInt(PHRASES.size)
        if (i == last) i = (i + 1 + Random.nextInt(PHRASES.size - 1)) % PHRASES.size
        prefs.edit().putInt("last_phrase", i).apply()
        return PHRASES[i]
    }
    private var sawFirst = false
    fun install(activity: Activity, savedInstanceState: Bundle?, onFinished: (() -> Unit)? = null) {
        val cold = !sawFirst
        sawFirst = true
        val fromLauncher = activity.intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (cold || fromLauncher)) {
            installSystemExit(activity, onFinished)
        } else if (savedInstanceState == null) {
            installOverlay(activity, onFinished)
        }
    }
    private const val F_LOGO_DUR = 900L        // уменьшение логотипа и подъём
    private const val F_GLOW_IN = 1200L        // плавное появление свечения
    private const val F_GLOW_OUT_LEAD = 800L   // за сколько до конца начинает гаснуть свечение
    private const val F_TITLE_AT = 250L        // появление Nearly (та же анимация, что в главном меню)
    private const val F_BURST_AT = 1800L       // разлёт букв, как при тапе (после появления всех букв)
    private const val F_SWAP_AT = 3100L        // логотип и Nearly начинают прятаться
    private const val F_OUT_DUR = 450L         // скрытие логотипа и букв
    private const val F_PHRASE_DUR = 650L      // появление фразы
    private const val F_FADE_AT = 4500L        // старт финального растворения
    private const val F_FADE_DUR = 500L        // длительность растворения
    private fun playFinale(
        activity: Activity,
        container: ViewGroup,
        logo: View,
        logoUp: Float,      // dp, на сколько логотип уходит вверх
        textFinalY: Float,  // dp, итоговое положение текста относительно центра
        onDone: () -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        val ease = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
        val soft = android.view.animation.PathInterpolator(0.4f, 0f, 0.15f, 1f)
        val sine = android.view.animation.PathInterpolator(0.37f, 0f, 0.63f, 1f)
        fun pv(p: android.util.Property<View, Float>, vararg v: Float) =
            android.animation.PropertyValuesHolder.ofFloat(p, *v)
        fun a(
            v: View,
            delay: Long,
            dur: Long,
            ip: android.animation.TimeInterpolator,
            vararg p: android.animation.PropertyValuesHolder
        ): android.animation.ObjectAnimator =
            android.animation.ObjectAnimator.ofPropertyValuesHolder(v, *p).also {
                it.startDelay = delay
                it.duration = dur
                it.interpolator = ip
            }
        val glowSize = (300 * d).toInt()
        val glow = View(activity).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT
                gradientRadius = glowSize / 2f
                setGradientCenter(0.5f, 0.5f)
                colors = intArrayOf(0x668B5CF6, 0x33EC4899, 0x00000000)
            }
            alpha = 0f
            scaleX = 0.6f
            scaleY = 0.6f
        }
        container.addView(
            glow, 0,
            FrameLayout.LayoutParams(glowSize, glowSize, Gravity.CENTER)
        )
        // Тот же вью, что и заголовок главного меню: градиент, свечение, падение букв и разлёт по тапу
        val title = NearlyTitleView(activity).apply {
            text = activity.getString(R.string.app_name)
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 46f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            translationY = textFinalY * d
        }
        container.postDelayed({
            // t0 вью берётся при добавлении в окно — появление стартует ровно в этот момент
            container.addView(
                title,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
        }, F_TITLE_AT)
        container.postDelayed({
            if (title.isAttachedToWindow) title.burst(true)
        }, F_BURST_AT)
        val phrase = TextView(activity).apply {
            text = pickPhrase(activity)
            setTextColor(0xFFC4B5FD.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false
            setLineSpacing(0f, 1.15f)
            alpha = 0f
            translationY = 16 * d
        }
        val phraseLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        phraseLp.leftMargin = (32 * d).toInt()
        phraseLp.rightMargin = (32 * d).toInt()
        container.addView(phrase, phraseLp)
        val up = -logoUp * d
        val total = F_FADE_AT + F_FADE_DUR
        val anims = ArrayList<Animator>()
        anims.add(a(logo, 0, F_LOGO_DUR, soft,
            pv(View.SCALE_X, 1f, 0.5f), pv(View.SCALE_Y, 1f, 0.5f),
            pv(View.TRANSLATION_Y, 0f, up)))
        anims.add(a(glow, 0, F_GLOW_IN, sine, pv(View.ALPHA, 0f, 1f)))
        anims.add(a(glow, 0, total, sine,
            pv(View.SCALE_X, 0.6f, 1.25f), pv(View.SCALE_Y, 0.6f, 1.25f)))
        anims.add(a(glow, 0, F_LOGO_DUR, soft, pv(View.TRANSLATION_Y, 0f, up)))
        anims.add(a(glow, F_FADE_AT - F_GLOW_OUT_LEAD, F_GLOW_OUT_LEAD + F_FADE_DUR, sine,
            pv(View.ALPHA, 1f, 0f)))
        anims.add(a(title, F_SWAP_AT, F_OUT_DUR, sine,
            pv(View.ALPHA, 1f, 0f)))
        anims.add(a(logo, F_SWAP_AT, F_OUT_DUR, sine,
            pv(View.ALPHA, 1f, 0f)))
        anims.add(a(phrase, F_SWAP_AT + 150, F_PHRASE_DUR, ease,
            pv(View.ALPHA, 0f, 1f), pv(View.TRANSLATION_Y, 16 * d, 0f)))
        anims.add(a(container, F_FADE_AT, F_FADE_DUR, sine,
            pv(View.ALPHA, 1f, 0f), pv(View.SCALE_X, 1f, 1.03f), pv(View.SCALE_Y, 1f, 1.03f)))
        container.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        android.animation.AnimatorSet().apply {
            playTogether(anims)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    container.setLayerType(View.LAYER_TYPE_NONE, null)
                    onDone()
                }
            })
            start()
        }
    }
    @RequiresApi(Build.VERSION_CODES.S)
    private fun installSystemExit(activity: Activity, onFinished: (() -> Unit)?) {
        activity.splashScreen.setOnExitAnimationListener { splash ->
            splash.iconView?.visibility = View.INVISIBLE
            val size = (288 * activity.resources.displayMetrics.density).toInt()
            val logo = ImageView(activity).apply {
                setImageResource(R.drawable.splash_icon_animated)
            }
            splash.addView(logo, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            logo.post {
                (logo.drawable as? Animatable)?.start()
                splash.postDelayed({
                    playFinale(
                        activity = activity,
                        container = splash,
                        logo = logo,
                        logoUp = 50f,
                        textFinalY = 28f,
                        onDone = {
                            splash.remove()
                            onFinished?.invoke()
                        }
                    )
                }, RING_DONE_MS)
            }
        }
    }
    private fun installOverlay(activity: Activity, onFinished: (() -> Unit)?) {
        val decor = activity.window.decorView as ViewGroup
        val size = (120 * activity.resources.displayMetrics.density).toInt()
        val logo = ImageView(activity).apply {
            setImageResource(R.drawable.splash_icon_animated)
        }
        val overlay = FrameLayout(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg_dark))
            isClickable = true
            addView(logo, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        }
        decor.addView(
            overlay,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        overlay.post {
            (logo.drawable as? Animatable)?.start()
            overlay.postDelayed({
                playFinale(
                    activity = activity,
                    container = overlay,
                    logo = logo,
                    logoUp = 36f,
                    textFinalY = 24f,
                    onDone = {
                        decor.removeView(overlay)
                        onFinished?.invoke()
                    }
                )
            }, RING_DONE_MS)
        }
    }
}
