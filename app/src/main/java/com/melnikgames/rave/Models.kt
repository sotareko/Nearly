package com.melnikgames.rave
import android.content.Context
import android.content.Intent
data class VideoInfo(
    val uri: String,
    val name: String,
    val size: Long,
    val durationMs: Long,
    val cloud: Boolean = false
) {
    val hash: String
        get() = Util.sha256("$name|$size|${durationMs / 1000}")
}
data class ChatMessage(
    val id: String,
    val uid: String,
    val name: String,
    val text: String,
    val ts: Long,
    val stickerBase64: String? = null,
    val reactions: Map<String, Long> = emptyMap(),
    val system: Boolean = false,
    val photoBase64: String? = null,
    val replyToId: String? = null,
    val replyToName: String? = null,
    val replyToText: String? = null,
    val photoUrl: String? = null,
    val stickerUrl: String? = null,
    val edited: Long = 0L
)
fun ChatMessage.previewText(ctx: Context): String = when {
    photoBase64 != null || photoUrl != null -> ctx.getString(R.string.photo_label)
    stickerBase64 != null || stickerUrl != null -> ctx.getString(R.string.sticker_label)
    else -> text.take(100)
}
data class RoomState(
    val positionMs: Long,
    val isPlaying: Boolean,
    val updatedAt: Long,
    val updatedBy: String
)
data class RoomMeta(
    val videoHash: String,
    val videoName: String,
    val durationMs: Long,
    val createdBy: String
)
data class Partner(
    val uid: String,
    val name: String,
    val ms: Long,
    val last: Long
)
fun Intent.putVideo(v: VideoInfo): Intent {
    putExtra("v_uri", v.uri)
    putExtra("v_name", v.name)
    putExtra("v_size", v.size)
    putExtra("v_dur", v.durationMs)
    putExtra("v_cloud", v.cloud)
    return this
}
fun Intent.getVideo(): VideoInfo? {
    val uri = getStringExtra("v_uri") ?: return null
    return VideoInfo(
        uri,
        getStringExtra("v_name") ?: "video",
        getLongExtra("v_size", 0L),
        getLongExtra("v_dur", 0L),
        getBooleanExtra("v_cloud", false)
    )
}
