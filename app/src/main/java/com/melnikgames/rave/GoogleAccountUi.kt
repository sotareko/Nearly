package com.melnikgames.rave
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.melnikgames.rave.databinding.ActivityProfileBinding

class GoogleAccountUi(
    private val act: ProfileActivity,
    private val b: ActivityProfileBinding,
    private val isMine: Boolean
) {
    private companion object {
        const val REQ_DELETE = 3005
        const val FALLBACK_WEB_ID =
            "137939205922-7ce4guepuvh68ohasgeie5klv9gp980g.apps.googleusercontent.com"
    }

    private val auth = FirebaseAuth.getInstance()
    private val store = Store(act)
    private var card: View? = null
    private var txtStatus: TextView? = null
    private var txtHint: TextView? = null
    private var txtBadge: TextView? = null

    init {
        if (!isMine) {
            b.cardAccount.visibility = View.GONE
        } else {
            install()
            refresh()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun install() {
        val old = b.cardAccount
        val parent = old.parent as ViewGroup
        val index = parent.indexOfChild(old)
        val lp = old.layoutParams
        val v = LayoutInflater.from(act).inflate(R.layout.view_account_card, parent, false)
        parent.removeViewAt(index)
        parent.addView(v, index, lp)
        card = v
        txtStatus = v.findViewById(R.id.txtAccountStatus)
        txtHint = v.findViewById(R.id.txtAccountHint)
        txtBadge = v.findViewById(R.id.txtAccountBadge)
        val signOut = v.findViewById<TextView>(R.id.btnAccountSignOut)
        signOut.setOnClickListener { confirmSignOut() }
        signOut.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.alpha = 0.55f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = 1f
            }
            false
        }
        val d = act.resources.displayMetrics.density
        val delete = TextView(act).apply {
            text = "Удалить аккаунт"
            setTextColor(0xFFEF4444.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(0, (12f * d).toInt(), 0, (4f * d).toInt())
            setOnClickListener { confirmDelete() }
        }
        (signOut.parent as ViewGroup).addView(
            delete,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    fun refresh() {
        if (!isMine) return
        card?.visibility = View.VISIBLE
        val google = auth.currentUser?.providerData
            ?.firstOrNull { it.providerId == GoogleAuthProvider.PROVIDER_ID }
        txtStatus?.text = google?.email ?: google?.displayName
            ?: auth.currentUser?.email ?: ""
        txtHint?.text = act.getString(R.string.account_hint_linked)
        txtBadge?.visibility = View.VISIBLE
    }

    private fun confirmSignOut() {
        if (act.isDestroyed || act.isFinishing) return
        MaterialAlertDialogBuilder(act)
            .setTitle(R.string.account_signout_title)
            .setMessage(R.string.account_signout_msg)
            .setPositiveButton(R.string.account_sign_out) { _, _ -> doSignOut() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun doSignOut() {
        val oldUid = auth.currentUser?.uid
        if (oldUid != null) ActiveSession.release(oldUid)
        finishLocal(oldUid, act.getString(R.string.account_signed_out_toast))
    }

    /** Выход из Google и Firebase, очистка локальных данных профиля, переход на экран входа. */
    private fun finishLocal(oldUid: String?, message: String) {
        val app = act.applicationContext
        try {
            GoogleSignIn.getClient(act, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()).signOut()
        } catch (e: Exception) {
        }
        auth.signOut()
        Avatars.deleteMine(app)
        Banners.deleteMine(app)
        app.getSharedPreferences("rave_media", Context.MODE_PRIVATE).edit().clear().apply()
        store.resetProfile()
        if (oldUid != null) Profiles.invalidate(oldUid)
        Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        Fb.goAuth(act)
    }

    // ---- Удаление аккаунта: подтверждение Google-входом -> стирание данных -> удаление пользователя Firebase ----

    private fun confirmDelete() {
        if (act.isDestroyed || act.isFinishing) return
        MaterialAlertDialogBuilder(act)
            .setTitle("Удалить аккаунт?")
            .setMessage(
                "Будут безвозвратно удалены твой профиль, фото, почта, статистика просмотров и огоньки. " +
                    "Комнаты, которые ты создал, и сообщения в чужих комнатах останутся без привязки к тебе.\n\n" +
                    "Для подтверждения нужно ещё раз выбрать твой Google-аккаунт."
            )
            .setPositiveButton("Продолжить") { _, _ -> startReauth() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun client(): GoogleSignInClient {
        val id = act.resources.getIdentifier("default_web_client_id", "string", act.packageName)
        val webId = if (id != 0) act.getString(id) else FALLBACK_WEB_ID
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webId)
            .requestEmail()
            .build()
        return GoogleSignIn.getClient(act, gso)
    }

    private fun startReauth() {
        val c = client()
        c.signOut().addOnCompleteListener {
            if (!act.isDestroyed && !act.isFinishing) act.startActivityForResult(c.signInIntent, REQ_DELETE)
        }
    }

    /** Зовётся из ProfileActivity.onActivityResult; true — результат наш. */
    fun handleResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQ_DELETE) return false
        if (resultCode != Activity.RESULT_OK) return true
        val user = auth.currentUser ?: return true
        val token = try {
            GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)?.idToken
        } catch (e: ApiException) {
            null
        }
        if (token == null) {
            toast("Не удалось подтвердить аккаунт")
            return true
        }
        user.reauthenticate(GoogleAuthProvider.getCredential(token, null))
            .addOnSuccessListener { wipe(user) }
            .addOnFailureListener { toast("Выбери тот же Google-аккаунт, в который ты вошёл") }
        return true
    }

    private fun toast(msg: String) = Toast.makeText(act.applicationContext, msg, Toast.LENGTH_LONG).show()

    private fun wipe(user: FirebaseUser) {
        val uid = user.uid
        val dlg = MaterialAlertDialogBuilder(act).setMessage("Удаляем аккаунт…").setCancelable(false).show()
        ActiveSession.release(uid)
        val root = Fb.db.reference
        root.child("duoIdx").child(uid).get().addOnCompleteListener { t ->
            val tasks = ArrayList<Task<Void>>()
            val partners = if (t.isSuccessful) t.result?.children?.mapNotNull { it.key } ?: emptyList() else emptyList()
            for (p in partners) {
                tasks.add(root.child("duoPairs").child(StreakStore.pairId(uid, p)).removeValue())
                tasks.add(root.child("duoIdx").child(p).child(uid).removeValue())
                tasks.add(root.child("duoReq").child(p).child(uid).removeValue())
            }
            for (n in listOf("profiles", "emails", "accountDevices", "userRooms", "invitations", "activeSession", "duoIdx", "duoReq")) {
                tasks.add(root.child(n).child(uid).removeValue())
            }
            tasks.add(root.child("deleted").child(uid).setValue(true))
            // Отдельные записи могут быть запрещены правилами базы — это не мешает удалению остального
            Tasks.whenAllComplete(tasks).addOnCompleteListener {
                user.delete().addOnCompleteListener { d ->
                    try {
                        dlg.dismiss()
                    } catch (e: Exception) {
                    }
                    if (d.isSuccessful) {
                        finishLocal(uid, "Аккаунт удалён")
                    } else {
                        toast("Не удалось удалить аккаунт. Проверь интернет и попробуй ещё раз")
                    }
                }
            }
        }
    }
}
