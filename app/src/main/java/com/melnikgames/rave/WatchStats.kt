package com.melnikgames.rave
import android.os.SystemClock
internal class WatchStats(private val a: WatchActivity) {
    private val pending = HashMap<String, Long>()
    private var pendingTotal = 0L
    private var lastTickAt = 0L
    private var lastFlushAt = 0L
    fun resetForAttach() {
        lastTickAt = 0L
        lastFlushAt = SystemClock.elapsedRealtime()
    }
    fun accumulateStats() {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastTickAt == 0L) 0L else minOf(now - lastTickAt, 2000L)
        lastTickAt = now
        val p = a.player ?: return
        val others = a.wPresence.onlineOthers
        if (dt > 0 && p.isPlaying && others.isNotEmpty()) {
            pendingTotal += dt
            for (id in others) pending[id] = (pending[id] ?: 0L) + dt
        }
        if (now - lastFlushAt > 10000L) flushStats()
    }
    fun flushStats() {
        lastFlushAt = SystemClock.elapsedRealtime()
        val s = a.store
        if (pendingTotal > 0) {
            s.addTotal(pendingTotal)
            pendingTotal = 0L
        }
        if (pending.isEmpty()) return
        val copy = HashMap<String, Long>(pending)
        pending.clear()
        for ((id, ms) in copy) {
            if (ms <= 0) continue
            Profiles.get(id) { prof ->
                s.addTogether(id, if (prof.name.isNotEmpty()) prof.name else "Гость", ms)
            }
        }
    }
}
