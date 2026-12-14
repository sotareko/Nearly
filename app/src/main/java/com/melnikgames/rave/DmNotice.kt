package com.melnikgames.rave

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject

/**
 * Уведомления о новых личных сообщениях в главном меню.
 * Отправитель после успешной отправки кладёт маркер dmi/<получатель>/<ts>_<отправитель>,
 * получатель на главном экране раз в 8 секунд смотрит только новые маркеры.
 */
object DmNotice {
    private fun prefs(c: Context) = c.getSharedPreferences("nearly_dm", Context.MODE_PRIVATE)

    // ---------- отправитель ----------
    fun send(me: String, peer: String, name: String, msg: JSONObject) {
        val k = when {
            msg.optString("photo").isNotEmpty() -> "photo"
            msg.optString("stickerUrl").isNotEmpty() -> "sticker"
            else -> "text"
        }
        put(me, peer, name, k, if (k == "text") msg.optString("text").take(120) else "")
    }

    fun react(me: String, peer: String, name: String, emoji: String) = put(me, peer, name, "react", emoji.take(16))

    private fun put(me: String, peer: String, name: String, kind: String, text: String) {
        try {
            val ts = System.currentTimeMillis().toString().padStart(13, '0')
            val j = JSONObject().put("u", me).put("n", name.take(60)).put("k", kind).put("t", text)
            S3.put("dmi/$peer/${ts}_$me", j.toString())
        } catch (e: Exception) {
        }
    }

    /** Вышли из чата с человеком: его сообщения до этого момента уже прочитаны. */
    fun readPeer(c: Context, peer: String) {
        prefs(c).edit().putLong("dmq_$peer", System.currentTimeMillis()).apply()
    }

    // ---------- получатель ----------
    class Watcher {
        private val ui = Handler(Looper.getMainLooper())
        private var act: Activity? = null
        private var root: FrameLayout? = null
        private var on = false
        private var busy = false
        private var me = ""
        private var banner: View? = null
        private val hide = Runnable { dismiss(false, 0) }
        private val tick = object : Runnable {
            override fun run() {
                if (!on) return
                poll()
                ui.postDelayed(this, 8000L)
            }
        }

        fun start(a: Activity, r: FrameLayout) {
            if (on) return
            me = FirebaseAuth.getInstance().currentUser?.uid ?: return
            act = a
            root = r
            on = true
            ui.post(tick)
        }

        fun stop() {
            on = false
            ui.removeCallbacks(tick)
            ui.removeCallbacks(hide)
            banner?.let { (it.parent as? ViewGroup)?.removeView(it) }
            banner = null
            act = null
            root = null
        }

        private fun poll() {
            val a = act ?: return
            if (busy) return
            busy = true
            val owner = me
            val p = prefs(a)
            val sk = "inbox_seen_$owner"
            val seen = p.getString(sk, null)
            if (seen == null) {
                // первый запуск: старые маркеры не показываем
                p.edit().putString(sk, "dmi/$owner/" + System.currentTimeMillis().toString().padStart(13, '0')).apply()
                busy = false
                return
            }
            Thread {
                try {
                    val fresh = S3.list("dmi/$owner/", seen) ?: return@Thread
                    if (fresh.isEmpty()) return@Thread
                    p.edit().putString(sk, fresh.last()).apply()
                    val items = ArrayList<JSONObject>()
                    for (k in fresh.takeLast(20)) {
                        val ts = k.substringAfterLast('/').substringBefore('_').toLongOrNull() ?: 0L
                        val t = S3.get(k) ?: continue
                        val j = try { JSONObject(t) } catch (e: Exception) { continue }
                        val u = j.optString("u")
                        if (u.isEmpty() || u == owner) continue
                        if (ts <= p.getLong("dmq_$u", 0L)) continue
                        items.add(j)
                    }
                    if (items.isEmpty()) return@Thread
                    val last = items.last()
                    val n = items.count { it.optString("u") == last.optString("u") }
                    a.runOnUiThread { if (on && act === a) show(a, last, n) }
                } finally {
                    busy = false
                }
            }.start()
        }

        @SuppressLint("ClickableViewAccessibility")
        private fun show(a: Activity, j: JSONObject, count: Int) {
            val r = root ?: return
            if (a.isFinishing || a.isDestroyed) return
            dismiss(true, 0)
            val d = a.resources.displayMetrics.density
            val uid = j.optString("u")
            val name = j.optString("n").ifEmpty { "Гость" }
            val body = when (j.optString("k")) {
                "photo" -> "Фото"
                "sticker" -> "Стикер"
                "react" -> "Реакция " + j.optString("t")
                else -> j.optString("t")
            }
            val sub = if (count > 1) body + "  ·  ещё " + (count - 1) else body

            val card = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * d).toInt(), (10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt())
                background = GradientDrawable().apply {
                    setColor(ContextCompat.getColor(a, R.color.nm_surface))
                    cornerRadius = 18 * d
                    setStroke(maxOf(1, d.toInt()), 0x26FFFFFF)
                }
                elevation = 10 * d
                isClickable = true
            }
            val img = ImageView(a).apply {
                setImageDrawable(Avatars.initials(a, name, uid))
            }
            card.addView(img, LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))
            Profiles.get(uid) { prof ->
                if (img.isAttachedToWindow && prof.avatar != null) img.setImageDrawable(Avatars.circle(a, prof.avatar))
            }
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(a).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(ContextCompat.getColor(a, R.color.nm_text))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            col.addView(TextView(a).apply {
                text = sub
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(ContextCompat.getColor(a, R.color.nm_text_dim))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val cl = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            cl.leftMargin = (12 * d).toInt()
            card.addView(col, cl)
            val x = TextView(a).apply {
                text = "✕"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(ContextCompat.getColor(a, R.color.nm_text_dim))
                setOnClickListener { dismiss(false, 0) }
            }
            card.addView(x, LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))

            var x0 = 0f
            var y0 = 0f
            var moved = false
            card.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = e.rawX
                        y0 = e.rawY
                        moved = false
                        ui.removeCallbacks(hide)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - x0
                        val dy = minOf(0f, e.rawY - y0)
                        if (Math.abs(dx) > 8 * d || dy < -8 * d) moved = true
                        if (moved) {
                            v.translationX = dx
                            v.translationY = dy
                            val f = maxOf(Math.abs(dx) / (v.width * 0.6f), -dy / (60 * d))
                            v.alpha = 1f - minOf(1f, f) * 0.7f
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = e.rawX - x0
                        val dy = e.rawY - y0
                        if (!moved) {
                            dismiss(true, 0)
                            a.startActivity(DmActivity.intent(a, uid, name))
                        } else if (Math.abs(dx) > v.width * 0.3f) {
                            dismiss(false, if (dx > 0) 1 else -1)
                        } else if (dy < -30 * d) {
                            dismiss(false, 0)
                        } else {
                            v.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(160).start()
                            ui.postDelayed(hide, 4000L)
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        v.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(160).start()
                        ui.postDelayed(hide, 4000L)
                        true
                    }
                    else -> false
                }
            }

            val top = ViewCompat.getRootWindowInsets(r)?.getInsets(WindowInsetsCompat.Type.systemBars())?.top
                ?: (24 * d).toInt()
            val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
            lp.leftMargin = (12 * d).toInt()
            lp.rightMargin = (12 * d).toInt()
            lp.topMargin = top + (8 * d).toInt()
            r.addView(card, lp)
            banner = card
            card.alpha = 0f
            card.translationY = -60 * d
            card.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
            ui.postDelayed(hide, 6000L)
        }

        /** dir: 0 вверх, 1 вправо, -1 влево */
        private fun dismiss(instant: Boolean, dir: Int) {
            ui.removeCallbacks(hide)
            val v = banner ?: return
            banner = null
            val rm = Runnable { (v.parent as? ViewGroup)?.removeView(v) }
            if (instant) {
                v.animate().cancel()
                rm.run()
                return
            }
            val an = v.animate().alpha(0f).setDuration(180)
            if (dir != 0) an.translationX(dir * v.width.toFloat()) else an.translationY(-(v.height + 40f))
            an.withEndAction(rm).start()
        }
    }
}
