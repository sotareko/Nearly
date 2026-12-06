package com.melnikgames.rave
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
class AuthActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_NO_SPLASH = "no_splash"
        private const val REQ = 3003
        private const val FALLBACK_WEB_ID =
            "137939205922-7ce4guepuvh68ohasgeie5klv9gp980g.apps.googleusercontent.com"
    }
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val store by lazy { Store(this) }
    private var client: GoogleSignInClient? = null
    private var busy = false
    private var forwarded = false
    private lateinit var btn: View
    private lateinit var btnText: TextView
    private lateinit var btnIcon: View
    private lateinit var progress: ProgressBar
    private var entered = false
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Nearly)
        super.onCreate(savedInstanceState)
        Fb.track(application)
        Fb.authPending = false
        window.setBackgroundDrawable(ColorDrawable(androidx.core.content.ContextCompat.getColor(this, R.color.nm_bg)))
        goFullscreen()
        if (Fb.isSignedIn()) {
            if (savedInstanceState != null) {
                forward()
                return
            }
            setContentView(View(this).apply { setBackgroundColor(androidx.core.content.ContextCompat.getColor(this@AuthActivity, R.color.nm_bg)) })
            SplashAnimator.install(this, null) { forward() }
            Handler(Looper.getMainLooper()).postDelayed({ forward() }, 5000)
            return
        }
        setContentView(R.layout.activity_auth)
        btn = findViewById(R.id.authBtn)
        btnText = findViewById(R.id.authBtnText)
        btnIcon = findViewById(R.id.authGoogleIcon)
        progress = findViewById(R.id.authProgress)
        btn.setOnClickListener { startSignIn() }
        LegalSheet.installConsent(this, findViewById(R.id.authLegal))
        setupButtonPress()
        if (savedInstanceState == null) {
            prepareEntrance()
            SplashAnimator.install(this, null) { playEntrance() }
            Handler(Looper.getMainLooper()).postDelayed({ playEntrance() }, 6500)
        } else {
            SplashAnimator.install(this, savedInstanceState)
        }
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goFullscreen()
    }
    private fun goFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }
    private fun entranceViews(): List<View> = listOf(
        findViewById(R.id.authLogo),
        findViewById(R.id.authTitle),
        findViewById(R.id.authSubtitle),
        btn,
        findViewById(R.id.authLegal)
    )
    private fun prepareEntrance() {
        val dy = 20f * resources.displayMetrics.density
        for (v in entranceViews()) {
            v.alpha = 0f
            v.translationY = dy
        }
    }
    private fun playEntrance() {
        if (entered || isFinishing || isDestroyed) return
        entered = true
        val ease = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
        entranceViews().forEachIndexed { i, v ->
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(i * 70L)
                .setDuration(460)
                .setInterpolator(ease)
                .start()
        }
    }
    private fun setupButtonPress() {
        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate().scaleX(0.98f).scaleY(0.98f).setStartDelay(0).setDuration(90)
                        .setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(160)
                        .setInterpolator(DecelerateInterpolator()).start()
                }
            }
            false
        }
    }
    private fun forward() {
        if (forwarded || isFinishing || isDestroyed) return
        forwarded = true
        goMain(noSplash = true)
    }
    private fun goMain(noSplash: Boolean = false) {
        startActivity(
            Intent(this, MainActivity::class.java).putExtra(EXTRA_NO_SPLASH, noSplash)
        )
        if (noSplash) overridePendingTransition(0, 0)
        finish()
    }
    private fun toast(res: Int) {
        Toast.makeText(this, res, Toast.LENGTH_LONG).show()
    }
    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }
    private fun setBusy(v: Boolean) {
        busy = v
        btn.isEnabled = !v
        btn.alpha = if (v) 0.7f else 1f
        progress.visibility = if (v) View.VISIBLE else View.GONE
        btnIcon.visibility = if (v) View.GONE else View.VISIBLE
        btnText.setText(if (v) R.string.auth_connecting else R.string.auth_sign_in)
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
                toast(R.string.auth_failed)
                return
            }
            signIn(GoogleAuthProvider.getCredential(token, null))
        } catch (e: ApiException) {
            setBusy(false)
            if (e.statusCode == 12501) return // закрыл окно выбора аккаунта
            toast(getString(R.string.auth_google_error_fmt, e.statusCode))
        }
    }
    private fun signIn(cred: AuthCredential) {
        ActiveSession.beginClaim()
        auth.signInWithCredential(cred)
            .addOnSuccessListener { res ->
                val uid = res.user?.uid
                if (uid == null) {
                    setBusy(false)
                    toast(R.string.auth_failed)
                    return@addOnSuccessListener
                }
                Profiles.invalidate(uid)
                store.clearGeneratedName()
                ActiveSession.claim(applicationContext, uid)
                restoreFromCloud(uid) {
                    if (!isDestroyed) goMain(noSplash = false)
                }
            }
            .addOnFailureListener {
                setBusy(false)
                toast(R.string.auth_failed)
            }
    }
    private fun decode(s: String): ByteArray? {
        if (s.isEmpty()) return null
        return try {
            Base64.decode(s, Base64.DEFAULT)
        } catch (e: Exception) {
            null
        }
    }
    private fun restoreFromCloud(uid: String, done: () -> Unit) {
        val app = applicationContext
        Fb.db.getReference("profiles").child(uid).addListenerForSingleValueEvent(
            valueListener(onError = { _ ->
                store.userName // подтянет имя из Google
                done()
            }) { snap ->
                if (snap.exists()) {
                    val name = snap.str("name")
                    if (name.isNotEmpty()) store.userName = name
                    val list = ArrayList<Partner>()
                    for (c in snap.child("stats").children) {
                        val key = c.key ?: continue
                        list.add(
                            Partner(
                                key,
                                c.child("name").getValue(String::class.java) ?: "Гость",
                                c.child("ms").getValue(Long::class.java) ?: 0L,
                                c.child("last").getValue(Long::class.java) ?: 0L
                            )
                        )
                    }
                    store.replaceStats(snap.child("totalMs").getValue(Long::class.java) ?: 0L, list)
                    store.userName // если имени в облаке не было — берём из Google
                    Profiles.restoreMine(
                        app,
                        snap.str("avatarUrl"), snap.str("avatar"),
                        snap.str("bannerUrl"), snap.str("banner")
                    ) { done() }
                } else {
                    store.userName
                    Profiles.publishMine(app)
                    done()
                }
            }
        )
    }
}
