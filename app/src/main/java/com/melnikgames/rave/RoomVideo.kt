package com.melnikgames.rave
object RoomVideo {
    fun matches(
        size: Number,
        durationMs: Number,
        hash: String,
        roomSize: Long,
        roomDurationMs: Number,
        roomHash: String
    ): Boolean {
        if (roomSize <= 0L) return hash == roomHash
        val dd = durationMs.toLong() - roomDurationMs.toLong()
        return size.toLong() == roomSize && dd >= -1000L && dd <= 1000L
    }
}
