package com.melnikgames.rave
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.melnikgames.rave.databinding.ActivityImportBinding
class ImportActivity : BaseActivity() {
    override val newYearScreen: Boolean get() = true // NY-THEME
    private lateinit var b: ActivityImportBinding
    private lateinit var store: Store
    private lateinit var anim: ImportAnimator
    private var video: VideoInfo? = null
    companion object {
        private const val REQ_PICK = 1001
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SelectionMenu.attach(this)
        b = ActivityImportBinding.inflate(layoutInflater)
        setContentView(b.root)
        enterEdgeToEdge()
        store = Store(this)
        anim = ImportAnimator(b)
        if (savedInstanceState == null) anim.playIntro()
        savedInstanceState?.getParcelable<Intent>("video")?.getVideo()?.let { v ->
            video = v
            showVideo(v, animate = false)
        }
        b.btnBack.setOnClickListener { finish() }
        b.btnPick.setOnClickListener { pick() }
        b.cardPick.setOnClickListener { pick() }
        Twitch.addButton(this, b.cardPick)
        YouTube.addButton(this, b.cardPick)
        b.btnNext.setOnClickListener {
            video?.let { v ->
                openScreen(Intent(this, CreateRoomActivity::class.java).putVideo(v))
            }
        }
    }
    override fun onStart() {
        super.onStart()
        anim.onStart()
    }
    override fun onStop() {
        super.onStop()
        anim.onStop()
    }
    override fun onDestroy() {
        anim.release()
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        video?.let { outState.putParcelable("video", Intent().putVideo(it)) }
    }
    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_PICK)
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Util.persist(this, uri)
        Util.readVideoInfoAsync(this, uri) { info ->
            store.addRecent(info)
            if (isFinishing || isDestroyed) return@readVideoInfoAsync
            video = info
            showVideo(info, animate = true)
            if (info.durationMs <= 0) toast("Не удалось определить длительность видео")
        }
    }
    private fun showVideo(v: VideoInfo, animate: Boolean) {
        val firstShow = b.cardInfo.visibility != View.VISIBLE
        b.cardInfo.visibility = View.VISIBLE
        b.txtVideoName.text = v.name
        b.txtVideoInfo.text = Util.formatTime(v.durationMs) + " · " + Util.formatSize(v.size)
        b.btnNext.isEnabled = true
        b.btnPick.text = getString(R.string.change_video)
        if (animate) {
            if (firstShow) {
                b.cardInfo.alpha = 0f
                b.cardInfo.translationY = 30f * resources.displayMetrics.density
                b.cardInfo.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(400)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            b.btnNext.animate().alpha(1f).setDuration(300).start()
        } else {
            b.btnNext.alpha = 1f
        }
        anim.onVideoSelected(celebrate = animate)
    }
}
