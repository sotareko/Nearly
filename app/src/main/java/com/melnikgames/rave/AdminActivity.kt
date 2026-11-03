package com.melnikgames.rave
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import android.text.Editable
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.ServerValue
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
private class MaxScroll(ctx: Context, private val maxH: Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
    }
}
class AdminActivity : BaseActivity() {
    companion object {
        val ADMIN_UID: String = BuildConfig.ADMIN_UID
    }
    private class Acc(
        val uid: String,
        var name: String = "",
        var email: String = "",
        var totalMs: Long = 0L,
        var updatedAt: Long = 0L,
        var streaks: List<StreakStore.Streak> = emptyList(),
        var statKeys: Set<String> = emptySet(),
        var device: String = "",
        var model: String = "",
        var sessDevice: String = "",
        var sessModel: String = "",
        var sessTs: Long = 0L,
        var lastSeen: Long = 0L,
        var partners: Int = 0,
        var pending: List<String> = emptyList()
    )
    private val roomOnline = HashSet<String>()
    private var sessionsOk = true
    private var onlineOk = true
    private var duoOk = true
    private var idxOk = true
    private val accounts = LinkedHashMap<String, Acc>()
    private val profileKeys = HashSet<String>()
    private val blockedDevices = HashSet<String>()
    private lateinit var listBox: LinearLayout
    private lateinit var txtCount: TextView
    private lateinit var txtState: TextView
    private lateinit var loadBox: LinearLayout
    private lateinit var txtStage: TextView
    private lateinit var txtPct: TextView
    private lateinit var barFill: View
    private var skelAnim: ObjectAnimator? = null
    private var query = ""
    private var loadId = 0
    private var loading = false
    private var animateCards = false
    private var refreshIcon: RefreshIcon? = null
    private val exportCancel = java.util.concurrent.atomic.AtomicBoolean(false)
    private var exporting = false
    private var pickedRoom = ""
    private var roomListCancel: java.util.concurrent.atomic.AtomicBoolean? = null
    private val exportPicker = registerForActivityResult(
        ActivityResultContracts.CreateDocument(ChatExporter.MIME)
    ) { uri -> if (uri != null) startExport(uri) }
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val WHITE = 0xFFFFFFFF.toInt()
    private val SOFT = 0xAAFFFFFF.toInt()
    private val RED = 0xFFFF5252.toInt()
    private val FIRE = 0xFFFFB74D.toInt()
    private val PALETTE = intArrayOf(
        0xFF7C4DFF.toInt(), 0xFF00BFA5.toInt(), 0xFFFF6D00.toInt(),
        0xFF2979FF.toInt(), 0xFFE91E63.toInt(), 0xFF43A047.toInt()
    )
    private fun col(res: Int) = ContextCompat.getColor(this, res)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun isBlocked(a: Acc) = a.device.isNotEmpty() && a.device in blockedDevices
    private fun rounded(fill: Int, stroke: Int, r: Int) = GradientDrawable().apply {
        cornerRadius = dp(r).toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }
    private fun glassCircle() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(col(R.color.glass))
        setStroke(dp(1), col(R.color.glass_stroke))
    }
    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)
    private fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(0.95f).scaleY(0.95f).alpha(0.85f).setDuration(110).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180).start()
            }
            false
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AdminFx.prepare(this)
        if (FirebaseAuth.getInstance().currentUser?.uid != ADMIN_UID) {
            finish()
            return
        }
        buildUi()
        load()
    }
    override fun finish() {
        super.finish()
        AdminFx.exit(this)
    }
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        AdminFx.touch(this, ev)
        return super.dispatchTouchEvent(ev)
    }
    override fun onDestroy() {
        exportCancel.set(true)
        roomListCancel?.set(true)
        stopSkeleton()
        super.onDestroy()
    }
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x00000000)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
        }
        header.addView(TextView(this).apply {
            text = "←"
            textSize = 22f
            setTextColor(WHITE)
            gravity = Gravity.CENTER
            background = glassCircle()
            setOnClickListener { finish() }
        }, lp(dp(42), dp(42)).also { it.rightMargin = dp(10) })
        header.addView(TextView(this).apply {
            text = "Аккаунты"
            textSize = 22f
            setTextColor(WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }, lp(0, WRAP).also { it.weight = 1f })
        txtCount = TextView(this).apply {
            textSize = 13f
            setTextColor(col(R.color.purple_light))
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(2), 0, dp(2), 0)
            background = glassCircle()
        }
        header.addView(txtCount, lp(dp(42), dp(42)).also { it.rightMargin = dp(8) })
        header.addView(TextView(this).apply {
            text = "📥"
            textSize = 18f
            gravity = Gravity.CENTER
            background = glassCircle()
            setOnClickListener { askExport() }
        }, lp(dp(42), dp(42)).also { it.rightMargin = dp(8) })
        header.addView(BroomIcon(this).apply { setOnClickListener { sweep(); cleanDead() } },
            lp(dp(42), dp(42)).also { it.rightMargin = dp(8) })
        header.addView(RefreshIcon(this).apply { refreshIcon = this; setOnClickListener { load() } },
            lp(dp(42), dp(42)))
        root.addView(header)
        val search = EditText(this).apply {
            hint = "Поиск: имя, почта, uid"
            setHintTextColor(col(R.color.text_secondary))
            setTextColor(WHITE)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(col(R.color.glass), col(R.color.glass_stroke), 16)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString() ?: ""
                    render()
                }
            })
        }
        root.addView(search, lp(MATCH, WRAP).also {
            it.leftMargin = dp(16); it.rightMargin = dp(16); it.topMargin = dp(4)
        })
        loadBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(col(R.color.glass), col(R.color.glass_stroke), 20)
            visibility = View.GONE
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(col(R.color.purple_light))
        }, lp(dp(28), dp(28)).also { it.rightMargin = dp(12) })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "Загрузка аккаунтов"
            textSize = 15f
            setTextColor(WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        txtStage = TextView(this).apply {
            textSize = 12f
            setTextColor(SOFT)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titles.addView(txtStage)
        top.addView(titles, lp(0, WRAP).also { it.weight = 1f })
        txtPct = TextView(this).apply {
            textSize = 15f
            setTextColor(col(R.color.purple_light))
            setTypeface(typeface, Typeface.BOLD)
        }
        top.addView(txtPct)
        loadBox.addView(top)
        val track = FrameLayout(this).apply { background = rounded(0x22FFFFFF, 0x00000000, 6) }
        barFill = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF7C4DFF.toInt(), col(R.color.purple_light))
            ).apply { cornerRadius = dp(6).toFloat() }
            pivotX = 0f
            scaleX = 0f
        }
        track.addView(barFill, FrameLayout.LayoutParams(MATCH, MATCH))
        loadBox.addView(track, lp(MATCH, dp(8)).also { it.topMargin = dp(12) })
        root.addView(loadBox, lp(MATCH, WRAP).also {
            it.leftMargin = dp(16); it.rightMargin = dp(16); it.topMargin = dp(10)
        })
        txtState = TextView(this).apply {
            textSize = 14f
            setTextColor(SOFT)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(24), dp(16), dp(8))
            visibility = View.GONE
        }
        root.addView(txtState)
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(24))
        }
        root.addView(ScrollView(this).apply { addView(listBox) }, lp(MATCH, 0).also { it.weight = 1f })
        val frame = FrameLayout(this)
        frame.addView(ParticleBackground(this), FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(frame)
        AdminFx.setup(this, frame, root, listBox)
    }
    private fun setProg(p: Int, text: String) {
        txtStage.text = text
        txtPct.text = "$p%"
        barFill.animate().scaleX(p / 100f).setDuration(300).start()
    }
    private fun showSkeleton() {
        listBox.removeAllViews()
        for (i in 0 until 6) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = rounded(col(R.color.glass), col(R.color.glass_stroke), 20)
            }
            c.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x22FFFFFF)
                }
            }, lp(dp(46), dp(46)).also { it.rightMargin = dp(12) })
            val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val widths = intArrayOf(130, 190, 100)
            for ((k, w) in widths.withIndex()) {
                l.addView(View(this).apply { background = rounded(0x22FFFFFF, 0x00000000, 6) },
                    lp(dp(w), dp(if (k == 0) 14 else 10)).also { it.topMargin = if (k == 0) 0 else dp(8) })
            }
            c.addView(l)
            listBox.addView(c, lp(MATCH, WRAP).also { it.bottomMargin = dp(8) })
        }
        skelAnim?.cancel()
        skelAnim = ObjectAnimator.ofFloat(listBox, View.ALPHA, 0.35f, 1f).apply {
            duration = 800
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }
    private fun stopSkeleton() {
        skelAnim?.cancel()
        skelAnim = null
        if (::listBox.isInitialized) listBox.alpha = 1f
    }
    private fun fail(msg: String) {
        loading = false
        refreshIcon?.setSpinning(false)
        stopSkeleton()
        listBox.removeAllViews()
        loadBox.visibility = View.GONE
        txtState.visibility = View.VISIBLE
        txtState.text = msg
    }
    private fun load() {
        val id = ++loadId
        accounts.clear(); profileKeys.clear(); blockedDevices.clear()
        roomOnline.clear(); sessionsOk = true; onlineOk = true; duoOk = true; idxOk = true
        loading = true
        refreshIcon?.setSpinning(true)
        animateCards = false
        txtCount.textSize = 13f
        txtCount.text = "…"
        txtState.visibility = View.GONE
        loadBox.animate().cancel(); loadBox.alpha = 1f
        loadBox.visibility = View.VISIBLE
        showSkeleton()
        setProg(3, "Подключение…")
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) { fail("Нет входа"); return }
        val base = Fb.db.reference.toString()
        user.getIdToken(false)
            .addOnSuccessListener { r ->
                val token = r.token
                if (token == null) { fail("Не удалось получить токен"); return@addOnSuccessListener }
                setProg(8, "Список профилей…")
                Thread {
                    val keys = try { fetchProfileKeys(base, token) } catch (e: Exception) { null }
                    runOnUiThread {
                        if (id != loadId || isDestroyed) return@runOnUiThread
                        if (keys == null) {
                            fail("Не удалось получить список профилей.\nПроверь, что правила базы обновлены (database.rules.json).")
                        } else loadDetails(id, keys)
                    }
                }.start()
            }
            .addOnFailureListener { fail("Не удалось получить токен") }
    }
    private fun fetchProfileKeys(base: String, token: String): List<String>? {
        val url = URL(base.trimEnd('/') + "/profiles.json?shallow=true&auth=" + URLEncoder.encode(token, "UTF-8"))
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        try {
            if (c.responseCode != 200) return null
            val text = c.inputStream.bufferedReader().use { it.readText() }
            if (text.trim() == "null") return emptyList()
            val o = JSONObject(text)
            val out = ArrayList<String>()
            val it = o.keys()
            while (it.hasNext()) out.add(it.next())
            return out
        } finally { c.disconnect() }
    }
    private fun loadDetails(id: Int, keys: List<String>) {
        if (id != loadId || isDestroyed) return
        setProg(15, "Почты…")
        profileKeys.addAll(keys)
        for (k in keys) accounts[k] = Acc(k)
        Fb.db.getReference("emails").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> loadDevices(id) }) { snap ->
                for (c in snap.children) {
                    val k = c.key ?: continue
                    val v = c.getValue(String::class.java) ?: continue
                    accounts.getOrPut(k) { Acc(k) }.email = v
                }
                loadDevices(id)
            }
        )
    }
    private fun loadDevices(id: Int) {
        if (id != loadId || isDestroyed) return
        setProg(28, "Устройства…")
        Fb.db.getReference("accountDevices").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> loadBlocked(id) }) { snap ->
                for (c in snap.children) {
                    val k = c.key ?: continue
                    val acc = accounts.getOrPut(k) { Acc(k) }
                    acc.device = c.str("device")
                    acc.model = c.str("model")
                }
                loadBlocked(id)
            }
        )
    }
    private fun loadBlocked(id: Int) {
        if (id != loadId || isDestroyed) return
        setProg(40, "Блокировки…")
        Fb.db.getReference("blocked").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> loadSessions(id) }) { snap ->
                for (c in snap.children) {
                    val k = c.key ?: continue
                    blockedDevices.add(k)
                }
                loadSessions(id)
            }
        )
    }
    private fun loadSessions(id: Int) {
        if (id != loadId || isDestroyed) return
        setProg(46, "Сессии…")
        Fb.db.getReference("activeSession").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> sessionsOk = false; loadOnline(id) }) { snap ->
                for (c in snap.children) {
                    val k = c.key ?: continue
                    val acc = accounts.getOrPut(k) { Acc(k) }
                    acc.sessDevice = c.str("device")
                    acc.sessModel = c.str("model")
                    acc.sessTs = c.lng("ts")
                }
                loadOnline(id)
            }
        )
    }
    private fun loadOnline(id: Int) {
        if (id != loadId || isDestroyed) return
        setProg(49, "Кто онлайн…")
        Fb.db.getReference("roomOnline").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> onlineOk = false; loadStreaks(id) }) { snap ->
                for (c in snap.children) {
                    val k = c.key ?: continue
                    roomOnline.add(k)
                }
                loadStreaks(id)
            }
        )
    }
    private fun loadStreaks(id: Int) {
        if (id != loadId || isDestroyed) return
        setProg(52, "Огоньки…")
        Fb.db.getReference("duoPairs").addListenerForSingleValueEvent(
            valueListener(onError = { _ -> duoOk = false; loadProfiles(id) }) { pSnap ->
                Fb.db.getReference("duoIdx").addListenerForSingleValueEvent(
                    valueListener(onError = { _ -> idxOk = false; applyDuo(id, pSnap, null) }) { iSnap ->
                        applyDuo(id, pSnap, iSnap)
                    }
                )
            }
        )
    }
    private fun applyDuo(id: Int, pSnap: DataSnapshot, iSnap: DataSnapshot?) {
        if (id != loadId || isDestroyed) return
        val lists = HashMap<String, ArrayList<StreakStore.Streak>>()
        val pairIds = HashSet<String>()
        for (p in pSnap.children) {
            val pid = p.key ?: continue
            pairIds.add(pid)
            var a = p.str("a")
            var b = p.str("b")
            if (a.isEmpty() || b.isEmpty()) {
                val parts = pid.split("_")
                if (parts.size != 2) continue
                a = parts[0]
                b = parts[1]
            }
            val days = p.lng("days").toInt()
            val start = p.lng("start")
            val last = p.lng("last")
            val best = p.lng("best").toInt()
            val total = p.lng("total").toInt()
            for ((owner, friend) in listOf(a to b, b to a)) {
                val nm = iSnap?.child(owner)?.child(friend)?.child("name")
                    ?.getValue(String::class.java) ?: ""
                lists.getOrPut(owner) { ArrayList() }
                    .add(StreakStore.Streak(friend, nm, days, start, last, best, total))
            }
        }
        for ((k, l) in lists) accounts[k]?.streaks = l
        if (iSnap != null) {
            val pend = HashMap<String, ArrayList<String>>()
            for (o in iSnap.children) {
                val owner = o.key ?: continue
                for (f in o.children) {
                    val friend = f.key ?: continue
                    if (StreakStore.pairId(owner, friend) in pairIds) continue
                    val nm = f.str("name")
                    pend.getOrPut(owner) { ArrayList() }.add(if (nm.isEmpty()) friend else nm)
                }
            }
            for ((k, l) in pend) accounts[k]?.pending = l
        }
        loadProfiles(id)
    }
    private fun loadProfiles(id: Int) {
        if (id != loadId || isDestroyed) return
        val uids = accounts.keys.toList()
        if (uids.isEmpty()) { finishLoad(id); return }
        val total = uids.size * 4
        var left = total
        fun tick() {
            if (id != loadId) return
            left--
            val done = total - left
            setProg(55 + 45 * done / total, "Профили: " + (done / 4) + " из " + uids.size)
            if (left <= 0) finishLoad(id)
        }
        for (u in uids) {
            val ref = Fb.db.getReference("profiles").child(u)
            ref.child("name").addListenerForSingleValueEvent(valueListener(onError = { _ -> tick() }) { s ->
                accounts[u]?.name = s.getValue(String::class.java) ?: ""; tick()
            })
            ref.child("totalMs").addListenerForSingleValueEvent(valueListener(onError = { _ -> tick() }) { s ->
                accounts[u]?.totalMs = (s.value as? Number)?.toLong() ?: 0L; tick()
            })
            ref.child("updatedAt").addListenerForSingleValueEvent(valueListener(onError = { _ -> tick() }) { s ->
                accounts[u]?.updatedAt = (s.value as? Number)?.toLong() ?: 0L; tick()
            })
            ref.child("stats").addListenerForSingleValueEvent(valueListener(onError = { _ -> tick() }) { s ->
                accounts[u]?.let { ac ->
                    ac.statKeys = s.children.mapNotNull { it.key }.toSet()
                    ac.lastSeen = s.children.maxOfOrNull { it.lng("last") } ?: 0L
                    ac.partners = s.childrenCount.toInt()
                }
                tick()
            })
        }
    }
    private fun finishLoad(id: Int) {
        if (id != loadId || isDestroyed) return
        setProg(100, "Готово")
        loading = false
        refreshIcon?.setSpinning(false)
        stopSkeleton()
        loadBox.animate().alpha(0f).setStartDelay(250).setDuration(300).withEndAction {
            loadBox.visibility = View.GONE; loadBox.alpha = 1f
        }.start()
        txtState.visibility = if (accounts.isEmpty()) View.VISIBLE else View.GONE
        if (accounts.isEmpty()) txtState.text = "Аккаунтов пока нет"
        resolveStreakNames()
        animateCards = true
        render()
    }
    private fun render() {
        if (loading) return
        listBox.removeAllViews()
        val q = query.trim().lowercase()
        val list = accounts.values.filter {
            q.isEmpty() || it.name.lowercase().contains(q) ||
                    it.email.lowercase().contains(q) || it.uid.lowercase().contains(q)
        }.sortedByDescending { it.totalMs }
        val cnt = if (q.isEmpty()) accounts.size.toString() else "${list.size}/${accounts.size}"
        txtCount.textSize = if (cnt.length > 3) 10f else 13f
        txtCount.text = cnt
        for ((i, a) in list.withIndex()) {
            val v = row(a)
            listBox.addView(v, lp(MATCH, WRAP).also { it.bottomMargin = dp(10) })
            if (animateCards && i < 14) {
                v.alpha = 0f; v.translationY = dp(24).toFloat()
                v.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(380)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
        animateCards = false
    }
    private fun small(text: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun chip(text: String, color: Int): TextView = TextView(this).apply {
        this.text = text; textSize = 11f; setTextColor(color); maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(8), 0, dp(8), 0)
        background = rounded(0x1AFFFFFF, 0x22FFFFFF, 10)
    }
    private fun tChip(text: String, color: Int): TextView = TextView(this).apply {
        this.text = text; textSize = 11f; setTextColor(color); maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(9), 0, dp(9), 0)
        val b = color and 0x00FFFFFF
        background = rounded(b or 0x22000000, b or 0x44000000, 12)
    }
    private fun row(a: Acc): View {
        val t = StreakStore.today()
        val alive = a.streaks.count { it.alive(t) }
        val blocked = isBlocked(a)
        val online = a.uid in roomOnline
        val color = PALETTE[(a.uid.hashCode() and 0x7fffffff) % PALETTE.size]
        val tint = color and 0x00FFFFFF
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(tint or 0x33000000, 0x0DFFFFFF)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), if (blocked) RED else (tint or 0x55000000))
            }
            isClickable = true
            setOnClickListener { showDetail(a) }
            setOnLongClickListener { copy(a.uid); true }
        }
        pressable(card)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val letter = a.name.trim().firstOrNull()?.uppercase() ?: "?"
        val avatarBox = FrameLayout(this)
        avatarBox.addView(TextView(this).apply {
            text = if (blocked) "🚫" else letter
            textSize = 21f
            setTextColor(WHITE); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(color, tint or 0x88000000.toInt())
            ).apply { shape = GradientDrawable.OVAL; setStroke(dp(2), if (blocked) RED else 0x55FFFFFF) }
        }, FrameLayout.LayoutParams(dp(52), dp(52)))
        if (online) {
            avatarBox.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(GREEN)
                    setStroke(dp(2), 0xFF1E1E2E.toInt())
                }
            }, FrameLayout.LayoutParams(dp(15), dp(15), Gravity.BOTTOM or Gravity.END))
        }
        top.addView(avatarBox, lp(dp(52), dp(52)).also { it.rightMargin = dp(12) })
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(small(if (a.name.isEmpty()) "Без имени" else a.name, 17f,
            if (blocked) RED else WHITE, true))
        info.addView(small(if (a.email.isEmpty()) "почта ещё не получена" else a.email, 13f,
            if (a.email.isEmpty()) SOFT else col(R.color.purple_light)))
        info.addView(small(a.uid, 10f, SOFT).apply { typeface = Typeface.MONOSPACE })
        top.addView(info, lp(0, WRAP).also { it.weight = 1f })
        card.addView(top, lp(MATCH, WRAP))
        val maxMs = maxOf(1L, accounts.values.maxOfOrNull { it.totalMs } ?: 1L)
        var w = 100f * a.totalMs / maxMs
        if (w < 3f) w = 3f
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 100f
            background = rounded(0x1AFFFFFF, 0x00000000, 4)
        }
        bar.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color, tint or 0x88000000.toInt())
            ).apply { cornerRadius = dp(4).toFloat() }
        }, lp(0, dp(5)).also { it.weight = w })
        card.addView(bar, lp(MATCH, dp(5)).also { it.topMargin = dp(12) })
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chips.addView(tChip("⏱ " + Util.formatDuration(a.totalMs), WHITE), lp(WRAP, dp(28)))
        chips.addView(tChip(fireText(a, t), if (alive > 0) FIRE else SOFT),
            lp(WRAP, dp(28)).also { it.leftMargin = dp(6) })
        card.addView(chips, lp(MATCH, WRAP).also { it.topMargin = dp(10) })
        val chips2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chips2.addView(tChip(sessionText(a), if (online) GREEN else SOFT), lp(WRAP, dp(28)))
        if (a.sessModel.isNotEmpty()) {
            chips2.addView(tChip("📱 " + a.sessModel, SOFT),
                lp(WRAP, dp(28)).also { it.leftMargin = dp(6) })
        }
        card.addView(chips2, lp(MATCH, WRAP).also { it.topMargin = dp(6) })
        return card
    }
    private fun copy(text: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("uid", text))
            say("Скопировано")
        } catch (e: Exception) {}
    }
    private fun section(box: LinearLayout, title: String) {
        box.addView(TextView(this).apply {
            text = title.uppercase(); textSize = 11f
            setTextColor(col(R.color.purple_light))
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.08f
        }, lp(MATCH, WRAP).also { it.topMargin = dp(18); it.bottomMargin = dp(8); it.leftMargin = dp(4) })
    }
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(4), dp(14), dp(4))
        background = rounded(col(R.color.glass), col(R.color.glass_stroke), 18)
    }
    private fun infoRow(card: LinearLayout, cap: String, v: String, mono: Boolean = false,
                        copyText: String = "") {
        if (card.childCount > 0) {
            card.addView(View(this).apply { setBackgroundColor(0x14FFFFFF) }, lp(MATCH, dp(1)))
        }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        r.addView(TextView(this).apply {
            text = cap
            textSize = 11f; setTextColor(SOFT)
        })
        r.addView(TextView(this).apply {
            text = v; textSize = if (mono) 12f else 14f; setTextColor(WHITE)
            if (mono) setTypeface(Typeface.MONOSPACE) else setTypeface(typeface, Typeface.BOLD)
        }, lp(MATCH, WRAP).also { it.topMargin = dp(2) })
        if (copyText.isNotEmpty()) {
            r.isClickable = true
            r.setOnClickListener { copy(copyText) }
            pressable(r)
        }
        card.addView(r)
    }
    private fun tile(icon: String, value: String, cap: String, accent: Int): LinearLayout {
        val base = accent and 0x00FFFFFF
        val tv = LinearLayout(this)
        tv.orientation = LinearLayout.VERTICAL
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(8), dp(8), dp(8), dp(8))
        tv.background = rounded(base or 0x22000000, base or 0x55000000, 18)
        tv.addView(TextView(this).apply { text = icon; textSize = 20f; gravity = Gravity.CENTER })
        tv.addView(small(value, 15f, WHITE, true).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP).also { it.topMargin = dp(4) })
        tv.addView(small(cap, 11f, SOFT).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        return tv
    }
    private fun dialogButton(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text; textSize = 13f; setTextColor(WHITE)
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(4), 0, dp(4), 0)
        background = rounded(col(R.color.glass), col(R.color.glass_stroke), 14)
        isClickable = true
        setOnClickListener { onClick() }
        pressable(this)
    }
    private fun showDetail(a: Acc) {
        val t = StreakStore.today()
        val color = PALETTE[(a.uid.hashCode() and 0x7fffffff) % PALETTE.size]
        val alive = a.streaks.count { it.alive(t) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(4))
        }
        val heroOnline = a.uid in roomOnline
        val heroTint = color and 0x00FFFFFF
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(22), dp(14), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(heroTint or 0x99000000.toInt(), 0x10FFFFFF)
            ).apply {
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), heroTint or 0x66000000)
            }
        }
        val letter = a.name.trim().firstOrNull()?.uppercase() ?: "?"
        val heroAvatar = FrameLayout(this)
        heroAvatar.addView(TextView(this).apply {
            text = if (isBlocked(a)) "🚫" else letter
            textSize = 32f; setTextColor(WHITE)
            setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(color, heroTint or 0x88000000.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(3), if (isBlocked(a)) RED else 0x66FFFFFF)
            }
        }, FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER))
        if (heroOnline) {
            heroAvatar.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(GREEN)
                    setStroke(dp(3), 0xFF1E1E2E.toInt())
                }
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.BOTTOM or Gravity.END))
        }
        hero.addView(heroAvatar, lp(dp(92), dp(92)))
        hero.addView(small(if (a.name.isEmpty()) "Без имени" else a.name, 21f, WHITE, true)
            .apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP).also { it.topMargin = dp(12) })
        hero.addView(small(if (a.email.isEmpty()) "почта ещё не получена" else a.email, 13f,
            if (a.email.isEmpty()) SOFT else col(R.color.purple_light)).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP).also { it.topMargin = dp(2) })
        val heroBadges = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        heroBadges.addView(tChip(sessionText(a), if (heroOnline) GREEN else SOFT), lp(WRAP, dp(28)))
        heroBadges.addView(tChip("🤝 " + a.partners, WHITE),
            lp(WRAP, dp(28)).also { it.leftMargin = dp(6) })
        if (isBlocked(a)) {
            heroBadges.addView(tChip("🚫 блок", RED),
                lp(WRAP, dp(28)).also { it.leftMargin = dp(6) })
        }
        hero.addView(heroBadges, lp(WRAP, WRAP).also { it.topMargin = dp(12) })
        box.addView(hero, lp(MATCH, WRAP))
        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tiles.addView(tile("⏱", Util.formatDuration(a.totalMs), "вместе просмотрено", 0xFF8B5CF6.toInt()),
            lp(0, dp(92)).also { it.weight = 1f; it.rightMargin = dp(5) })
        tiles.addView(tile("🔥", if (a.streaks.isEmpty()) "нет" else "$alive из ${a.streaks.size}", "огоньков горит", FIRE),
            lp(0, dp(92)).also { it.weight = 1f; it.leftMargin = dp(5) })
        box.addView(tiles, lp(MATCH, WRAP).also { it.topMargin = dp(12) })
        section(box, "Данные")
        val info = card()
        infoRow(info, "UID", a.uid, true, a.uid)
        infoRow(info, "Устройство",
            if (a.device.isEmpty()) "— (появится, когда пользователь откроет обновлённое приложение)"
            else (if (a.model.isEmpty()) "" else a.model + "\n") + a.device,
            false, a.device)
        infoRow(info, "Профиль обновлён",
            if (a.updatedAt > 0L)
                SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(a.updatedAt))
            else "—")
        box.addView(info, lp(MATCH, WRAP))
        addSessionSection(box, a)
        addRoomsSection(box, a)
        addStreakSection(box, a, t)
        section(box, "С кем смотрит")
        val partners = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        partners.addView(small("Загрузка…", 13f, SOFT), lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
        box.addView(partners, lp(MATCH, WRAP))
        Fb.db.getReference("profiles").child(a.uid).child("stats").addListenerForSingleValueEvent(
            valueListener(onError = { _ ->
                partners.removeAllViews()
                partners.addView(small("Нет доступа", 13f, SOFT), lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
            }) { snap ->
                val l = snap.children.map { Pair(it.str("name"), it.lng("ms")) }
                    .sortedByDescending { it.second }.take(10)
                partners.removeAllViews()
                if (l.isEmpty()) {
                    partners.addView(small("Нет данных", 13f, SOFT), lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
                } else {
                    val maxMs = maxOf(1L, l[0].second)
                    for ((i, p) in l.withIndex()) {
                        val r = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            background = rounded(col(R.color.glass), col(R.color.glass_stroke), 16)
                        }
                        val line = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        line.addView(small((i + 1).toString(), 12f, col(R.color.purple_light), true),
                            lp(dp(22), WRAP))
                        line.addView(small(if (p.first.isEmpty()) "Без имени" else p.first, 14f, WHITE, true),
                            lp(0, WRAP).also { it.weight = 1f })
                        line.addView(small(Util.formatDuration(p.second), 12f, SOFT))
                        r.addView(line, lp(MATCH, WRAP))
                        var w = 100f * p.second / maxMs
                        if (w < 4f) w = 4f
                        val bar = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            weightSum = 100f
                            background = rounded(0x1AFFFFFF, 0x00000000, 4)
                        }
                        bar.addView(View(this).apply {
                            background = GradientDrawable(
                                GradientDrawable.Orientation.LEFT_RIGHT,
                                intArrayOf(0xFF7C4DFF.toInt(), col(R.color.purple_light))
                            ).apply { cornerRadius = dp(4).toFloat() }
                        }, lp(0, dp(5)).also { it.weight = w })
                        r.addView(bar, lp(MATCH, dp(5)).also { it.topMargin = dp(8) })
                        partners.addView(r, lp(MATCH, WRAP).also { it.bottomMargin = dp(6) })
                    }
                }
            }
        )
        val maxH = (resources.displayMetrics.heightPixels * 0.66f).toInt()
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(MaxScroll(this, maxH).apply { addView(box) }, lp(MATCH, WRAP))
        lateinit var dlg: AlertDialog
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(8), dp(14), dp(14))
        }
        btns.addView(dialogButton("📋 UID") { copy(a.uid) },
            lp(0, dp(44)).also { it.weight = 1f; it.rightMargin = dp(4) })
        btns.addView(dialogButton("⚙ Действия") { dlg.dismiss(); showActions(a) },
            lp(0, dp(44)).also { it.weight = 1.2f; it.leftMargin = dp(4); it.rightMargin = dp(4) })
        btns.addView(dialogButton("Закрыть") { dlg.dismiss() },
            lp(0, dp(44)).also { it.weight = 1f; it.leftMargin = dp(4) })
        content.addView(btns, lp(MATCH, WRAP))
        dlg = MaterialAlertDialogBuilder(this).setView(content).create()
        dlg.setOnShowListener {
            dlg.window?.decorView?.let { d ->
                d.alpha = 0f; d.scaleX = 0.88f; d.scaleY = 0.88f
                d.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
        dlg.show()
    }
    private val GREEN = 0xFF4CAF50.toInt()
    private fun dateTime(ts: Long): String =
        SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(ts))
    private fun agoText(ts: Long): String {
        if (ts <= 0L) return "—"
        val d = (StreakStore.now() - ts).coerceAtLeast(0L) / 1000L
        return when {
            d < 60L -> "только что"
            d < 3600L -> (d / 60L).toString() + " мин назад"
            d < 86400L -> (d / 3600L).toString() + " ч назад"
            else -> (d / 86400L).toString() + " дн назад"
        }
    }
    private fun fireText(a: Acc, t: Long): String {
        if (!duoOk) return "🔥 ?"
        if (a.streaks.isEmpty()) {
            return if (a.pending.isEmpty()) "🔥 нет" else "⏳ ждут: " + a.pending.size
        }
        val alive = a.streaks.count { it.alive(t) }
        val top = a.streaks.maxOfOrNull { it.current(t) } ?: 0
        return if (alive > 0) {
            "🔥 " + alive + "/" + a.streaks.size + (if (top > 0) " · " + StreakStore.daysLabel(top) else "")
        } else {
            "🕯 погасли (" + a.streaks.size + ")"
        }
    }
    private fun sessionText(a: Acc): String {
        if (a.uid in roomOnline) return "🟢 в комнате"
        val ts = maxOf(a.lastSeen, a.updatedAt)
        return if (ts > 0L) "⚪ " + agoText(ts) else "⚪ нет данных"
    }
    private fun resolveStreakNames() {
        for (a in accounts.values) {
            if (a.streaks.none { it.name.isEmpty() }) continue
            a.streaks = a.streaks.map { s ->
                if (s.name.isNotEmpty()) s else s.copy(name = accounts[s.uid]?.name ?: "")
            }
        }
    }
    private fun addSessionSection(box: LinearLayout, a: Acc) {
        section(box, "Сессия")
        val c = card()
        val online = a.uid in roomOnline
        infoRow(c, "Статус",
            if (!onlineOk) "нет доступа к онлайну (проверь правила roomOnline)"
            else if (online) "🟢 сейчас в комнате" else "⚪ не в комнате")
        if (!sessionsOk) {
            infoRow(c, "Активная сессия", "нет доступа к activeSession (проверь правила базы)")
        } else if (a.sessTs <= 0L && a.sessDevice.isEmpty()) {
            infoRow(c, "Активная сессия",
                "не найдена: вышел из аккаунта или ещё не открывал обновлённое приложение")
        } else {
            infoRow(c, "Вход на устройстве",
                if (a.sessTs > 0L) dateTime(a.sessTs) + " · " + agoText(a.sessTs) else "—")
            infoRow(c, "Устройство сессии",
                (if (a.sessModel.isEmpty()) "" else a.sessModel + "\n") + a.sessDevice,
                false, a.sessDevice)
            if (a.device.isNotEmpty() && a.sessDevice.isNotEmpty() && a.device != a.sessDevice) {
                infoRow(c, "⚠ Привязанное устройство отличается",
                    (if (a.model.isEmpty()) "" else a.model + "\n") + a.device, false, a.device)
            }
        }
        val seen = maxOf(a.lastSeen, a.updatedAt)
        infoRow(c, "Последняя активность",
            if (seen > 0L) dateTime(seen) + " · " + agoText(seen) else "—")
        infoRow(c, "Просмотр вместе",
            "людей: " + a.partners + " · всего " + Util.formatDuration(a.totalMs))
        infoRow(c, "Блокировка", if (isBlocked(a)) "🚫 устройство заблокировано" else "нет")
        box.addView(c, lp(MATCH, WRAP))
    }
    private fun addRoomsSection(box: LinearLayout, a: Acc) {
        section(box, "Комнаты")
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(small("Загрузка…", 13f, SOFT), lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
        box.addView(list, lp(MATCH, WRAP))
        Fb.db.getReference("userRooms").child(a.uid).addListenerForSingleValueEvent(
            valueListener(onError = { _ ->
                list.removeAllViews()
                list.addView(small("Нет доступа к userRooms", 13f, SOFT),
                    lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
            }) { snap ->
                list.removeAllViews()
                val rooms = snap.children.filter { Fb.isValidCode(it.key) }
                    .sortedByDescending { it.lng("ts") }.take(8)
                if (rooms.isEmpty()) {
                    list.addView(small("Нет комнат", 13f, SOFT),
                        lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
                    return@valueListener
                }
                for (rs in rooms) {
                    val code = rs.key ?: continue
                    val r = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        background = rounded(col(R.color.glass), col(R.color.glass_stroke), 16)
                        isClickable = true
                        setOnClickListener { copy(code) }
                    }
                    pressable(r)
                    val vn = rs.str("videoName")
                    val title = small(code + " · " + (if (vn.isEmpty()) "без названия" else vn),
                        13f, WHITE, true)
                    val ts = rs.lng("ts")
                    val sub = small(if (ts > 0L) dateTime(ts) else "", 11f, SOFT)
                    r.addView(title)
                    r.addView(sub)
                    list.addView(r, lp(MATCH, WRAP).also { it.bottomMargin = dp(6) })
                    Fb.room(code).child("presence").child(a.uid).addListenerForSingleValueEvent(
                        valueListener(onError = { _ -> }) { ps ->
                            if (ps.exists()) {
                                title.setTextColor(GREEN)
                                sub.text = "🟢 сейчас внутри"
                                sub.setTextColor(GREEN)
                            }
                        }
                    )
                }
            }
        )
    }
    private fun addStreakSection(box: LinearLayout, a: Acc, t: Long) {
        section(box, "Огоньки (" + a.streaks.size + ")")
        if (!duoOk) {
            box.addView(small("Нет доступа к duoPairs: проверь правила базы", 13f, RED),
                lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
            return
        }
        val sorted = a.streaks.sortedWith(
            compareByDescending<StreakStore.Streak> { it.current(t) }.thenByDescending { it.lastDay }
        )
        if (sorted.isEmpty()) {
            box.addView(small("Нет огоньков", 13f, SOFT), lp(MATCH, WRAP).also { it.leftMargin = dp(4) })
        }
        for (s in sorted) {
            val live = s.alive(t)
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = rounded(col(R.color.glass),
                    if (live) 0x55FFB74D else col(R.color.glass_stroke), 16)
                isClickable = true
                setOnClickListener { copy(s.uid) }
            }
            pressable(r)
            r.addView(TextView(this).apply {
                text = if (live) "🔥" else "🕯"; textSize = 20f; gravity = Gravity.CENTER
            }, lp(dp(32), WRAP))
            val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            mid.addView(small(if (s.name.isEmpty()) s.uid else s.name, 14f, WHITE, true))
            mid.addView(small("рекорд " + s.best + " · всего " + maxOf(s.total, s.best), 11f, SOFT))
            if (s.lastDay <= 0L) {
                mid.addView(small("ещё не зажжён", 11f, SOFT))
            } else {
                mid.addView(small("с " + StreakStore.dateText(s.startDay) +
                        " · последний " + StreakStore.dateText(s.lastDay), 11f, SOFT))
                if (live) {
                    mid.addView(small("погаснет через " +
                            StreakStore.leftText(StreakStore.leftMs(s), false), 11f, FIRE))
                } else {
                    mid.addView(small("погас " +
                            StreakStore.daysLabel((t - s.lastDay).toInt()) + " назад", 11f, SOFT))
                }
            }
            r.addView(mid, lp(0, WRAP).also { it.weight = 1f })
            r.addView(chip(if (live) StreakStore.daysLabel(s.days) else "было " + s.days,
                if (live) FIRE else SOFT), lp(WRAP, dp(28)))
            box.addView(r, lp(MATCH, WRAP).also { it.bottomMargin = dp(6) })
        }
        if (a.pending.isNotEmpty()) {
            box.addView(small("⏳ Ждут принятия: " + a.pending.joinToString(", "), 12f, SOFT)
                .apply { maxLines = 3 },
                lp(MATCH, WRAP).also { it.leftMargin = dp(4); it.topMargin = dp(4) })
        }
    }
    private fun showActions(a: Acc) {
        val blockedNow = isBlocked(a)
        val items = arrayOf(
            "🆔 Изменить ID (uid)",
            if (blockedNow) "✅ Разблокировать устройство" else "🚫 Заблокировать устройство",
            "🔥 Удалить огоньки пользователя",
            "♻️ Сбросить общее время просмотра",
            "🗑️ Удалить аккаунт из базы (с ссылками у других)"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(if (a.name.isEmpty()) "Действия" else a.name)
            .setItems(items) { _, i ->
                when (i) {
                    0 -> editUid(a)
                    1 -> if (blockedNow) {
                        confirm("Разблокировать?",
                            "Устройство пользователя будет разблокировано. Приложение пустит его при ближайшем открытии.") { setBlocked(a, false) }
                    } else {
                        confirm("Заблокировать устройство?",
                            "При каждом запуске на этом устройстве будет показано сообщение о блокировке. Блокировка действует на все аккаунты, которые входят с этого устройства.") { setBlocked(a, true) }
                    }
                    2 -> confirm("Удалить огоньки?",
                        "Все серии этого пользователя будут удалены из базы.") { deleteStreaks(a) }
                    3 -> confirm("Сбросить время?",
                        "Общее время просмотра в базе станет 0. Если на телефоне пользователя оно осталось, оно вернётся при следующем открытии приложения.") { resetTotal(a) }
                    4 -> confirm("Удалить аккаунт из базы?",
                        "Будут удалены профиль, почта и огоньки этого пользователя, а также записи о нём в «С кем смотрит» и в огоньках у других пользователей. Аккаунт Firebase Auth останется (его удаляют в консоли). Если пользователь сам откроет приложение, он появится заново.") { purge(setOf(a.uid)) }
                }
            }
            .setNegativeButton("Назад") { _, _ -> showDetail(a) }
            .show()
    }
    private fun confirm(title: String, msg: String, onYes: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title).setMessage(msg)
            .setPositiveButton("Да") { _, _ -> onYes() }
            .setNegativeButton("Отмена", null).show()
    }
    private fun noRights() = say("Не удалось: проверь правила базы")
    private fun roomStatText(ri: ChatExporter.RoomInfo): String = when {
        ri.messages == -1L -> "💬 …  ·  ❤️ …"
        ri.messages == -2L -> "💬 н/д  ·  ❤️ н/д"
        else -> "💬 " + ri.messages + "  ·  ❤️ " + ri.reactions
    }
    private fun askExport() {
        if (exporting) { say("Экспорт уже идёт"); return }
        roomListCancel?.set(true)
        val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
        roomListCancel = cancel
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(8))
        }
        box.addView(small("Экспорт чата в DOCX", 18f, WHITE, true))
        box.addView(small("Выбери комнату. Счётчики считаются по очереди.", 12f, SOFT),
            lp(MATCH, WRAP).also { it.topMargin = dp(2); it.bottomMargin = dp(10) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(small("Загрузка комнат…", 13f, SOFT))
        box.addView(list, lp(MATCH, WRAP))
        val maxH = (resources.displayMetrics.heightPixels * 0.62f).toInt()
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(MaxScroll(this, maxH).apply { addView(box) }, lp(MATCH, WRAP))
        lateinit var dlg: AlertDialog
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(8), dp(14), dp(14))
        }
        btns.addView(dialogButton("Отмена") { dlg.dismiss() }, lp(MATCH, dp(44)))
        content.addView(btns, lp(MATCH, WRAP))
        dlg = MaterialAlertDialogBuilder(this).setView(content).create()
        dlg.setOnDismissListener { cancel.set(true) }
        val stats = HashMap<String, TextView>()
        ChatExporter.listRoomInfos(cancel,
            { rooms ->
                list.removeAllViews()
                if (rooms.isEmpty()) list.addView(small("Комнат нет", 13f, SOFT))
                for (ri in rooms) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                        background = rounded(col(R.color.glass), col(R.color.glass_stroke), 16)
                        isClickable = true
                        setOnClickListener {
                            dlg.dismiss()
                            pickedRoom = ri.code
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                            try {
                                exportPicker.launch("nearly_chat_" + ri.code + "_" + stamp + ".docx")
                            } catch (e: Exception) {
                                say("Не удалось открыть выбор файла")
                            }
                        }
                    }
                    pressable(row)
                    val head = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    head.addView(small(ri.code, 16f, WHITE, true).apply {
                        setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                    }, lp(WRAP, WRAP).also { it.rightMargin = dp(10) })
                    head.addView(small(if (ri.name.isEmpty()) "без названия" else ri.name, 12f, SOFT)
                        .apply { gravity = Gravity.END }, lp(0, WRAP).also { it.weight = 1f })
                    row.addView(head, lp(MATCH, WRAP))
                    row.addView(small("Создал: " + ri.creator, 12f, SOFT),
                        lp(MATCH, WRAP).also { it.topMargin = dp(3) })
                    val st = small(roomStatText(ri), 13f, col(R.color.purple_light), true)
                    stats[ri.code] = st
                    row.addView(st, lp(MATCH, WRAP).also { it.topMargin = dp(4) })
                    list.addView(row, lp(MATCH, WRAP).also { it.bottomMargin = dp(8) })
                }
            },
            { ri -> stats[ri.code]?.text = roomStatText(ri) },
            { msg ->
                list.removeAllViews()
                list.addView(small("Не удалось загрузить комнаты: $msg", 13f, RED).apply { maxLines = 5 })
            })
        dlg.show()
    }
    private fun askExportAll() {
        if (exporting) { say("Экспорт уже идёт"); return }
        if (loading) { say("Дождись окончания загрузки списка"); return }
        confirm("Экспорт всех чатов в DOCX",
            "Будут выгружены сообщения всех комнат: аватарки, имена, время, текст, стикеры, фото, реакции и цитаты. " +
                    "Системных сообщений («вошёл/вышел») в базе нет, поэтому в файл они не попадут. " +
                    "Это может занять несколько минут и потратить трафик.") {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            try {
                exportPicker.launch("nearly_chats_$stamp.docx")
            } catch (e: Exception) {
                say("Не удалось открыть выбор файла")
            }
        }
    }
    private fun startExport(uri: Uri) {
        if (exporting || pickedRoom.isEmpty()) return
        if (FirebaseAuth.getInstance().currentUser?.uid != ADMIN_UID) return
        exporting = true
        exportCancel.set(false)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        loadBox.animate().cancel()
        loadBox.alpha = 1f
        loadBox.visibility = View.VISIBLE
        setProg(1, "Экспорт чатов…")
        ChatExporter.export(applicationContext, uri, pickedRoom, exportCancel,
            { p, t -> if (!isDestroyed) setProg(p, "Экспорт: $t") },
            { ok, msg ->
                exporting = false
                if (!isDestroyed) {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (ok) setProg(100, "Готово")
                    loadBox.animate().alpha(0f).setStartDelay(if (ok) 900L else 0L).setDuration(300)
                        .withEndAction { loadBox.visibility = View.GONE; loadBox.alpha = 1f }.start()
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            })
    }
    private fun inputDialog(title: String, note: String, hint: String, start: String, maxLen: Int,
                            onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(start); setSelection(start.length); setSingleLine(true); this.hint = hint
            setTextColor(WHITE); setHintTextColor(SOFT)
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(maxLen))
        }
        val frame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
        }
        if (note.isNotEmpty()) {
            frame.addView(TextView(this).apply {
                text = note; textSize = 12f; setTextColor(SOFT); setLineSpacing(0f, 1.15f)
            }, lp(MATCH, WRAP).also { it.bottomMargin = dp(8) })
        }
        frame.addView(input)
        MaterialAlertDialogBuilder(this)
            .setTitle(title).setView(frame)
            .setPositiveButton("Сохранить") { _, _ -> onOk(input.text.toString()) }
            .setNegativeButton("Отмена", null).show()
    }
    private fun editUid(a: Acc) {
        if (a.uid == ADMIN_UID) { say("ID админа менять нельзя"); return }
        if (a.streaks.isNotEmpty()) { say("Сначала удали огоньки пользователя"); return }
        inputDialog("Изменить ID (uid)",
            "Допустимы латинские буквы, цифры, _ и -, от 6 до 128 символов. Все записи пользователя в базе будут перенесены на новый ID.",
            "Новый ID", a.uid, 128) { v ->
            val n = v.trim()
            when {
                n == a.uid -> say("ID не изменился")
                !Regex("[A-Za-z0-9_-]{6,128}").matches(n) -> say("Недопустимый ID")
                n in accounts || n == ADMIN_UID -> say("Такой ID уже занят")
                else -> confirm("Перенести на новый ID?",
                    "Профиль, почта, устройство, огоньки и ссылки у других будут переписаны с\n" + a.uid +
                            "\nна\n" + n +
                            "\n\nВход Firebase Auth и данные на телефоне пользователя останутся со старым ID, поэтому при следующем открытии приложения он может появиться в базе заново.") { changeUid(a, n) }
            }
        }
    }
    private fun changeUid(a: Acc, newUid: String) {
        val old = a.uid
        val moves = ArrayList<Pair<String, String>>()
        moves.add("profiles/$old" to "profiles/$newUid")
        moves.add("emails/$old" to "emails/$newUid")
        moves.add("accountDevices/$old" to "accountDevices/$newUid")
        for (o in accounts.values) {
            if (o.uid == old) continue
            if (old in o.statKeys) moves.add("profiles/${o.uid}/stats/$old" to "profiles/${o.uid}/stats/$newUid")
        }
        val upd = HashMap<String, Any?>()
        if (a.device.isNotEmpty() && a.device in blockedDevices) upd["blocked/${a.device}/uid"] = newUid
        var left = moves.size
        var failed = false
        say("Перенос…")
        fun finish() {
            left--
            if (left > 0) return
            if (failed) { noRights(); return }
            Fb.db.reference.updateChildren(upd)
                .addOnSuccessListener { say("ID изменён"); load() }
                .addOnFailureListener { noRights() }
        }
        for ((from, to) in moves) {
            Fb.db.reference.child(from).addListenerForSingleValueEvent(valueListener(onError = { _ ->
                failed = true; finish()
            }) { s ->
                if (s.exists()) { upd[from] = null; upd[to] = s.value }
                finish()
            })
        }
    }
    private fun setBlocked(a: Acc, block: Boolean) {
        if (a.uid == ADMIN_UID) { say("Нельзя блокировать свой аккаунт"); return }
        if (a.device.isEmpty()) { say("Устройство неизвестно: пользователь должен открыть обновлённое приложение"); return }
        if (block && a.device == accounts[ADMIN_UID]?.device) { say("Это твоё устройство, блокировка отменена"); return }
        val ref = Fb.db.getReference("blocked").child(a.device)
        if (block) {
            val m = HashMap<String, Any>()
            m["ts"] = ServerValue.TIMESTAMP; m["uid"] = a.uid; m["name"] = a.name.take(60)
            ref.setValue(m)
                .addOnSuccessListener { blockedDevices.add(a.device); render(); say("Устройство заблокировано") }
                .addOnFailureListener { noRights() }
        } else {
            ref.removeValue()
                .addOnSuccessListener { blockedDevices.remove(a.device); render(); say("Устройство разблокировано") }
                .addOnFailureListener { noRights() }
        }
    }
    private fun deleteStreaks(a: Acc) {
        val upd = HashMap<String, Any?>()
        for (s in a.streaks) {
            upd["duoPairs/${StreakStore.pairId(a.uid, s.uid)}"] = null
            upd["duoIdx/${a.uid}/${s.uid}"] = null
            upd["duoIdx/${s.uid}/${a.uid}"] = null
            upd["duoReq/${a.uid}/${s.uid}"] = null
            upd["duoReq/${s.uid}/${a.uid}"] = null
        }
        if (upd.isEmpty()) { say("Огоньков нет"); return }
        Fb.db.reference.updateChildren(upd)
            .addOnSuccessListener { say("Огоньки удалены"); load() }
            .addOnFailureListener { noRights() }
    }
    private fun resetTotal(a: Acc) {
        Fb.db.getReference("profiles").child(a.uid).child("totalMs").setValue(0L)
            .addOnSuccessListener { a.totalMs = 0L; render(); say("Время сброшено") }
            .addOnFailureListener { noRights() }
    }
    private fun findDead(): Set<String> {
        val refs = HashSet<String>()
        for (a in accounts.values) {
            refs.addAll(a.statKeys)
            for (s in a.streaks) refs.add(s.uid)
        }
        refs.removeAll(profileKeys)
        return refs
    }
    private fun cleanDead() {
        val dead = findDead()
        if (dead.isEmpty()) { say("Ссылок на удалённые аккаунты нет"); return }
        val shown = dead.take(5).joinToString("\n") { it }
        confirm("Очистить ссылки?",
            "Найдено удалённых аккаунтов, на которые ещё ссылаются другие: " + dead.size +
                    ".\n\n" + shown + (if (dead.size > 5) "\n…" else "") +
                    "\n\nИх записи будут убраны из «С кем смотрит» и огоньков у всех, а на телефонах пользователей они исчезнут (и их время вычтется из «Вместе просмотрено») при следующем открытии приложения.") { purge(dead) }
    }
    private fun purge(dead: Set<String>) {
        val upd = HashMap<String, Any?>()
        for (d in dead) {
            upd["profiles/$d"] = null
            upd["emails/$d"] = null
            upd["accountDevices/$d"] = null
            upd["deleted/$d"] = true
        }
        for (a in accounts.values) {
            if (a.uid in dead) continue
            for (d in dead) {
                if (d in a.statKeys) upd["profiles/${a.uid}/stats/$d"] = null
                if (a.streaks.any { it.uid == d }) {
                    upd["duoPairs/${StreakStore.pairId(a.uid, d)}"] = null
                    upd["duoIdx/${a.uid}/$d"] = null
                    upd["duoIdx/$d/${a.uid}"] = null
                    upd["duoReq/${a.uid}/$d"] = null
                    upd["duoReq/$d/${a.uid}"] = null
                }
            }
        }
        Fb.db.reference.updateChildren(upd)
            .addOnSuccessListener { say("Готово"); load() }
            .addOnFailureListener { noRights() }
    }
}
