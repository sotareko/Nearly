package com.melnikgames.rave

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object Twitch {
    private val ID = Regex("tw-(c-[a-z0-9_]{2,25}|v-[0-9]{5,15})")

    fun isId(s: String) = ID.matches(s)
    fun isLive(s: String) = isId(s) && s.startsWith("tw-c-")

    private fun parse(text: String): String? {
        val t = text.trim()
        val vod = Regex("twitch\\.tv/videos/([0-9]{5,15})").find(t)
        if (vod != null) return "tw-v-" + vod.groupValues[1]
        val name = t.substringAfter("twitch.tv/").substringBefore('?').trim('/', '@').toLowerCase(java.util.Locale.US)
        val id = "tw-c-" + name
        return if (isId(id)) id else null
    }

    fun addButton(a: Activity, anchor: View) {
        val parent = anchor.parent as? ViewGroup ?: return
        val d = a.resources.displayMetrics.density
        val btn = TextView(a)
        btn.text = "Смотреть Twitch"
        btn.textSize = 16f
        btn.typeface = Typeface.DEFAULT_BOLD
        btn.gravity = Gravity.CENTER
        btn.setTextColor(ContextCompat.getColor(a, R.color.nm_text))
        val bg = GradientDrawable()
        bg.setColor(0xFF181B1F.toInt())
        bg.cornerRadius = 20 * d
        bg.setStroke(d.toInt(), 0xFF262A30.toInt())
        btn.background = bg
        btn.setOnClickListener { ask(a) }
        parent.addView(btn, parent.indexOfChild(anchor) + 1)
        val lp = btn.layoutParams
        if (lp is ViewGroup.MarginLayoutParams) {
            lp.height = (56 * d).toInt()
            lp.topMargin = (12 * d).toInt()
            btn.layoutParams = lp
        }
    }

    private fun say(a: Activity, s: String) = Toast.makeText(a, s, Toast.LENGTH_LONG).show()

    private fun ask(a: Activity) {
        val input = EditText(a)
        input.hint = "Ник стримера или ссылка"
        input.setSingleLine()
        MaterialAlertDialogBuilder(a)
            .setTitle("Twitch")
            .setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Создать комнату") { _, _ ->
                val id = parse(input.text.toString())
                if (id == null) {
                    say(a, "Не похоже на канал или запись Twitch")
                } else {
                    val title = "Twitch: " + if (isLive(id)) id.substring(5) else "запись " + id.substring(5)
                    YouTube.create(a, YtHit(id, title, "", "", ""), { a.finish() }, { say(a, it) })
                }
            }
            .show()
    }

    fun html(id: String): String {
        val live = isLive(id)
        val src = if (live) "channel:'" + id.substring(5) + "'" else "video:'" + id.substring(5) + "'"
        return """<html><head><meta name="viewport" content="width=640">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p,#p iframe{width:100%;height:100%}</style></head>
<body><div id="p"></div>
<script src="https://player.twitch.tv/js/embed/v1.js"></script><script>
var live=$live,st=-1;
var p=new Twitch.Player('p',{width:'100%',height:'100%',$src,parent:['nearly-app.web.app'],autoplay:false,controls:false});
p.addEventListener(Twitch.Player.READY,function(){App.ready();setInterval(tick,250);});
p.addEventListener(Twitch.Player.PLAY,function(){st=3;});
p.addEventListener(Twitch.Player.PLAYING,function(){st=1;});
p.addEventListener(Twitch.Player.PAUSE,function(){st=2;});
p.addEventListener(Twitch.Player.ENDED,function(){st=0;});
p.addEventListener(Twitch.Player.OFFLINE,function(){App.fail(1000);});
p.addEventListener(Twitch.Player.PLAYBACK_BLOCKED,function(){p.setMuted(true);p.play();});
function tick(){var d=live?0:p.getDuration();App.tick(live?0:p.getCurrentTime()*1000,d>0?d*1000:0,st);}
function play(){p.setMuted(false);p.play();}
function pause(){p.pause();}
function seek(ms){if(!live)p.seek(ms/1000);}
</script></body></html>"""
    }
}
