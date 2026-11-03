package com.melnikgames.rave
import android.app.Activity
import android.content.DialogInterface
import android.text.Editable
import android.text.TextWatcher
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
object RoomSecurity {
    const val MIN_PASSWORD = 4
    const val MAX_PASSWORD = 32
    private const val ITERATIONS = 15000
    fun hash(code: String, password: String): String {
        val salt = ("rave:" + code.uppercase()).toByteArray(Charsets.UTF_8)
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        val sb = StringBuilder(key.size * 2)
        for (x in key) {
            val v = x.toInt() and 0xff
            if (v < 16) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }
}
object RoomGate {
    private const val MAX_ATTEMPTS = 5
    private var busy = false
    private fun gone(a: Activity) = a.isFinishing || a.isDestroyed
    fun check(
        activity: Activity,
        code: String,
        createdBy: String,
        maxPlayers: Int,
        passwordHash: String,
        onDenied: (String) -> Unit,
        onAllowed: () -> Unit
    ) {
        val me = FirebaseAuth.getInstance().currentUser?.uid
        val isOwner = me != null && createdBy.isNotEmpty() && createdBy == me
        if (isOwner || (maxPlayers <= 0 && passwordHash.isEmpty())) {
            onAllowed()
            return
        }
        if (busy) return
        busy = true
        val deny: (String) -> Unit = { msg ->
            busy = false
            if (!gone(activity)) onDenied(msg)
        }
        val allow: () -> Unit = {
            busy = false
            if (!gone(activity)) onAllowed()
        }
        checkCapacity(activity, code, me, maxPlayers, deny) {
            if (passwordHash.isEmpty()) allow() else askPassword(activity, code, passwordHash, deny, allow)
        }
    }
    private fun checkCapacity(
        activity: Activity,
        code: String,
        me: String?,
        max: Int,
        deny: (String) -> Unit,
        next: () -> Unit
    ) {
        if (max <= 0) {
            next()
            return
        }
        Fb.room(code).child("presence").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (gone(activity)) {
                    busy = false
                    return
                }
                var others = 0
                for (c in snapshot.children) if (c.key != me) others++
                if (others >= max) {
                    deny(activity.getString(R.string.room_full_fmt, max))
                } else {
                    next()
                }
            }
            override fun onCancelled(error: DatabaseError) {
                if (gone(activity)) {
                    busy = false
                    return
                }
                next()
            }
        })
    }
    private fun askPassword(
        activity: Activity,
        code: String,
        expected: String,
        deny: (String) -> Unit,
        allow: () -> Unit
    ) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_room_password, null)
        val til = view.findViewById<TextInputLayout>(R.id.layoutDialogPassword)
        val et = view.findViewById<TextInputEditText>(R.id.inputDialogPassword)
        var finished = false
        var attempts = 0
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.room_password_dialog_title)
            .setMessage(activity.getString(R.string.room_password_dialog_msg, code))
            .setView(view)
            .setPositiveButton(R.string.room_password_enter, null)
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener {
                if (!finished) {
                    finished = true
                    deny("")
                }
            }
            .create()
        fun submit() {
            if (finished) return
            val typed = et.text?.toString() ?: ""
            if (RoomSecurity.hash(code, typed) == expected) {
                finished = true
                dialog.dismiss()
                allow()
            } else {
                attempts++
                if (attempts >= MAX_ATTEMPTS) {
                    finished = true
                    dialog.dismiss()
                    deny(activity.getString(R.string.room_password_attempts))
                } else {
                    til.error = activity.getString(R.string.room_password_wrong)
                    et.setText("")
                }
            }
        }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, bf: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (til.error != null && (s?.length ?: 0) > 0) til.error = null
            }
        })
        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { submit() }
            et.requestFocus()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }
}
