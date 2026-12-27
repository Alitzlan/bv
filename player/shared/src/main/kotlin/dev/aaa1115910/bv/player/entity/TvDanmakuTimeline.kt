package dev.aaa1115910.bv.player.entity

import dev.aaa1115910.biliapi.http.entity.danmaku.DanmakuData

/** Compact TV feed. Do the sort and burst filtering once, off the playback thread. */
class TvDanmakuTimeline private constructor(val cues: List<Cue>) {
    class Cue(
        val startMs: Long,
        val type: DanmakuType,
        val text: String,
        val size: Int,
        val color: Int
    ) {
        val durationMs = if (type == DanmakuType.Rolling) WINDOW_MS else 4_000L
    }

    /** Include all cues at the boundary, even when many have identical timestamps. */
    fun firstVisibleIndex(positionMs: Long): Int {
        var low = 0
        var high = cues.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs + WINDOW_MS <= positionMs) low = mid + 1 else high = mid
        }
        return low
    }

    companion object {
        const val WINDOW_MS = 6_000L
        const val MAX_LANES = 12

        fun from(items: List<DanmakuData>): TvDanmakuTimeline {
            val cues = ArrayList<Cue>()
            // Separate quotas keep top/bottom comments available when scrolling text is hidden.
            val counts = IntArray(DanmakuType.entries.size)
            val seen = HashSet<String>()
            var second = -1L
            for (item in items.sortedBy { it.time }) {
                if (!item.time.isFinite() || item.time < 0 || item.time > Int.MAX_VALUE) continue
                val start = (item.time * 1000.0 + 0.5).toLong()
                if (second != start / 1000) {
                    second = start / 1000
                    counts.fill(0)
                    seen.clear()
                }
                val type = when (item.type) {
                    1, 2, 3, 6 -> DanmakuType.Rolling
                    4 -> DanmakuType.Bottom
                    5 -> DanmakuType.Top
                    else -> continue // Advanced/script payloads are not plain text.
                }
                val limit = if (type == DanmakuType.Rolling) 5 else 2
                if (counts[type.ordinal] >= limit) continue
                val text = item.text.trim()
                if (text.length !in 1..120 || !seen.add(text)) continue
                counts[type.ordinal]++
                cues.add(Cue(start, type, text, item.size.coerceIn(16, 36), item.color))
            }
            return TvDanmakuTimeline(cues)
        }
    }
}
