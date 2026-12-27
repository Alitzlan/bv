package dev.aaa1115910.bv.player.impl.exo

import dev.aaa1115910.biliapi.http.entity.danmaku.DanmakuData
import dev.aaa1115910.bv.player.entity.DanmakuType
import dev.aaa1115910.bv.player.entity.TvDanmakuTimeline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TvDanmakuTimelineTest {
    private fun item(t: Float, text: String, type: Int = 1) =
        DanmakuData(t, type, 25, 0xffffff, 0, 0, "", 0L, 0, text)

    @Test
    fun burstPreservesFixedCommentsAndDropsInvalidPayloads() {
        val items = List(12_000) { item(2f, "comment $it") } + listOf(
            item(1f, "   "), item(-1f, "invalid"), item(Float.NaN, "invalid"),
            item(0f, "x".repeat(121)), item(1f, "script", 7),
            item(2f, "bottom", 4), item(2f, "top", 5), item(2f, "top", 5)
        )
        val cues = TvDanmakuTimeline.from(items).cues
        assertEquals(7, cues.size)
        assertEquals(DanmakuType.Bottom, cues[5].type)
        assertEquals(DanmakuType.Top, cues[6].type)
    }

    @Test
    fun seeksIncludeEveryCueAtSameTimestampUntilExpired() {
        val timeline = TvDanmakuTimeline.from(
            listOf(item(30f, "end"), item(4f, "a"), item(4f, "b"), item(0f, "start"))
        )
        assertEquals(listOf("start", "a", "b", "end"), timeline.cues.map { it.text })
        assertEquals(1, timeline.firstVisibleIndex(9_999))
        assertEquals(3, timeline.firstVisibleIndex(10_000))
        assertEquals(4, timeline.firstVisibleIndex(36_000))
        assertEquals(0, timeline.firstVisibleIndex(2_000))
        assertTrue(TvDanmakuTimeline.from(emptyList()).cues.isEmpty())
    }
}
