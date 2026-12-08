package com.melnikgames.rave

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Html
import android.text.InputType
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.text.TextUtils
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

private val YT_BG = 0xFF101113.toInt()
private val YT_CARD = 0xFF181B1F.toInt()
private val YT_LINE = 0xFF262A30.toInt()
private val YT_SUB = 0xFF8D939C.toInt()
private val YT_ACCENT = 0xFF3ECF9E.toInt()
private val YT_ERR = 0xFFFF7A7A.toInt()

private fun Context.say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
private fun Context.ytDp(v: Int) = (v * resources.displayMetrics.density).toInt()

private fun Context.ytRound(color: Int, r: Int, stroke: Int = 0): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = ytDp(r).toFloat()
    if (stroke != 0) g.setStroke(ytDp(1), stroke)
    return g
}

private fun Context.ytPill(label: String, filled: Boolean, click: () -> Unit): TextView {
    val t = TextView(this)
    t.text = label
    t.textSize = 15f
    t.gravity = Gravity.CENTER
    t.typeface = Typeface.DEFAULT_BOLD
    t.setPadding(ytDp(20), ytDp(14), ytDp(20), ytDp(14))
    t.setTextColor(if (filled) 0xFF0B1F18.toInt() else YT_ACCENT)
    t.background = ytRound(if (filled) YT_ACCENT else 0x00000000, 16)
    t.setOnClickListener { click() }
    return t
}

data class YtHit(val id: String, val title: String, val channel: String, val duration: String, val thumb: String)

class YtResult(val code: Int, val body: String)

class YtSearch(val hits: List<YtHit> = emptyList(), val error: String? = null, val keyProblem: Boolean = false)

private val ytPool = Executors.newFixedThreadPool(4)
private val ytThumbs = LruCache<String, Bitmap>(60)

private fun ytLoadThumb(url: String, into: ImageView) {
    into.tag = url
    into.setImageDrawable(null)
    if (url.isEmpty()) return
    val cached = ytThumbs.get(url)
    if (cached != null) {
        into.setImageBitmap(cached)
        return
    }
    ytPool.execute {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            val b = c.inputStream.use { BitmapFactory.decodeStream(it) }
            c.disconnect()
            if (b != null) {
                ytThumbs.put(url, b)
                into.post { if (into.tag == url) into.setImageBitmap(b) }
            }
        } catch (e: Exception) {
        }
    }
}

@Suppress("DEPRECATION")
private fun ytCertSha1(ctx: Context): String = try {
    val pm = ctx.packageManager
    val sig = if (Build.VERSION.SDK_INT >= 28) {
        val s = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
        if (s == null) null
        else if (s.hasMultipleSigners()) s.apkContentsSigners.firstOrNull()
        else s.signingCertificateHistory.firstOrNull()
    } else {
        pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
    }
    if (sig == null) "" else MessageDigest.getInstance("SHA-1").digest(sig.toByteArray()).joinToString("") { "%02X".format(it) }
} catch (e: Exception) {
    ""
}

private fun ytGet(ctx: Context, url: String): YtResult {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 10000
        c.readTimeout = 10000
        // нужны, если ключ позже ограничат конкретным Android-приложением
        c.setRequestProperty("X-Android-Package", ctx.packageName)
        val sha = ytCertSha1(ctx)
        if (sha.isNotEmpty()) c.setRequestProperty("X-Android-Cert", sha)
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return YtResult(code, body)
    } finally {
        c.disconnect()
    }
}

private fun ytFailure(r: YtResult): YtSearch {
    var reason = ""
    var msg = ""
    try {
        val e = JSONObject(r.body).getJSONObject("error")
        msg = e.optString("message")
        reason = e.optJSONArray("errors")?.optJSONObject(0)?.optString("reason") ?: ""
    } catch (e: Exception) {
    }
    return when {
        reason == "quotaExceeded" || reason == "dailyLimitExceeded" ->
            YtSearch(error = "Дневной лимит YouTube исчерпан. Он обновится завтра")
        reason == "keyInvalid" || msg.contains("API key not valid", true) ->
            YtSearch(error = "Ключ неверный. Проверь, что он скопирован целиком", keyProblem = true)
        reason == "accessNotConfigured" || msg.contains("has not been used", true) || msg.contains("disabled", true) ->
            YtSearch(error = "В проекте не включён YouTube Data API v3", keyProblem = true)
        msg.contains("blocked", true) || msg.contains("restrict", true) || reason == "ipRefererBlocked" ->
            YtSearch(error = "Ключ ограничен: проверь имя пакета и SHA-1 в настройках ключа", keyProblem = true)
        r.code == 400 || r.code == 403 ->
            YtSearch(error = "YouTube отклонил ключ (${r.code})", keyProblem = true)
        else -> YtSearch(error = "Ошибка YouTube (${r.code})")
    }
}

@Suppress("DEPRECATION")
private fun ytPlain(s: String) = Html.fromHtml(s).toString()

private fun ytDuration(iso: String): String {
    val m = Regex("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?").matchEntire(iso) ?: return ""
    val h = m.groupValues[1].toIntOrNull() ?: 0
    val mm = m.groupValues[2].toIntOrNull() ?: 0
    val s = m.groupValues[3].toIntOrNull() ?: 0
    return if (h > 0) "%d:%02d:%02d".format(h, mm, s) else "%d:%02d".format(mm, s)
}

private fun ytSearch(ctx: Context, key: String, q: String): YtSearch {
    val k = URLEncoder.encode(key, "UTF-8")
    val s = ytGet(
        ctx,
        "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoEmbeddable=true" +
            "&videoSyndicated=true&maxResults=15&q=" + URLEncoder.encode(q, "UTF-8") + "&key=" + k
    )
    if (s.code != 200) return ytFailure(s)
    val items = JSONObject(s.body).getJSONArray("items")
    val base = LinkedHashMap<String, YtHit>()
    for (i in 0 until items.length()) {
        val o = items.getJSONObject(i)
        val sn = o.getJSONObject("snippet")
        if (sn.optString("liveBroadcastContent", "none") != "none") continue
        val id = o.getJSONObject("id").optString("videoId")
        if (id.isEmpty()) continue
        val th = sn.optJSONObject("thumbnails")
        val url = th?.optJSONObject("medium")?.optString("url") ?: th?.optJSONObject("default")?.optString("url") ?: ""
        base[id] = YtHit(id, ytPlain(sn.optString("title")), ytPlain(sn.optString("channelTitle")), "", url)
    }
    if (base.isEmpty()) return YtSearch()
    val v = ytGet(
        ctx,
        "https://www.googleapis.com/youtube/v3/videos?part=contentDetails,status&id=" +
            base.keys.joinToString(",") + "&key=" + k
    )
    val out = ArrayList<YtHit>()
    if (v.code == 200) {
        val arr = JSONObject(v.body).getJSONArray("items")
        val info = HashMap<String, Pair<String, Boolean>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            info[o.getString("id")] = Pair(
                ytDuration(o.getJSONObject("contentDetails").optString("duration")),
                o.getJSONObject("status").optBoolean("embeddable", true)
            )
        }
        for ((id, h) in base) {
            val inf = info[id] ?: continue
            if (inf.second) out.add(h.copy(duration = inf.first))
        }
    } else {
        out.addAll(base.values)
    }
    return YtSearch(out)
}

object YouTube {
    private fun prefs(c: Context) = c.getSharedPreferences("youtube", Context.MODE_PRIVATE)

    internal fun key(c: Context): String = prefs(c).getString("key", "") ?: ""
    internal fun saveKey(c: Context, k: String) {
        prefs(c).edit().putString("key", k).apply()
    }

    fun addButton(a: Activity, anchor: View) {
        val parent = anchor.parent as? ViewGroup ?: return
        val btn = TextView(a)
        btn.text = "Найти на YouTube"
        btn.textSize = 16f
        btn.typeface = Typeface.DEFAULT_BOLD
        btn.gravity = Gravity.CENTER
        btn.setTextColor(ContextCompat.getColor(a, R.color.nm_text))
        btn.background = a.ytRound(YT_CARD, 20, YT_LINE)
        btn.setOnClickListener { a.startActivity(Intent(a, YouTubeSearchActivity::class.java)) }
        parent.addView(btn, parent.indexOfChild(anchor) + 1)
        val lp = btn.layoutParams
        if (lp is ViewGroup.MarginLayoutParams) {
            lp.height = a.ytDp(56)
            lp.topMargin = a.ytDp(12)
            btn.layoutParams = lp
        }
    }

    internal fun create(a: Activity, h: YtHit, onDone: () -> Unit, onFail: (String) -> Unit) {
        Fb.withUid({ uid ->
            val abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val code = (1..6).map { abc.random() }.joinToString("")
            val room = Fb.room(code)
            room.child("meta").get().addOnSuccessListener { old ->
                if (old.exists()) {
                    create(a, h, onDone, onFail)
                } else {
                    val data = hashMapOf<String, Any>(
                        "meta" to hashMapOf<String, Any>(
                            "mode" to "yt", "ytId" to h.id, "videoHash" to "yt",
                            "videoName" to h.title.take(250), "durationMs" to 0L,
                            "createdBy" to uid, "createdAt" to ServerValue.TIMESTAMP
                        ),
                        "state" to hashMapOf<String, Any>(
                            "positionMs" to 0L, "isPlaying" to false,
                            "updatedAt" to ServerValue.TIMESTAMP, "updatedBy" to uid
                        )
                    )
                    room.updateChildren(data).addOnSuccessListener {
                        Fb.userRooms(uid).child(code).setValue(
                            hashMapOf<String, Any>(
                                "videoName" to h.title.take(250), "durationMs" to 0L,
                                "createdBy" to uid, "ts" to ServerValue.TIMESTAMP
                            )
                        )
                        open(a, code, h.id, h.title)
                        onDone()
                    }.addOnFailureListener { onFail("Комната не создана: проверь правила Firebase") }
                }
            }.addOnFailureListener { onFail("Нет связи с базой") }
        }, { _ -> onFail("Нужно войти в аккаунт") })
    }

    fun open(a: Activity, code: String, videoId: String, title: String = "") {
        if (!Regex("[A-Za-z0-9_-]{11}").matches(videoId)) return
        a.startActivity(
            Intent(a, YouTubeActivity::class.java)
                .putExtra("room", code).putExtra("video", videoId).putExtra("title", title)
        )
    }
}

class YouTubeSearchActivity : AppCompatActivity() {
    private lateinit var input: EditText
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var status: TextView
    private lateinit var spinner: ProgressBar
    private lateinit var keyPanel: LinearLayout
    private lateinit var keyInput: EditText
    private lateinit var keyError: TextView
    private lateinit var keyCancel: TextView
    private var token = 0
    private var busy = false

    private fun styleInput(e: EditText, hint: String) {
        e.hint = hint
        e.setHintTextColor(YT_SUB)
        e.setTextColor(ContextCompat.getColor(this, R.color.nm_text))
        e.textSize = 16f
        e.setSingleLine()
        e.inputType = InputType.TYPE_CLASS_TEXT
        e.setPadding(ytDp(16), ytDp(13), ytDp(16), ytDp(13))
        e.background = ytRound(YT_CARD, 14, YT_LINE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = ContextCompat.getColor(this, R.color.nm_text)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(YT_BG)
        root.fitsSystemWindows = true

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(ytDp(4), ytDp(8), ytDp(8), ytDp(8))
        val back = TextView(this)
        back.text = "←"
        back.textSize = 24f
        back.setTextColor(text)
        back.contentDescription = "Назад"
        back.gravity = Gravity.CENTER
        back.setOnClickListener { finish() }
        head.addView(back, LinearLayout.LayoutParams(ytDp(48), ytDp(48)))
        input = EditText(this)
        styleInput(input, "Поиск на YouTube")
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        input.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER)) {
                runSearch()
                true
            } else false
        }
        head.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val keyBtn = TextView(this)
        keyBtn.text = "Ключ"
        keyBtn.textSize = 14f
        keyBtn.setTextColor(YT_SUB)
        keyBtn.gravity = Gravity.CENTER
        keyBtn.setPadding(ytDp(12), 0, ytDp(8), 0)
        keyBtn.setOnClickListener { showKeyPanel("") }
        head.addView(keyBtn, LinearLayout.LayoutParams(-2, ytDp(48)))
        root.addView(head)

        val body = FrameLayout(this)
        scroll = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(0, ytDp(4), 0, ytDp(24))
        scroll.addView(list, FrameLayout.LayoutParams(-1, -2))
        body.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        status = TextView(this)
        status.textSize = 15f
        status.setTextColor(YT_SUB)
        status.gravity = Gravity.CENTER
        status.setPadding(ytDp(32), ytDp(32), ytDp(32), ytDp(32))
        body.addView(status, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))

        spinner = ProgressBar(this)
        spinner.isIndeterminate = true
        spinner.indeterminateTintList = ColorStateList.valueOf(YT_ACCENT)
        body.addView(spinner, FrameLayout.LayoutParams(ytDp(36), ytDp(36), Gravity.CENTER))

        keyPanel = LinearLayout(this)
        keyPanel.orientation = LinearLayout.VERTICAL
        keyPanel.setPadding(ytDp(20), ytDp(20), ytDp(20), ytDp(12))
        keyPanel.background = ytRound(YT_CARD, 20, YT_LINE)
        val kt = TextView(this)
        kt.text = "Ключ YouTube Data API"
        kt.textSize = 18f
        kt.typeface = Typeface.DEFAULT_BOLD
        kt.setTextColor(text)
        keyPanel.addView(kt)
        val kd = TextView(this)
        kd.text = "Вставь ключ один раз. Он хранится только на этом устройстве."
        kd.textSize = 14f
        kd.setTextColor(YT_SUB)
        kd.setPadding(0, ytDp(6), 0, ytDp(14))
        keyPanel.addView(kd)
        keyError = TextView(this)
        keyError.textSize = 14f
        keyError.setTextColor(YT_ERR)
        keyError.setPadding(0, 0, 0, ytDp(10))
        keyPanel.addView(keyError)
        keyInput = EditText(this)
        styleInput(keyInput, "AIza…")
        keyPanel.addView(keyInput, LinearLayout.LayoutParams(-1, -2))
        val kb = LinearLayout(this)
        kb.orientation = LinearLayout.HORIZONTAL
        kb.gravity = Gravity.END
        kb.setPadding(0, ytDp(14), 0, 0)
        keyCancel = ytPill("Отмена", false) { onKeyCancel() }
        kb.addView(keyCancel)
        kb.addView(ytPill("Сохранить", true) { onKeySave() })
        keyPanel.addView(kb)
        val kl = FrameLayout.LayoutParams(-1, -2, Gravity.CENTER)
        kl.setMargins(ytDp(20), 0, ytDp(20), 0)
        body.addView(keyPanel, kl)

        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        if (YouTube.key(this).isEmpty()) {
            showKeyPanel("")
        } else {
            message("Введи название видео и нажми поиск.\nПодойдёт любое видео, которое можно встроить.")
            focus(input)
        }
    }

    private fun only(v: View?) {
        for (x in listOf<View>(scroll, status, spinner, keyPanel)) x.visibility = if (x === v) View.VISIBLE else View.GONE
    }

    private fun message(t: String) {
        status.text = t
        only(status)
    }

    private fun focus(v: View) {
        v.post {
            v.requestFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, 0)
        }
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun showKeyPanel(error: String) {
        hideKeyboard()
        keyError.text = error
        keyError.visibility = if (error.isEmpty()) View.GONE else View.VISIBLE
        keyInput.setText("")
        keyCancel.visibility = if (YouTube.key(this).isEmpty()) View.GONE else View.VISIBLE
        only(keyPanel)
        focus(keyInput)
    }

    private fun onKeyCancel() {
        keyInput.clearFocus()
        if (list.childCount > 0) only(scroll) else message("Введи название видео и нажми поиск.")
    }

    private fun onKeySave() {
        val k = keyInput.text.toString().filter { !it.isWhitespace() }
        if (k.length < 20) {
            keyError.text = "Похоже, ключ вставлен не целиком"
            keyError.visibility = View.VISIBLE
            return
        }
        YouTube.saveKey(this, k)
        if (input.text.toString().trim().isNotEmpty()) {
            runSearch()
        } else {
            message("Ключ сохранён. Введи название видео.")
            focus(input)
        }
    }

    private fun runSearch() {
        val q = input.text.toString().trim()
        if (q.isEmpty()) return
        hideKeyboard()
        val key = YouTube.key(this)
        if (key.isEmpty()) {
            showKeyPanel("")
            return
        }
        token++
        val my = token
        only(spinner)
        Thread {
            val out = try {
                ytSearch(this, key, q)
            } catch (e: Exception) {
                YtSearch(error = "Нет связи с YouTube")
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || my != token) return@runOnUiThread
                render(out, q)
            }
        }.start()
    }

    private fun render(out: YtSearch, q: String) {
        if (out.error != null) {
            if (out.keyProblem) showKeyPanel(out.error) else message(out.error)
            return
        }
        if (out.hits.isEmpty()) {
            message("По запросу «$q» ничего не найдено.\nПопробуй другие слова.")
            return
        }
        list.removeAllViews()
        for (h in out.hits) list.addView(row(h))
        scroll.scrollTo(0, 0)
        only(scroll)
    }

    private fun row(h: YtHit): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.setPadding(ytDp(16), ytDp(10), ytDp(16), ytDp(10))
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        r.setBackgroundResource(tv.resourceId)
        val box = FrameLayout(this)
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setBackgroundColor(YT_CARD)
        iv.clipToOutline = true
        val rad = ytDp(10).toFloat()
        iv.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, rad)
            }
        }
        box.addView(iv, FrameLayout.LayoutParams(-1, -1))
        if (h.duration.isNotEmpty()) {
            val d = TextView(this)
            d.text = h.duration
            d.textSize = 12f
            d.typeface = Typeface.DEFAULT_BOLD
            d.setTextColor(0xFFFFFFFF.toInt())
            d.setPadding(ytDp(6), ytDp(2), ytDp(6), ytDp(2))
            d.background = ytRound(0xCC000000.toInt(), 6)
            val dl = FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM)
            dl.setMargins(0, 0, ytDp(6), ytDp(6))
            box.addView(d, dl)
        }
        ytLoadThumb(h.thumb, iv)
        r.addView(box, LinearLayout.LayoutParams(ytDp(148), ytDp(83)))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(this)
        t.text = h.title
        t.textSize = 15f
        t.typeface = Typeface.DEFAULT_BOLD
        t.maxLines = 2
        t.ellipsize = TextUtils.TruncateAt.END
        t.setTextColor(ContextCompat.getColor(this, R.color.nm_text))
        col.addView(t)
        val c = TextView(this)
        c.text = h.channel
        c.textSize = 13f
        c.maxLines = 1
        c.ellipsize = TextUtils.TruncateAt.END
        c.setTextColor(YT_SUB)
        c.setPadding(0, ytDp(4), 0, 0)
        col.addView(c)
        val cl = LinearLayout.LayoutParams(0, ytDp(83), 1f)
        cl.leftMargin = ytDp(12)
        r.addView(col, cl)
        r.setOnClickListener { choose(h) }
        return r
    }

    private fun choose(h: YtHit) {
        if (busy) return
        busy = true
        only(spinner)
        YouTube.create(this, h, { finish() }, { err ->
            busy = false
            if (!isFinishing && !isDestroyed) {
                only(scroll)
                say(err)
            }
        })
    }

    override fun onDestroy() {
        token++
        super.onDestroy()
    }
}

class YouTubeActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var top: View
    private lateinit var info: View
    private lateinit var titleView: TextView
    private lateinit var membersView: TextView
    private var code = ""
    private var uid = ""
    private var ready = false
    private var offset = 0L
    private var last: DataSnapshot? = null

    private val offsetRef = Fb.db.getReference(".info/serverTimeOffset")
    private val offsetListener = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) {
            offset = (s.value as? Number)?.toLong() ?: 0L
        }
        override fun onCancelled(e: DatabaseError) {}
    }
    private val stateListener = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) {
            val first = last == null
            last = s
            if (first || s.child("updatedBy").value != uid) apply()
        }
        override fun onCancelled(e: DatabaseError) {
            say("Нет доступа к комнате")
        }
    }
    private val membersListener = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) {
            val n = s.childrenCount
            membersView.text = if (n <= 1L) "Пока ты один в комнате" else "Сейчас в комнате: $n"
        }
        override fun onCancelled(e: DatabaseError) {}
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        code = intent.getStringExtra("room") ?: ""
        val video = intent.getStringExtra("video") ?: ""
        if (!Fb.isValidCode(code)) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val text = ContextCompat.getColor(this, R.color.nm_text)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setBackgroundColor(YT_BG)
        box.fitsSystemWindows = true

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(ytDp(4), ytDp(4), ytDp(16), ytDp(4))
        val back = TextView(this)
        back.text = "←"
        back.textSize = 24f
        back.setTextColor(text)
        back.contentDescription = "Назад"
        back.gravity = Gravity.CENTER
        back.setOnClickListener { finish() }
        bar.addView(back, LinearLayout.LayoutParams(ytDp(48), ytDp(48)))
        val bt = TextView(this)
        bt.text = "Комната YouTube"
        bt.textSize = 17f
        bt.typeface = Typeface.DEFAULT_BOLD
        bt.setTextColor(text)
        bar.addView(bt)
        top = bar
        box.addView(bar)

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.setBackgroundColor(0xFF000000.toInt())
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(this, "App")
        box.addView(web, LinearLayout.LayoutParams(-1, ytDp(220)))

        val inf = LinearLayout(this)
        inf.orientation = LinearLayout.VERTICAL
        inf.setPadding(ytDp(20), ytDp(20), ytDp(20), ytDp(20))
        titleView = TextView(this)
        titleView.text = intent.getStringExtra("title") ?: ""
        titleView.textSize = 18f
        titleView.typeface = Typeface.DEFAULT_BOLD
        titleView.maxLines = 3
        titleView.ellipsize = TextUtils.TruncateAt.END
        titleView.setTextColor(text)
        inf.addView(titleView)
        membersView = TextView(this)
        membersView.textSize = 14f
        membersView.setTextColor(YT_SUB)
        membersView.setPadding(0, ytDp(6), 0, ytDp(20))
        inf.addView(membersView)

        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(ytDp(20), ytDp(16), ytDp(20), ytDp(16))
        card.background = ytRound(YT_CARD, 20, YT_LINE)
        val lab = TextView(this)
        lab.text = "Код комнаты · нажми, чтобы скопировать"
        lab.textSize = 13f
        lab.setTextColor(YT_SUB)
        card.addView(lab)
        val cv = TextView(this)
        cv.text = code
        cv.textSize = 30f
        cv.typeface = Typeface.DEFAULT_BOLD
        cv.letterSpacing = 0.2f
        cv.setTextColor(text)
        cv.setPadding(0, ytDp(4), 0, ytDp(4))
        card.addView(cv)
        card.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Nearly", code))
            say("Код скопирован")
        }
        inf.addView(card)
        val share = ytPill("Поделиться кодом", true) {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Заходи в мою комнату в Nearly: $code")
            startActivity(Intent.createChooser(i, null))
        }
        val sl = LinearLayout.LayoutParams(-1, -2)
        sl.topMargin = ytDp(14)
        inf.addView(share, sl)
        info = inf
        box.addView(inf)
        setContentView(box)
        layoutPlayer()

        if (titleView.text.isEmpty()) {
            Fb.room(code).child("meta").child("videoName").get().addOnSuccessListener {
                titleView.text = (it.value as? String) ?: ""
            }
        }

        val html = """<html><body style="margin:0;background:#000"><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script><script>
var p,mute=Date.now()+4000,lt=0,lw=Date.now();
function send(play){if(Date.now()>mute)App.changed(p.getCurrentTime(),play);}
function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$video',
playerVars:{playsinline:1,fs:0,rel:0},events:{onReady:function(){App.ready();setInterval(tick,500);},
onError:function(e){App.fail(e.data);},
onStateChange:function(e){if(e.data==1)send(true);if(e.data==2)send(false);}}});}
function tick(){var t=p.getCurrentTime(),w=Date.now(),s=p.getPlayerState();
var exp=lt+(s==1?(w-lw)/1000:0);if(Math.abs(t-exp)>2&&(s==1||s==2))send(s==1);lt=t;lw=w;}
function sync(t,play){mute=Date.now()+1500;if(Math.abs(p.getCurrentTime()-t)>1.5)p.seekTo(t,true);
if(play)p.playVideo();else if(p.getPlayerState()==1||p.getPlayerState()==3||t>0)p.pauseVideo();lt=t;lw=Date.now();}
</script></body></html>"""
        web.loadDataWithBaseURL("https://nearly-app.web.app", html, "text/html", "utf-8", null)
        Fb.withUid({ id ->
            if (!isDestroyed) {
                uid = id
                val me = Fb.room(code).child("members").child(id)
                me.setValue(ServerValue.TIMESTAMP)
                me.onDisconnect().removeValue()
                offsetRef.addValueEventListener(offsetListener)
                Fb.room(code).child("state").addValueEventListener(stateListener)
                Fb.room(code).child("members").addValueEventListener(membersListener)
            }
        }, { _ -> say("Нужно войти в аккаунт") })
    }

    private fun layoutPlayer() {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        top.visibility = if (land) View.GONE else View.VISIBLE
        info.visibility = if (land) View.GONE else View.VISIBLE
        web.layoutParams = if (land) LinearLayout.LayoutParams(-1, 0, 1f)
        else LinearLayout.LayoutParams(-1, resources.displayMetrics.widthPixels * 9 / 16)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::web.isInitialized) layoutPlayer()
    }

    private fun apply() {
        val s = last ?: return
        if (!ready) return
        val play = s.child("isPlaying").value == true
        var pos = (s.child("positionMs").value as? Number)?.toLong() ?: 0L
        val at = (s.child("updatedAt").value as? Number)?.toLong() ?: 0L
        if (play && at > 0L) pos += (System.currentTimeMillis() + offset - at).coerceAtLeast(0L)
        web.evaluateJavascript("sync(${pos / 1000.0},$play)", null)
    }

    @JavascriptInterface
    fun ready() = runOnUiThread {
        ready = true
        apply()
    }

    @JavascriptInterface
    fun fail(c: Int) = runOnUiThread {
        say(if (c == 101 || c == 150 || c == 153) "Автор запретил показ этого видео вне YouTube. Выбери другое" else "Видео не воспроизводится (ошибка $c)")
    }

    @JavascriptInterface
    fun changed(seconds: Double, play: Boolean) = runOnUiThread {
        if (uid.isNotEmpty() && last != null) {
            Fb.room(code).child("state").setValue(
                hashMapOf<String, Any>(
                    "positionMs" to (seconds * 1000).toLong(), "isPlaying" to play,
                    "updatedAt" to ServerValue.TIMESTAMP, "updatedBy" to uid
                )
            )
        }
    }

    override fun onStop() {
        if (ready) web.evaluateJavascript("mute=Infinity;p.pauseVideo()", null)
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        if (::web.isInitialized) apply()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            offsetRef.removeEventListener(offsetListener)
            Fb.room(code).child("state").removeEventListener(stateListener)
            Fb.room(code).child("members").removeEventListener(membersListener)
            if (isFinishing && uid.isNotEmpty()) Fb.room(code).child("members").child(uid).removeValue()
            web.destroy()
        }
        super.onDestroy()
    }
}
