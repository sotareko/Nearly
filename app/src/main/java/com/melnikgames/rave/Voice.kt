package com.melnikgames.rave

import android.content.Context

/** Голосовой чат временно отключён. Вернуть: bash disable_voice.sh --restore */
object VoiceConfig {
    const val ENABLED = false
    const val MAX_USERS = 6
}

object Voice {
    class Peer(val uid: String) {
        var muted = false
        var connected = false
    }

    val peers = LinkedHashMap<String, Peer>()
    var roomId: String? = null
    var joined = false
    var starting = false
    var muted = false
        private set
    var speaker = true
        private set

    fun addListener(l: () -> Unit) {}
    fun removeListener(l: () -> Unit) {}
    fun isSpeaking(p: Peer): Boolean = false
    fun isMeSpeaking(): Boolean = false
    fun setUiActive(on: Boolean) {}
    fun join(ctx: Context, room: String, uid: String, onError: (String) -> Unit) {
        onError("Голосовой чат временно отключён")
    }
    fun leave() {}
    fun setMuted(m: Boolean) {}
    fun setSpeaker(on: Boolean) {}
}
