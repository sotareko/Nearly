package com.melnikgames.rave

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Html
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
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

private fun Context.say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

object YouTube {
    private fun prefs(a: Activity) = a.getSharedPreferences("youtube", Context.MODE_PRIVATE)

    fun addButton(a: Activity, anchor: View) {
        val parent = anchor.parent as? ViewGroup ?: return
        val btn = Button(a)
        btn.text = "Найти на YouTube"
        btn.isAllCaps = false
        btn.setOnClickListener {
            val key = prefs(a).getString("key", "") ?: ""
            if (key.isEmpty()) {
                ask(a, "Ключ YouTube Data API") {
                    prefs(a).edit().putString("key", it).apply()
                    ask(a, "Поиск на YouTube") { q -> search(a, it, q) }
                }
            } else {
                ask(a, "Поиск на YouTube") { q -> search(a, key, q) }
            }
        }
        parent.addView(btn, parent.indexOfChild(anchor) + 1)
    }

    private fun ask(a: Activity, title: String, done: (String) -> Unit) {
        val et = EditText(a)
        et.setSingleLine()
        et.setTextColor(ContextCompat.getColor(a, R.color.nm_text))
        NearlyDialog.show(
            a, title, null, et,
            listOf(
                NearlyDialog.Action("Отмена"),
                NearlyDialog.Action("Дальше") {
                    val v = et.text.toString().trim()
                    if (v.isNotEmpty()) et.post { done(v) }
                }
            )
        )
    }

    private fun search(a: Activity, key: String, q: String) {
        a.say("Ищу…")
        Thread {
            var code = 0
            val found = ArrayList<Pair<String, String>>()
            try {
                val url = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video" +
                    "&videoEmbeddable=true&maxResults=8&q=" + URLEncoder.encode(q, "UTF-8") +
                    "&key=" + URLEncoder.encode(key, "UTF-8")
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 10000
                c.readTimeout = 10000
                code = c.responseCode
                if (code == 200) {
                    val items = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONArray("items")
                    for (i in 0 until items.length()) {
                        val o = items.getJSONObject(i)
                        val title = Html.fromHtml(o.getJSONObject("snippet").getString("title")).toString()
                        found.add(Pair(o.getJSONObject("id").getString("videoId"), title))
                    }
                }
                c.disconnect()
            } catch (e: Exception) {
            }
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                if (code == 400 || code == 403) {
                    prefs(a).edit().remove("key").apply()
                    a.say("Ключ не подошёл или кончился лимит ($code). Введи ключ ещё раз")
                } else if (found.isEmpty()) {
                    a.say(if (code == 200) "Ничего не найдено" else "Нет связи с YouTube")
                } else {
                    val rows = ArrayList<Pair<String, () -> Unit>>()
                    for ((id, title) in found) rows.add(Pair(title.take(70), { create(a, id, title) }))
                    NearlyDialog.list(a, "Выбери видео", q, rows)
                }
            }
        }.start()
    }

    private fun create(a: Activity, videoId: String, title: String) {
        Fb.withUid({ uid ->
            val abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val code = (1..6).map { abc.random() }.joinToString("")
            val room = Fb.room(code)
            room.child("meta").get().addOnSuccessListener { old ->
                if (old.exists()) {
                    create(a, videoId, title)
                } else {
                    val data = hashMapOf<String, Any>(
                        "meta" to hashMapOf<String, Any>(
                            "mode" to "yt", "ytId" to videoId, "videoHash" to "yt",
                            "videoName" to title.take(250), "durationMs" to 0L,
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
                                "videoName" to title.take(250), "durationMs" to 0L,
                                "createdBy" to uid, "ts" to ServerValue.TIMESTAMP
                            )
                        )
                        open(a, code, videoId)
                    }.addOnFailureListener { a.say("Комната не создана: проверь правила Firebase") }
                }
            }.addOnFailureListener { a.say("Нет связи с базой") }
        }, { _ -> a.say("Нужно войти в аккаунт") })
    }

    fun open(a: Activity, code: String, videoId: String) {
        if (!Regex("[A-Za-z0-9_-]{11}").matches(videoId)) return
        a.startActivity(Intent(a, YouTubeActivity::class.java).putExtra("room", code).putExtra("video", videoId))
    }
}

class YouTubeActivity : AppCompatActivity() {
    private lateinit var web: WebView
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
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setBackgroundColor(0xFF101113.toInt())
        box.fitsSystemWindows = true
        val head = TextView(this)
        head.text = "Комната $code · нажми, чтобы скопировать"
        head.setTextColor(ContextCompat.getColor(this, R.color.nm_text))
        head.setPadding(32, 32, 32, 32)
        head.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Nearly", code))
            say("Код скопирован")
        }
        box.addView(head)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.webChromeClient = android.webkit.WebChromeClient()
        web.addJavascriptInterface(this, "App")
        box.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(box)
        val html = """<html><body style="margin:0;background:#000"><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script><script>
var p,mute=Date.now()+4000,lt=0,lw=Date.now();
function send(play){if(Date.now()>mute)App.changed(p.getCurrentTime(),play);}
function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$video',
playerVars:{playsinline:1,fs:0,rel:0},events:{onReady:function(){App.ready();setInterval(tick,500);},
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
                Fb.room(code).child("members").child(id).setValue(ServerValue.TIMESTAMP)
                offsetRef.addValueEventListener(offsetListener)
                Fb.room(code).child("state").addValueEventListener(stateListener)
            }
        }, { _ -> say("Нужно войти в аккаунт") })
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
            web.destroy()
        }
        super.onDestroy()
    }
}
