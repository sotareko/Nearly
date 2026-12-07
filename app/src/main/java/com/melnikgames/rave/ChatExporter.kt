package com.melnikgames.rave
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
object ChatExporter {
    const val MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private const val MEDIA_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
    private const val PAGE = 40
    private const val MAX_DOWNLOAD = 4 * 1024 * 1024
    private const val NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val NS_WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
    private const val NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val NS_PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture"
    private const val XML_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val COL_LEFT = 2600
    private const val COL_RIGHT = 7038
    private const val EMU_IN = 914400.0
    private const val TBL_OPEN =
        "<w:tbl><w:tblPr><w:tblW w:w=\"9638\" w:type=\"dxa\"/>" +
            "<w:tblBorders><w:bottom w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"DDDDDD\"/>" +
            "<w:insideH w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"DDDDDD\"/></w:tblBorders>" +
            "<w:tblLayout w:type=\"fixed\"/>" +
            "<w:tblCellMar><w:top w:w=\"60\" w:type=\"dxa\"/><w:left w:w=\"80\" w:type=\"dxa\"/>" +
            "<w:bottom w:w=\"60\" w:type=\"dxa\"/><w:right w:w=\"80\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr>" +
            "<w:tblGrid><w:gridCol w:w=\"2600\"/><w:gridCol w:w=\"7038\"/></w:tblGrid>"
    private const val QUOTE_PPR =
        "<w:pBdr><w:left w:val=\"single\" w:sz=\"18\" w:space=\"6\" w:color=\"8B5CF6\"/></w:pBdr>" +
            "<w:spacing w:before=\"0\" w:after=\"60\"/><w:ind w:left=\"120\"/>"
    private const val GAP_PPR = "<w:spacing w:before=\"0\" w:after=\"40\"/>"
    private class Cancelled : RuntimeException()
    private class DbError(m: String) : RuntimeException(m)
    private class Img(val name: String, val rid: String, val w: Int, val h: Int)
    private class Enc(val bytes: ByteArray, val w: Int, val h: Int)
    fun export(
        ctx: Context, uri: Uri, room: String, cancel: AtomicBoolean,
        progress: (Int, String) -> Unit,
        done: (Boolean, String) -> Unit
    ) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread {
            var ok = false
            var msg = ""
            try {
                msg = Session(app, uri, room, cancel) { p, t -> main.post { progress(p, t) } }.execute()
                ok = true
            } catch (e: Cancelled) {
                msg = "Экспорт отменён"
            } catch (e: Exception) {
                msg = "Ошибка экспорта: " + (e.message ?: e.javaClass.simpleName)
            } catch (e: OutOfMemoryError) {
                msg = "Ошибка экспорта: не хватило памяти"
            }
            main.post { done(ok, msg) }
        }.start()
    }
    class RoomInfo(val code: String) {
        @Volatile var name: String = ""
        @Volatile var creator: String = ""
        @Volatile var messages: Long = -1L
        @Volatile var reactions: Long = -1L
    }
    private fun restToken(): String {
        val user = FirebaseAuth.getInstance().currentUser ?: throw IOException("нет входа")
        return try {
            Tasks.await(user.getIdToken(false), 30, TimeUnit.SECONDS).token
        } catch (e: Exception) {
            null
        } ?: throw IOException("не удалось получить токен")
    }
    private fun restUrl(path: String, token: String, extra: String = ""): URL =
        URL(Fb.db.reference.toString().trimEnd('/') + "/" + path + ".json?" + extra +
            "auth=" + URLEncoder.encode(token, "UTF-8"))
    private fun restText(path: String, token: String, extra: String = ""): String? {
        val c = restUrl(path, token, extra).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        try {
            if (c.responseCode != 200) return null
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
    private fun strAt(path: String, token: String): String {
        return try {
            val t = restText(path, token) ?: return ""
            (org.json.JSONTokener(t).nextValue() as? String) ?: ""
        } catch (e: Exception) {
            ""
        }
    }
    private fun sumReactions(r: JsonReader): Long {
        var total = 0L
        r.beginObject()
        while (r.hasNext()) {
            r.nextName()
            when (r.peek()) {
                JsonToken.NUMBER -> {
                    val v = r.nextDouble().toLong()
                    if (v > 0) total += v
                }
                JsonToken.BEGIN_OBJECT -> {
                    var n = 0L
                    r.beginObject()
                    while (r.hasNext()) {
                        r.nextName()
                        if (r.peek() == JsonToken.NUMBER) {
                            n += r.nextDouble().toLong()
                        } else {
                            r.skipValue()
                            n += 1L
                        }
                    }
                    r.endObject()
                    total += n
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return total
    }
    private fun countRoom(code: String, token: String, cancel: AtomicBoolean, info: RoomInfo) {
        val c = restUrl("rooms/$code/messages", token).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 60000
        try {
            if (c.responseCode != 200) {
                info.messages = -2L
                info.reactions = -2L
                return
            }
            var msgs = 0L
            var reacts = 0L
            val r = JsonReader(java.io.InputStreamReader(c.inputStream, Charsets.UTF_8))
            r.use {
                if (r.peek() == JsonToken.NULL) {
                    r.nextNull()
                } else {
                    r.beginObject()
                    while (r.hasNext()) {
                        if (cancel.get()) return
                        r.nextName()
                        if (r.peek() != JsonToken.BEGIN_OBJECT) {
                            r.skipValue()
                            continue
                        }
                        msgs++
                        r.beginObject()
                        while (r.hasNext()) {
                            val k = r.nextName()
                            if (k == "reactions" && r.peek() == JsonToken.BEGIN_OBJECT) reacts += sumReactions(r)
                            else r.skipValue()
                        }
                        r.endObject()
                    }
                    r.endObject()
                }
            }
            info.messages = msgs
            info.reactions = reacts
        } finally {
            c.disconnect()
        }
    }
    fun listRoomInfos(
        cancel: AtomicBoolean,
        onList: (List<RoomInfo>) -> Unit,
        onStat: (RoomInfo) -> Unit,
        onFail: (String) -> Unit
    ) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            try {
                val token = restToken()
                val shallow = restText("rooms", token, "shallow=true&")
                    ?: throw IOException("нет доступа к списку комнат, проверь правила базы")
                val codes = ArrayList<String>()
                if (shallow.trim() != "null") {
                    val o = JSONObject(shallow)
                    val ks = o.keys()
                    while (ks.hasNext()) {
                        val k = ks.next()
                        if (Fb.isValidCode(k)) codes.add(k)
                    }
                }
                codes.sort()
                val names = HashMap<String, String>()
                val infos = ArrayList<RoomInfo>()
                for (code in codes) {
                    if (cancel.get()) return@Thread
                    val ri = RoomInfo(code)
                    var uid = ""
                    var vname = ""
                    val metaText = try { restText("rooms/$code/meta", token) } catch (e: Exception) { null }
                    if (metaText != null && metaText.trim() != "null") {
                        try {
                            val mo = JSONObject(metaText)
                            uid = mo.optString("createdBy", "")
                            vname = mo.optString("videoName", "")
                        } catch (e: Exception) {
                        }
                    }
                    if (uid.isEmpty()) uid = strAt("rooms/$code/createdBy", token)
                    if (vname.isEmpty()) vname = strAt("rooms/$code/videoName", token)
                    if (uid.isNotEmpty() && !names.containsKey(uid)) names[uid] = strAt("profiles/$uid/name", token)
                    ri.name = vname.trim()
                    ri.creator = when {
                        uid.isEmpty() -> "неизвестно"
                        !names[uid].isNullOrBlank() -> names[uid]!!
                        else -> uid.take(8) + "…"
                    }
                    infos.add(ri)
                }
                main.post { if (!cancel.get()) onList(infos) }
                for (ri in infos) {
                    if (cancel.get()) return@Thread
                    try {
                        countRoom(ri.code, token, cancel, ri)
                    } catch (e: Exception) {
                        ri.messages = -2L
                        ri.reactions = -2L
                    } catch (e: OutOfMemoryError) {
                        ri.messages = -2L
                        ri.reactions = -2L
                    }
                    if (cancel.get()) return@Thread
                    main.post { if (!cancel.get()) onStat(ri) }
                }
            } catch (e: Exception) {
                main.post { if (!cancel.get()) onFail(e.message ?: e.javaClass.simpleName) }
            }
        }.start()
    }
    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 16)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '"' -> sb.append("&quot;")
                Character.isHighSurrogate(c) -> {
                    if (i + 1 < s.length && Character.isLowSurrogate(s[i + 1])) {
                        sb.append(c).append(s[i + 1])
                        i++
                    }
                }
                Character.isLowSurrogate(c) -> {}
                c == '\t' || c == '\n' || c == '\r' ||
                    (c >= ' ' && c != '\uFFFE' && c != '\uFFFF') -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }
    private fun txt(
        text: String, bold: Boolean = false, italic: Boolean = false,
        color: String? = null, sz: Int = 0
    ): String {
        val rpr = StringBuilder()
        if (bold) rpr.append("<w:b/>")
        if (italic) rpr.append("<w:i/>")
        if (color != null) rpr.append("<w:color w:val=\"").append(color).append("\"/>")
        if (sz > 0) rpr.append("<w:sz w:val=\"$sz\"/><w:szCs w:val=\"$sz\"/>")
        val sb = StringBuilder("<w:r>")
        if (rpr.isNotEmpty()) sb.append("<w:rPr>").append(rpr).append("</w:rPr>")
        val parts = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        for ((i, p) in parts.withIndex()) {
            if (i > 0) sb.append("<w:br/>")
            sb.append("<w:t xml:space=\"preserve\">").append(esc(p)).append("</w:t>")
        }
        return sb.append("</w:r>").toString()
    }
    private fun para(inner: String, ppr: String = GAP_PPR): String =
        "<w:p>" + (if (ppr.isNotEmpty()) "<w:pPr>$ppr</w:pPr>" else "") + inner + "</w:p>"
    private fun fitEmu(img: Img, maxIn: Double): LongArray {
        val s = maxIn * EMU_IN
        val k = if (img.w >= img.h) s / img.w else s / img.h
        return longArrayOf(maxOf(1L, (img.w * k).toLong()), maxOf(1L, (img.h * k).toLong()))
    }
    private class Session(
        private val app: Context,
        private val uri: Uri,
        private val room: String,
        private val cancel: AtomicBoolean,
        private val progress: (Int, String) -> Unit
    ) {
        private val dir = File(app.cacheDir, "chat_export")
        private val mediaDir = File(dir, "media")
        private lateinit var body: BufferedWriter
        private val imgs = ArrayList<Img>()
        private val avatars = HashMap<String, Img?>()
        private var imgSeq = 0
        private var docId = 0
        private var tableOpen = false
        private var totalMsgs = 0
        private var lastRep = 0L
        private val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
        private fun chk() {
            if (cancel.get()) throw Cancelled()
        }
        private fun report(p: Int, t: String, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastRep < 200) return
            lastRep = now
            progress(p.coerceIn(0, 99), t)
        }
        fun execute(): String {
            dir.deleteRecursively()
            if (!mediaDir.mkdirs() && !mediaDir.isDirectory) throw IOException("нет места во временной папке")
            try {
                report(1, "Список комнат…", true)
                val rooms = listOf(room)
                if (rooms.isEmpty()) throw IOException("в базе нет комнат")
                var failed = 0
                body = BufferedWriter(
                    OutputStreamWriter(FileOutputStream(File(dir, "body.xml")), Charsets.UTF_8), 1 shl 16
                )
                try {
                    writeCover(rooms.size)
                    for ((i, code) in rooms.withIndex()) {
                        chk()
                        if (!exportRoom(code, i, rooms.size)) failed++
                    }
                    body.write("<w:p/>")
                } finally {
                    try { body.close() } catch (e: IOException) {}
                }
                if (failed == rooms.size) {
                    throw IOException("нет доступа к сообщениям - проверь правила базы для админа")
                }
                report(96, "Собираем файл…", true)
                writeZip()
                return "Готово: комнат " + rooms.size + ", сообщений " + totalMsgs +
                    ", картинок " + imgs.size + (if (failed > 0) ", не прочитано комнат: $failed" else "")
            } finally {
                dir.deleteRecursively()
            }
        }
        private fun await(q: Query): DataSnapshot {
            val latch = CountDownLatch(1)
            val ok = AtomicReference<DataSnapshot?>(null)
            val err = AtomicReference<String?>(null)
            val l = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    ok.set(snapshot); latch.countDown()
                }
                override fun onCancelled(error: DatabaseError) {
                    err.set(error.message); latch.countDown()
                }
            }
            q.addListenerForSingleValueEvent(l)
            var waited = 0
            while (!latch.await(1, TimeUnit.SECONDS)) {
                if (cancel.get()) {
                    q.removeEventListener(l); throw Cancelled()
                }
                if (++waited >= 90) {
                    q.removeEventListener(l); throw DbError("таймаут чтения базы")
                }
            }
            return ok.get() ?: throw DbError(err.get() ?: "нет доступа к базе")
        }
        private fun listRooms(): List<String> {
            val user = FirebaseAuth.getInstance().currentUser ?: throw IOException("нет входа")
            val token = try {
                Tasks.await(user.getIdToken(false), 30, TimeUnit.SECONDS).token
            } catch (e: Exception) {
                null
            } ?: throw IOException("не удалось получить токен")
            val base = Fb.db.reference.toString()
            val url = URL(base.trimEnd('/') + "/rooms.json?shallow=true&auth=" + URLEncoder.encode(token, "UTF-8"))
            val c = url.openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            try {
                if (c.responseCode != 200) {
                    throw IOException("нет доступа к списку комнат (HTTP " + c.responseCode + "), проверь правила базы")
                }
                val text = c.inputStream.bufferedReader().use { it.readText() }
                if (text.trim() == "null") return emptyList()
                val o = JSONObject(text)
                val out = ArrayList<String>()
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    if (Fb.isValidCode(k)) out.add(k)
                }
                out.sort()
                return out
            } finally {
                c.disconnect()
            }
        }
        private fun roomName(code: String): String {
            return try {
                val r = Fb.room(code)
                var n = (await(r.child("meta").child("videoName")).value as? String) ?: ""
                if (n.isEmpty()) n = (await(r.child("videoName")).value as? String) ?: ""
                n.trim()
            } catch (e: DbError) {
                ""
            }
        }
        private fun parseReactions(s: DataSnapshot): Map<String, Long> {
            val r = HashMap<String, Long>()
            for (c in s.child("reactions").children) {
                val k = c.key ?: continue
                val num = c.value as? Number
                val count: Long = if (num != null) {
                    num.toLong()
                } else {
                    var n = 0L
                    for (u in c.children) {
                        val vv = u.value
                        n += if (vv is Number) vv.toLong() else 1L
                    }
                    n
                }
                if (count > 0) r[k] = count
            }
            return r
        }
        private fun parse(s: DataSnapshot): ChatMessage {
            fun nz(k: String): String? = (s.child(k).value as? String)?.takeIf { it.isNotEmpty() }
            return ChatMessage(
                s.key ?: "", s.str("uid"), s.str("name"), s.str("text"), s.lng("ts"),
                nz("sticker"), parseReactions(s),
                photoBase64 = nz("photo"),
                replyToId = nz("replyToId"),
                replyToName = s.child("replyToName").value as? String,
                replyToText = s.child("replyToText").value as? String,
                photoUrl = nz("photoUrl"),
                stickerUrl = nz("stickerUrl")
            )
        }
        private fun writeCover(rooms: Int) {
            body.write(para(txt("Экспорт чатов Nearly", bold = true, sz = 44, color = "5B21B6"), "<w:spacing w:before=\"0\" w:after=\"120\"/>"))
            body.write(para(
                txt("Создан: " + fmt.format(Date()) + "  ·  комнат: " + rooms, color = "666666", sz = 18),
                "<w:spacing w:before=\"0\" w:after=\"240\"/>"
            ))
        }
        private fun exportRoom(code: String, i: Int, n: Int): Boolean {
            report(3 + (92.0 * i / n).toInt(), "Комната $code (${i + 1} из $n)…", true)
            val name = roomName(code)
            val title = "Комната " + code + (if (name.isNotEmpty()) " · $name" else "")
            val ppr = "<w:keepNext/>" + (if (i > 0) "<w:pageBreakBefore/>" else "") +
                "<w:spacing w:before=\"" + (if (i == 0) 240 else 0) + "\" w:after=\"160\"/>"
            body.write(para(txt(title, bold = true, sz = 32, color = "5B21B6"), ppr))
            var count = 0
            var okRead = true
            try {
                count = readMessages(code, i, n)
            } catch (e: DbError) {
                okRead = false
            }
            if (tableOpen) {
                body.write("</w:tbl>")
                tableOpen = false
            }
            val note = when {
                !okRead -> "⚠ Не удалось прочитать сообщения комнаты (прочитано: $count)."
                count == 0 -> "В комнате нет сообщений."
                else -> "Сообщений в комнате: $count"
            }
            body.write(para(txt(note, italic = true, color = "888888", sz = 18), "<w:spacing w:before=\"60\" w:after=\"0\"/>"))
            return okRead
        }
        private fun readMessages(code: String, roomIdx: Int, rooms: Int): Int {
            val ref = Fb.room(code).child("messages")
            var last: String? = null
            var count = 0
            val span = 92.0 / rooms
            while (true) {
                chk()
                val before = count
                val limit = if (last == null) PAGE else PAGE + 1
                val q = if (last == null) ref.orderByKey().limitToFirst(limit)
                else ref.orderByKey().startAt(last).limitToFirst(limit)
                val snap = await(q)
                val total = snap.childrenCount
                for (c in snap.children) {
                    val k = c.key ?: continue
                    if (k == last) continue
                    chk()
                    writeRow(parse(c))
                    last = k
                    count++
                    totalMsgs++
                    val p = 3 + span * roomIdx + span * (count / (count + 200.0))
                    report(p.toInt(), "Комната $code (${roomIdx + 1} из $rooms) · сообщений: $count")
                }
                if (total < limit || count == before) break
            }
            return count
        }
        private fun writeRow(m: ChatMessage) {
            val av = avatarOf(m.uid)
            var pic: Img? = null
            var picLabel = ""
            var picMax = 3.4
            if (m.photoUrl != null || m.photoBase64 != null) {
                picLabel = "фото"
                pic = loadMsgImage(m.photoUrl, m.photoBase64, 512)
            } else if (m.stickerUrl != null || m.stickerBase64 != null) {
                picLabel = "стикер"
                picMax = 1.6
                pic = loadMsgImage(m.stickerUrl, m.stickerBase64, 256)
            }
            val sb = StringBuilder(1024)
            if (!tableOpen) {
                sb.append(TBL_OPEN)
                tableOpen = true
            }
            sb.append("<w:tr>")
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"$COL_LEFT\" w:type=\"dxa\"/></w:tcPr>")
            if (av != null) {
                val e = fitEmu(av, 0.45)
                sb.append(para(drawing(av, e[0], e[1])))
            }
            sb.append(para(txt(if (m.name.isNotBlank()) m.name else "Без имени", bold = true, sz = 20)))
            sb.append(para(txt(if (m.ts > 0) fmt.format(Date(m.ts)) else "—", color = "888888", sz = 16), ""))
            sb.append("</w:tc>")
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"$COL_RIGHT\" w:type=\"dxa\"/></w:tcPr>")
            var any = false
            val rn = m.replyToName
            val rt = m.replyToText
            if (!rn.isNullOrBlank() || !rt.isNullOrBlank()) {
                var q = "↪ " + (rn ?: "")
                if (!rt.isNullOrBlank()) q += (if (!rn.isNullOrBlank()) ": " else "") + rt.take(200)
                sb.append(para(txt(q, italic = true, color = "666666", sz = 18), QUOTE_PPR))
                any = true
            }
            if (m.text.isNotEmpty()) {
                sb.append(para(txt(m.text)))
                any = true
            }
            if (pic != null) {
                val e = fitEmu(pic, picMax)
                sb.append(para(drawing(pic, e[0], e[1])))
                any = true
            } else if (picLabel.isNotEmpty()) {
                sb.append(para(txt("[$picLabel недоступно]", italic = true, color = "888888", sz = 18)))
                any = true
            }
            if (m.reactions.isNotEmpty()) {
                val line = m.reactions.entries.sortedByDescending { it.value }
                    .joinToString("  ") { CustomReactions.label(it.key) + " " + it.value }
                sb.append(para(txt(line, sz = 20)))
                any = true
            }
            if (!any) sb.append("<w:p/>")
            sb.append("</w:tc></w:tr>")
            body.write(sb.toString())
        }
        private fun drawing(img: Img, cx: Long, cy: Long): String {
            val id = ++docId
            return """<w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/><wp:docPr id="$id" name="Picture $id"/><wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect="1"/></wp:cNvGraphicFramePr><a:graphic><a:graphicData uri="$NS_PIC"><pic:pic><pic:nvPicPr><pic:cNvPr id="$id" name="${img.name}"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="${img.rid}"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>"""
        }
        private fun avatarOf(uid: String): Img? {
            if (uid.isEmpty()) return null
            if (avatars.containsKey(uid)) return avatars[uid]
            var enc: Enc? = null
            try {
                val ref = com.google.firebase.database.FirebaseDatabase.getInstance()
                    .getReference("profiles").child(uid)
                val url = (await(ref.child("avatarUrl")).value as? String) ?: ""
                if (url.isNotEmpty()) enc = fromBytes(download(url), 128)
                if (enc == null) {
                    val b64 = (await(ref.child("avatar")).value as? String) ?: ""
                    if (b64.isNotEmpty()) enc = fromB64(b64, 128)
                }
            } catch (e: DbError) {
            }
            val img = enc?.let { save("avatar", it) }
            avatars[uid] = img
            return img
        }
        private fun loadMsgImage(url: String?, b64: String?, maxSide: Int): Img? {
            var enc: Enc? = null
            if (!url.isNullOrEmpty()) enc = fromBytes(download(url), maxSide)
            if (enc == null && !b64.isNullOrEmpty()) enc = fromB64(b64, maxSide)
            return enc?.let { save("m", it) }
        }
        private fun save(prefix: String, e: Enc): Img {
            val n = ++imgSeq
            val name = "$prefix$n.jpg"
            FileOutputStream(File(mediaDir, name)).use { it.write(e.bytes) }
            val img = Img(name, "rId" + (n + 1), e.w, e.h)
            imgs.add(img)
            return img
        }
        private fun download(url: String): ByteArray? {
            if (!url.startsWith(MEDIA_PREFIX)) return null
            for (attempt in 1..2) {
                chk()
                var c: HttpURLConnection? = null
                try {
                    val conn = URL(url).openConnection() as HttpURLConnection
                    c = conn
                    conn.connectTimeout = 15000
                    conn.readTimeout = 20000
                    if (conn.responseCode !in 200..299) return null
                    val bos = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    conn.inputStream.use { ins ->
                        while (true) {
                            val r = ins.read(buf)
                            if (r < 0) break
                            bos.write(buf, 0, r)
                            if (bos.size() > MAX_DOWNLOAD) return null
                        }
                    }
                    return if (bos.size() == 0) null else bos.toByteArray()
                } catch (e: IOException) {
                } finally {
                    c?.disconnect()
                }
            }
            return null
        }
        private fun fromBytes(b: ByteArray?, maxSide: Int): Enc? {
            if (b == null) return null
            return try {
                val bmp = SafeBitmap.decodeBytes(b, maxSide * 2) ?: return null
                encode(bmp, maxSide)
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
        }
        private fun fromB64(b64: String, maxSide: Int): Enc? {
            return try {
                val bmp = SafeBitmap.decode(b64, maxSide * 2) ?: return null
                encode(bmp, maxSide)
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
        }
        private fun encode(bmp: Bitmap, maxSide: Int): Enc {
            var w = bmp.width
            var h = bmp.height
            val k = maxOf(w, h).toFloat() / maxSide
            if (k > 1f) {
                w = maxOf(1, (w / k).toInt())
                h = maxOf(1, (h / k).toInt())
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cv = Canvas(out)
            cv.drawColor(Color.WHITE)
            cv.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            val bos = ByteArrayOutputStream()
            out.compress(Bitmap.CompressFormat.JPEG, 82, bos)
            bmp.recycle()
            out.recycle()
            return Enc(bos.toByteArray(), w, h)
        }
        private fun put(z: ZipOutputStream, name: String, content: String) {
            z.putNextEntry(ZipEntry(name))
            z.write(content.toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
        private fun openOut(): OutputStream {
            val cr = app.contentResolver
            return try {
                cr.openOutputStream(uri, "wt")
            } catch (e: Exception) {
                null
            } ?: cr.openOutputStream(uri) ?: throw IOException("не удалось открыть файл для записи")
        }
        private fun writeZip() {
            ZipOutputStream(BufferedOutputStream(openOut(), 1 shl 16)).use { z ->
                put(z, "[Content_Types].xml",
                    XML_HEAD + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                        "<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>" +
                        "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
                        "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
                        "</Types>")
                put(z, "_rels/.rels",
                    XML_HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                        "<Relationship Id=\"rId1\" Type=\"$NS_R/officeDocument\" Target=\"word/document.xml\"/></Relationships>")
                val rels = StringBuilder(XML_HEAD)
                rels.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
                rels.append("<Relationship Id=\"rId1\" Type=\"$NS_R/styles\" Target=\"styles.xml\"/>")
                for (im in imgs) {
                    rels.append("<Relationship Id=\"").append(im.rid).append("\" Type=\"$NS_R/image\" Target=\"media/")
                        .append(im.name).append("\"/>")
                }
                rels.append("</Relationships>")
                put(z, "word/_rels/document.xml.rels", rels.toString())
                put(z, "word/styles.xml",
                    XML_HEAD + "<w:styles xmlns:w=\"$NS_W\"><w:docDefaults><w:rPrDefault><w:rPr>" +
                        "<w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:eastAsia=\"Calibri\" w:cs=\"Calibri\"/>" +
                        "<w:sz w:val=\"21\"/><w:szCs w:val=\"21\"/><w:lang w:val=\"ru-RU\"/></w:rPr></w:rPrDefault>" +
                        "<w:pPrDefault><w:pPr><w:spacing w:after=\"0\" w:line=\"252\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault>" +
                        "</w:docDefaults></w:styles>")
                z.putNextEntry(ZipEntry("word/document.xml"))
                z.write((XML_HEAD + "<w:document xmlns:w=\"$NS_W\" xmlns:r=\"$NS_R\" xmlns:wp=\"$NS_WP\" " +
                    "xmlns:a=\"$NS_A\" xmlns:pic=\"$NS_PIC\"><w:body>").toByteArray(Charsets.UTF_8))
                copyFile(File(dir, "body.xml"), z)
                z.write(("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
                    "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" " +
                    "w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>").toByteArray(Charsets.UTF_8))
                z.closeEntry()
                for (im in imgs) {
                    chk()
                    z.putNextEntry(ZipEntry("word/media/" + im.name))
                    copyFile(File(mediaDir, im.name), z)
                    z.closeEntry()
                }
            }
        }
        private fun copyFile(f: File, out: OutputStream) {
            FileInputStream(f).use { ins ->
                val buf = ByteArray(65536)
                while (true) {
                    val r = ins.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                }
            }
        }
    }
}
