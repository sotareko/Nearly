package com.melnikgames.ravechat

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import java.util.Random

/**
 * Узлы базы (все с префиксом rc_, чтобы не пересекаться с Rave):
 *  rc_users/{uid}            — name, code
 *  rc_codes/{code}           — uid владельца кода
 *  rc_inbox/{мой uid}/{peer} — name, last, ts, from (список моих чатов)
 *  rc_chats/{chatId}/messages/{push} — uid, text, photoUrl | photoBase64, ts
 */
object Fb {
    private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val random = Random()

    val db: FirebaseDatabase get() = FirebaseDatabase.getInstance()

    fun uid(): String? = try {
        FirebaseAuth.getInstance().currentUser?.uid
    } catch (e: Exception) {
        null
    }

    fun signedIn(): Boolean = try {
        val u = FirebaseAuth.getInstance().currentUser
        u != null && !u.isAnonymous
    } catch (e: Exception) {
        false
    }

    fun chatId(a: String, b: String): String = if (a < b) a + "_" + b else b + "_" + a

    fun users(): DatabaseReference = db.getReference("rc_users")
    fun codes(): DatabaseReference = db.getReference("rc_codes")
    fun inbox(uid: String): DatabaseReference = db.getReference("rc_inbox").child(uid)
    fun messages(chatId: String): DatabaseReference = db.getReference("rc_chats").child(chatId).child("messages")

    fun displayName(): String {
        val u = FirebaseAuth.getInstance().currentUser ?: return "Гость"
        val n = (u.displayName ?: "").trim()
        if (n.isNotEmpty()) return n.take(40)
        return (u.email ?: "Гость").substringBefore('@').take(40)
    }

    fun prefs(ctx: Context) = ctx.getSharedPreferences("ravechat", Context.MODE_PRIVATE)

    fun seen(ctx: Context, peer: String): Long = prefs(ctx).getLong("seen_$peer", 0L)

    fun markSeen(ctx: Context, peer: String, ts: Long) {
        prefs(ctx).edit().putLong("seen_$peer", maxOf(System.currentTimeMillis(), ts)).apply()
    }

    /** Гарантирует, что у меня есть профиль и личный код. */
    fun ensureProfile(ctx: Context, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        val uid = uid() ?: return done(null)
        val name = displayName()
        users().child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                val code = s.child("code").getValue(String::class.java)
                if (!code.isNullOrEmpty()) {
                    users().child(uid).child("name").setValue(name)
                    prefs(app).edit().putString("code", code).apply()
                    done(code)
                } else {
                    claim(app, uid, name, 0, done)
                }
            }

            override fun onCancelled(e: DatabaseError) {
                done(prefs(app).getString("code", null))
            }
        })
    }

    private fun claim(app: Context, uid: String, name: String, attempt: Int, done: (String?) -> Unit) {
        if (attempt >= 6) {
            done(null)
            return
        }
        val sb = StringBuilder()
        for (i in 0 until 6) sb.append(CODE_CHARS[random.nextInt(CODE_CHARS.length)])
        val code = sb.toString()
        codes().child(code).setValue(uid).addOnCompleteListener { t ->
            if (t.isSuccessful) {
                val profile = hashMapOf<String, Any>(
                    "name" to name,
                    "code" to code,
                    "updatedAt" to ServerValue.TIMESTAMP
                )
                users().child(uid).setValue(profile).addOnCompleteListener { t2 ->
                    if (t2.isSuccessful) {
                        prefs(app).edit().putString("code", code).apply()
                        done(code)
                    } else {
                        done(null)
                    }
                }
            } else {
                claim(app, uid, name, attempt + 1, done)
            }
        }
    }
}
