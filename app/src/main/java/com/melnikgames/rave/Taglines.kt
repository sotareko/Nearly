package com.melnikgames.rave
import android.content.Context
import android.content.SharedPreferences
import android.text.TextUtils
import android.view.View
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.random.Random
object Taglines {
    private const val PREFS = "rave_taglines"
    private const val KEY = "last"
    private const val AUTO_MS = 10_000L
    private const val MAX_LEN = 30
    private val EXTRA = listOf(
        "Кино на расстоянии руки",
        "Твой кинозал — в кармане",
        "Фильм один, эмоции общие",
        "Пауза у одного — у всех",
        "Километры не помеха кино",
        "Общий экран для близких",
        "Один клик — и ты в комнате",
        "Друг далеко, реакции рядом",
        "Кино без границ",
        "Лучший повод набрать друга",
        "Вместе скучное веселее",
        "Домашний кинотеатр онлайн",
        "Тёплые вечера с видео",
        "Синхронизация — наша забота",
        "Пусть все смотрят вместе",
        "Твой фильм, твои правила",
        "Свидание на расстоянии",
        "Выбери видео, остальное мы",
        "Покажи друзьям любимое",
        "Каждый просмотр — событие",
        "Просто смотрите вместе",
        "Твой экран становится общим",
        "Сделайте вечер особенным",
        "Смотри. Обсуждай. Повтори",
        "Дружба и кино — дуэт",
        "Мир меньше, когда вместе",
        "Нет очередей — есть комната",
        "Уют не зависит от адреса",
        "Приглашайте и наслаждайтесь",
        "Ваши эмоции в одном ритме",
        "Без билетов и очередей",
        "Видео идёт у всех сразу"
    )
    private var list: List<String> = emptyList()
    private var cur = 0
    private var prefs: SharedPreferences? = null
    private var ref: WeakReference<TextView>? = null
    private val auto = Runnable { tick() }
    private fun pickNext(size: Int, last: Int): Int {
        if (size <= 1) return 0
        var i = Random.nextInt(size - 1)
        if (last in 0 until size && i >= last) i++
        return i
    }
    fun install(tv: TextView) {
        ref?.get()?.removeCallbacks(auto)
        val ctx = tv.context
        list = (listOf(ctx.getString(R.string.tagline)) + EXTRA).filter { it.length <= MAX_LEN }
        if (list.isEmpty()) list = EXTRA
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        ref = WeakReference(tv)
        tv.maxLines = 1
        tv.ellipsize = TextUtils.TruncateAt.END
        cur = pickNext(list.size, p.getInt(KEY, -1))
        p.edit().putInt(KEY, cur).apply()
        tv.text = list[cur]
        tv.isClickable = true
        tv.setOnClickListener { next() }
        tv.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                schedule()
            }
            override fun onViewDetachedFromWindow(v: View) {
                v.removeCallbacks(auto)
            }
        })
        schedule()
    }
    private fun schedule() {
        val tv = ref?.get() ?: return
        tv.removeCallbacks(auto)
        tv.postDelayed(auto, AUTO_MS)
    }
    private fun tick() {
        val tv = ref?.get() ?: return
        if (!tv.isAttachedToWindow) return
        if (tv.windowVisibility == View.VISIBLE) next() else schedule()
    }
    private fun next() {
        val tv = ref?.get() ?: return
        if (list.isEmpty()) return
        cur = pickNext(list.size, cur)
        prefs?.edit()?.putInt(KEY, cur)?.apply()
        swap(tv, list[cur])
        schedule()
    }
    private var gen = 0
    private fun swap(tv: TextView, text: String) {
        val my = ++gen
        tv.animate().cancel()
        tv.pivotX = 0f
        tv.pivotY = tv.height / 2f
        tv.animate()
            .scaleX(1.12f).scaleY(1.12f)
            .setDuration(120)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .withEndAction {
                if (my != gen) return@withEndAction
                tv.animate()
                    .scaleX(0f).scaleY(0f).alpha(0f)
                    .setDuration(180)
                    .setInterpolator(android.view.animation.AccelerateInterpolator())
                    .withEndAction {
                        if (my != gen) return@withEndAction
                        tv.text = text
                        tv.post {
                            if (my != gen) return@post
                            tv.pivotY = tv.height / 2f
                            tv.animate()
                                .scaleX(1.18f).scaleY(1.18f).alpha(1f)
                                .setDuration(240)
                                .setInterpolator(android.view.animation.DecelerateInterpolator())
                                .withEndAction {
                                    if (my != gen) return@withEndAction
                                    tv.animate()
                                        .scaleX(1f).scaleY(1f)
                                        .setDuration(200)
                                        .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                                        .start()
                                }
                                .start()
                        }
                    }
                    .start()
            }
            .start()
    }
}
