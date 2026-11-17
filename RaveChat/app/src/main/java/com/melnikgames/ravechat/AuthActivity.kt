package com.melnikgames.ravechat

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider

class AuthActivity : AppCompatActivity() {
    private companion object {
        const val REQ = 3003
        // Web-клиент проекта Firebase (тот же, что в Rave); если в google-services.json есть свой — берётся он.
        const val FALLBACK_WEB_ID = "137939205922-7ce4guepuvh68ohasgeie5klv9gp980g.apps.googleusercontent.com"
    }

    private var client: GoogleSignInClient? = null
    private lateinit var btn: Button
    private lateinit var progress: ProgressBar
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Fb.signedIn()) {
            goHome()
            return
        }
        setContentView(R.layout.activity_auth)
        btn = findViewById(R.id.btnSignIn)
        progress = findViewById(R.id.progress)
        btn.setOnClickListener { startSignIn() }
    }

    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun setBusy(v: Boolean) {
        busy = v
        btn.isEnabled = !v
        progress.visibility = if (v) View.VISIBLE else View.GONE
    }

    private fun client(): GoogleSignInClient {
        client?.let { return it }
        val id = resources.getIdentifier("default_web_client_id", "string", packageName)
        val webId = if (id != 0) getString(id) else FALLBACK_WEB_ID
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webId)
            .requestEmail()
            .build()
        val c = GoogleSignIn.getClient(this, gso)
        client = c
        return c
    }

    private fun startSignIn() {
        if (busy) return
        setBusy(true)
        val c = client()
        c.signOut().addOnCompleteListener {
            if (isDestroyed) return@addOnCompleteListener
            startActivityForResult(c.signInIntent, REQ)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ) return
        if (resultCode != Activity.RESULT_OK && data == null) {
            setBusy(false)
            return
        }
        try {
            val acc = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
            val token = acc?.idToken
            if (token == null) {
                setBusy(false)
                Toast.makeText(this, R.string.auth_failed, Toast.LENGTH_LONG).show()
                return
            }
            FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                .addOnSuccessListener { goHome() }
                .addOnFailureListener {
                    setBusy(false)
                    Toast.makeText(this, R.string.auth_failed, Toast.LENGTH_LONG).show()
                }
        } catch (e: ApiException) {
            setBusy(false)
            if (e.statusCode == 12501) return
            Toast.makeText(this, getString(R.string.auth_google_error_fmt, e.statusCode), Toast.LENGTH_LONG).show()
        }
    }
}
