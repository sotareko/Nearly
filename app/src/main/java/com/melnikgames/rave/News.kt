package com.melnikgames.rave

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import coil.load
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ServerValue

object News {
    const val PUBLISHER_UID = "zY3X3UfP0yQj00HouYEeOcKwcqs1"
    const val MAX_TEXT = 1500
    private const val LIMIT = 40
    // Узел app_config уже открыт на запись админу (там контактное фото и версия), поэтому правила не нужны.
    private fun node() = Fb.db.getReference("app_config").child("news")
    private const val SEEN_KEY = "news_seen_ts"
    private const val S3_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private const val PROXY_PREFIX = "https://rave-upload.melnikovsko.workers.dev/f/"

    class Post(val id: String, val text: String, val photo: String, val ts: Long)

    fun canPublish(): Boolean = try {
        FirebaseAuth.getInstance().currentUser?.uid == PUBLISHER_UID
    } catch (e: Exception) {
        false
    }

    /** Подписка на ленту. В колбэк приходит null, если база не отдала данные. Возвращает функцию отписки. */
    fun watch(onData: (List<Post>?) -> Unit): () -> Unit {
        val q = node().orderByKey().limitToLast(LIMIT)
        val l = valueListener(onError = { onData(null) }) { snap ->
            val out = ArrayList<Post>()
            for (c in snap.children) {
                val key = c.key ?: continue
                val text = c.str("text")
                val photo = c.str("photo")
                if (text.isEmpty() && photo.isEmpty()) continue
                out.add(Post(key, text, photo, c.lng("ts")))
            }
            out.sortByDescending { it.ts }
            onData(out)
        }
        q.addValueEventListener(l)
        return { q.removeEventListener(l) }
    }

    fun publish(text: String, photo: String, done: (Boolean) -> Unit) {
        val uid = try {
            FirebaseAuth.getInstance().currentUser?.uid
        } catch (e: Exception) {
            null
        }
        if (uid != PUBLISHER_UID) {
            done(false)
            return
        }
        val m = HashMap<String, Any>()
        m["text"] = text.take(MAX_TEXT)
        if (photo.isNotEmpty()) m["photo"] = photo
        m["ts"] = ServerValue.TIMESTAMP
        m["by"] = uid
        node().push().setValue(m).addOnCompleteListener { done(it.isSuccessful) }
    }

    fun delete(id: String, done: (Boolean) -> Unit) {
        if (!canPublish()) {
            done(false)
            return
        }
        node().child(id).removeValue().addOnCompleteListener { done(it.isSuccessful) }
    }

    private fun prefs(c: Context) = c.getSharedPreferences("rave_prefs", Context.MODE_PRIVATE)

    fun lastSeen(c: Context): Long = prefs(c).getLong(SEEN_KEY, 0L)

    fun markSeen(c: Context, ts: Long) {
        if (ts > lastSeen(c)) prefs(c).edit().putLong(SEEN_KEY, ts).apply()
    }

    fun proxyUrl(url: String): String? =
        if (url.startsWith(S3_PREFIX)) PROXY_PREFIX + url.substring(S3_PREFIX.length) else null

    fun loadInto(img: ImageView, url: String) {
        img.tag = url
        img.load(url) {
            listener(onError = { _, _ ->
                val alt = proxyUrl(url)
                if (alt != null && img.tag == url) img.load(alt)
            })
        }
    }
}

/** Строка «Новости» на главном экране: подпись с последней публикацией и точка, если есть непрочитанное. */
object NewsPanel {
    fun install(a: Activity, card: View, sub: TextView, dot: View, pickPhoto: () -> Unit) {
        var stop: (() -> Unit)? = null
        var posts: List<News.Post>? = null

        fun render() {
            val list = posts
            val first = list?.firstOrNull()
            sub.text = when {
                list == null -> "Не удалось загрузить"
                first == null -> "Пока ничего нет"
                else -> first.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: "Фото"
            }
            dot.visibility = if (first != null && first.ts > News.lastSeen(a)) View.VISIBLE else View.GONE
        }

        fun start() {
            if (stop != null) return
            stop = News.watch { p ->
                posts = p
                render()
            }
        }

        card.setOnClickListener {
            NewsDialog.show(a, pickPhoto) { render() }
        }
        card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                start()
            }

            override fun onViewDetachedFromWindow(v: View) {
                stop?.invoke()
                stop = null
            }
        })
        if (card.isAttachedToWindow) start()
    }
}
