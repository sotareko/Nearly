package com.melnikgames.ravechat

data class ChatItem(
    val uid: String,
    val name: String,
    val last: String,
    val ts: Long,
    val from: String
)

data class Msg(
    val id: String,
    val uid: String,
    val text: String,
    val ts: Long,
    val photoUrl: String? = null,
    val photoB64: String? = null
) {
    val hasPhoto: Boolean get() = !photoUrl.isNullOrEmpty() || !photoB64.isNullOrEmpty()
}
