package com.melnikgames.rave
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlin.random.Random
object SplashAnimator {
    private const val RING_DONE_MS = 1000L
    private const val LOGO_SIZE_DP = 240
    private const val LOGO_UP_DP = 64f
    private const val LOGO_SCALE = 0.92f
    private const val TITLE_Y_DP = 30f
    private const val LINE_Y_DP = 72f
    private const val PHRASE_Y_DP = 104f
    private const val F_LOGO_DUR = 520L
    private const val F_LETTER_AT = 160L
    private const val F_LETTER_STEP = 60L
    private const val F_LETTER_DUR = 520L
    private const val F_TINT_DUR = 900L
    private const val F_LINE_AT = 760L
    private const val F_LINE_DUR = 520L
    private const val F_PHRASE_AT = 1100L
    private const val F_PHRASE_DUR = 520L
    private const val F_FADE_AT = 2250L
    private const val F_FADE_DUR = 400L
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
    private fun playFinale(
        activity: Activity,
        container: ViewGroup,
        logo: View,
        onDone: () -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        val textColor = ContextCompat.getColor(activity, R.color.nm_text)
        val dimColor = ContextCompat.getColor(activity, R.color.nm_text_dim)
        val accent = ContextCompat.getColor(activity, R.color.nm_accent)
        val ease = PathInterpolator(0.22f, 1f, 0.36f, 1f)
        val sine = PathInterpolator(0.37f, 0f, 0.63f, 1f)
        val anims = ArrayList<Animator>()
        // Логотип почти не уменьшается: чуть поднимается, освобождая место слову
        anims.add(
            ObjectAnimator.ofPropertyValuesHolder(
                logo,
                android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, -LOGO_UP_DP * d),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, LOGO_SCALE),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, LOGO_SCALE)
            ).also {
                it.duration = F_LOGO_DUR
                it.interpolator = sine
            }
        )
        // Слово: буквы по одной поднимаются снизу, по ним пробегает акцентный цвет
        val word = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            translationY = TITLE_Y_DP * d
        }
        val name = activity.getString(R.string.app_name)
        for ((i, ch) in name.withIndex()) {
            val tv = TextView(activity).apply {
                text = ch.toString()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                includeFontPadding = false
                setTextColor(accent)
                alpha = 0f
                translationY = 22f * d
            }
            word.addView(
                tv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            val at = F_LETTER_AT + i * F_LETTER_STEP
            anims.add(
                ObjectAnimator.ofPropertyValuesHolder(
                    tv,
                    android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 22f * d, 0f)
                ).also {
                    it.startDelay = at
                    it.duration = F_LETTER_DUR
                    it.interpolator = ease
                }
            )
            anims.add(
                ObjectAnimator.ofArgb(tv, "textColor", accent, textColor).also {
                    it.startDelay = at + 120
                    it.duration = F_TINT_DUR
                    it.interpolator = sine
                }
            )
        }
        container.addView(
            word,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        // Тонкая линия «синхрона» расходится от центра
        val line = View(activity).apply {
            setBackgroundColor(accent)
            scaleX = 0f
            alpha = 0f
            translationY = LINE_Y_DP * d
        }
        container.addView(
            line,
            FrameLayout.LayoutParams((112 * d).toInt(), (2 * d).toInt().coerceAtLeast(2), Gravity.CENTER)
        )
        anims.add(
            ObjectAnimator.ofPropertyValuesHolder(
                line,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 0f, 1f),
                android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f)
            ).also {
                it.startDelay = F_LINE_AT
                it.duration = F_LINE_DUR
                it.interpolator = ease
            }
        )
        val phrase = TextView(activity).apply {
            text = pickPhrase(activity)
            setTextColor(dimColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false
            setLineSpacing(0f, 1.15f)
            alpha = 0f
            translationY = (PHRASE_Y_DP + 12f) * d
        }
        val phraseLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        phraseLp.leftMargin = (32 * d).toInt()
        phraseLp.rightMargin = (32 * d).toInt()
        container.addView(phrase, phraseLp)
        anims.add(
            ObjectAnimator.ofPropertyValuesHolder(
                phrase,
                android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, (PHRASE_Y_DP + 12f) * d, PHRASE_Y_DP * d)
            ).also {
                it.startDelay = F_PHRASE_AT
                it.duration = F_PHRASE_DUR
                it.interpolator = ease
            }
        )
        anims.add(
            ObjectAnimator.ofFloat(container, View.ALPHA, 1f, 0f).also {
                it.startDelay = F_FADE_AT
                it.duration = F_FADE_DUR
                it.interpolator = sine
            }
        )
        container.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        AnimatorSet().apply {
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
            val size = (LOGO_SIZE_DP * activity.resources.displayMetrics.density).toInt()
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
        val size = (LOGO_SIZE_DP * activity.resources.displayMetrics.density).toInt()
        val logo = ImageView(activity).apply {
            setImageResource(R.drawable.splash_icon_animated)
        }
        val overlay = FrameLayout(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.nm_bg))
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
                    onDone = {
                        decor.removeView(overlay)
                        onFinished?.invoke()
                    }
                )
            }, RING_DONE_MS)
        }
    }
}
