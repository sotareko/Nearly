package com.melnikgames.rave
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import com.melnikgames.rave.WatchActivity.Companion.PHOTO_PICK_TIMEOUT_MS
import com.melnikgames.rave.WatchActivity.Companion.REQUEST_PHOTO
import com.melnikgames.rave.WatchActivity.Companion.STICKER_MAX_BASE64
internal class WatchMedia(private val a: WatchActivity) {
    private val b get() = a.b
    private val handler get() = a.handler
    var pickingPhoto = false
    var photoBtn: ImageButton? = null
    var cropOverlay: ChatCropOverlay? = null
    val pickTimeoutRunnable = Runnable {
        pickingPhoto = false
        if (!a.started) a.detach()
    }
    fun setupPhotoButton() {
        val density = a.resources.displayMetrics.density
        val btn = ImageButton(a)
        btn.setImageResource(R.drawable.ic_chat_photo)
        val pAttr = TypedValue()
        a.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, pAttr, true)
        if (pAttr.resourceId != 0) btn.setBackgroundResource(pAttr.resourceId) else btn.background = null
        btn.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = (10 * density).toInt()
        btn.setPadding(pad, pad, pad, pad)
        btn.contentDescription = a.getString(R.string.send_photo)
        btn.setOnClickListener { openPhotoPicker() }
        photoBtn = btn
    }
    private fun openPhotoPicker() {
        pickingPhoto = true
        handler.removeCallbacks(pickTimeoutRunnable)
        handler.postDelayed(pickTimeoutRunnable, PHOTO_PICK_TIMEOUT_MS)
        try {
            Photos.pick(a, REQUEST_PHOTO, a.getString(R.string.photo_pick_title))
        } catch (e: Exception) {
            pickingPhoto = false
            handler.removeCallbacks(pickTimeoutRunnable)
            a.wToast(a.getString(R.string.photo_failed))
        }
    }
    fun handlePhotoResult(resultCode: Int, data: Intent?) {
        pickingPhoto = false
        handler.removeCallbacks(pickTimeoutRunnable)
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        showPhotoCrop(uri)
    }
    private fun showPhotoCrop(uri: Uri) {
        if (cropOverlay != null) return
        val host = a.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout
        if (host == null) {
            sendCroppedPhoto(uri)
            return
        }
        val ov = ChatCropOverlay(a, b.chatArea, uri) { out ->
            cropOverlay = null
            if (out != null && !a.isFinishing && !a.isDestroyed) sendCroppedPhoto(out)
        }
        cropOverlay = ov
        ov.attachTo(host)
    }
    private fun sendCroppedPhoto(uri: Uri) {
        a.wToast(a.getString(R.string.photo_processing))
        Photos.encodeAsync(a, uri) { base64 ->
            if (a.isFinishing || a.isDestroyed) return@encodeAsync
            if (base64 == null) {
                a.wToast(a.getString(R.string.photo_failed))
            } else {
                sendPhoto(base64)
            }
        }
    }
    fun sendSticker(base64: String) {
        if (a.uid.isEmpty() || base64.isEmpty()) return
        if (base64.length > STICKER_MAX_BASE64) {
            a.wToast(a.getString(R.string.sticker_too_large))
            return
        }
        Uploader.uploadBase64(base64) { url, err ->
            if (a.isFinishing || a.isDestroyed) return@uploadBase64
            if (url == null) {
                StickerLog.fail(a, "Загрузка стикера: " + (err ?: "?"), null)
                return@uploadBase64
            }
            val msg = hashMapOf<String, Any>(
                "uid" to a.uid,
                "name" to a.store.userName.take(60),
                "text" to "",
                "stickerUrl" to url,
                "ts" to com.google.firebase.database.ServerValue.TIMESTAMP
            )
            a.wChat.putReply(msg)
            Fb.room(a.roomId).child("messages").push().setValue(msg)
                .addOnFailureListener { e ->
                    StickerLog.fail(a, "Firebase: стикер не записан в базу", e)
                }
            a.wChat.cancelReply()
        }
    }
    private fun sendPhoto(base64: String) {
        if (a.uid.isEmpty() || base64.isEmpty()) {
            a.wToast(a.getString(R.string.photo_failed))
            return
        }
        Uploader.uploadBase64(base64) { url, err ->
            if (a.isFinishing || a.isDestroyed) return@uploadBase64
            if (url == null) {
                StickerLog.add("photo", "Загрузка фото: " + (err ?: "?"))
                a.wToast(a.getString(R.string.photo_failed))
                return@uploadBase64
            }
            val msg = hashMapOf<String, Any>(
                "uid" to a.uid,
                "name" to a.store.userName.take(60),
                "text" to "",
                "photoUrl" to url,
                "ts" to com.google.firebase.database.ServerValue.TIMESTAMP
            )
            a.wChat.putReply(msg)
            Fb.room(a.roomId).child("messages").push().setValue(msg)
                .addOnFailureListener { a.wToast(a.getString(R.string.photo_failed)) }
            a.wChat.cancelReply()
        }
    }
}
