package dev.aaa1115910.bv.player.impl.exo

/** Retry budgets are per interruption, not per READY event or per episode. */
internal class PlaybackRecovery {
    var networkAttempts = 0
        private set
    var decoderAttempts = 0
        private set
    private var lastPosition = -1L
    private var lastBuffer = -1L
    private var stalledSince = 0L
    private var playingSince: Long? = null

    fun reset() {
        networkAttempts = 0
        decoderAttempts = 0
        interrupt()
    }

    fun interrupt() {
        playingSince = null
        lastPosition = -1
        lastBuffer = -1
    }

    fun nextDelayMs(decoder: Boolean): Long? {
        interrupt()
        if (decoder) {
            if (decoderAttempts >= 2) return null
            decoderAttempts++
            return 0
        }
        if (networkAttempts >= 6) return null
        return 1_000L shl (networkAttempts++).coerceAtMost(3)
    }

    /** Reset the budget only after 15s of real progress. Buffer growth counts only while buffering. */
    fun stalled(now: Long, position: Long, buffered: Long, playing: Boolean): Boolean {
        if (lastPosition < 0 || position != lastPosition || (!playing && buffered > lastBuffer)) {
            stalledSince = now
        }
        if (!playing || position <= lastPosition) {
            playingSince = null
        } else {
            val since = playingSince ?: now.also { playingSince = it }
            if (now - since >= 15_000) {
                networkAttempts = 0
                decoderAttempts = 0
            }
        }
        lastPosition = position
        lastBuffer = buffered
        return now - stalledSince >= 25_000
    }
}

internal fun playbackBufferBytes(heapBytes: Long, lowRam: Boolean): Int {
    val mib = 1024 * 1024
    // Leave room for Compose, the audio track, images, and vendor decoder allocations.
    return (heapBytes / 6).coerceIn(6L * mib, (if (lowRam) 12L else 32L) * mib).toInt()
}
