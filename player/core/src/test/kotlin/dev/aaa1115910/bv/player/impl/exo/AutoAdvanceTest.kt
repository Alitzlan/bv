package dev.aaa1115910.bv.player.impl.exo

import dev.aaa1115910.biliapi.entity.DashVideo
import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.bv.player.entity.VideoListPart
import dev.aaa1115910.bv.player.entity.VideoListUgcEpisodeTitle
import dev.aaa1115910.bv.player.forAutoAdvance
import dev.aaa1115910.bv.player.nextEpisode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AutoAdvanceTest {
    private val first = VideoListPart(1, 10, title = "First", index = 0)
    private val last = VideoListPart(2, 20, title = "Last", index = 1)
    private val list = listOf(first, VideoListUgcEpisodeTitle(1, "Section"), first.copy(cid = 0), last)
    private val empty = PlayData(emptyList(), emptyList())
    private val track = DashVideo(32, "", 1, 7, 852, 480, "25", emptyList())

    @Test
    fun sequentialStopsAtEndAndIgnoresHeadersAndPlaceholders() {
        assertEquals(last, nextEpisode(list, 1, 10, false))
        assertNull(nextEpisode(list, 2, 20, false))
        assertNull(nextEpisode(list, 3, 10, true))
        assertEquals(first, nextEpisode(list, 2, 20, true))
    }

    @Test
    fun emptyUnavailableOrUnknownTracksDoNotReplaceFinishedEpisode() {
        assertNull(empty.forAutoAdvance())
        assertNull(empty.copy(dashVideos = listOf(track)).forAutoAdvance())
        val valid = track.copy(baseUrl = "https://example.invalid/video")
        assertNull(empty.copy(dashVideos = listOf(valid.copy(quality = -1))).forAutoAdvance())
        assertNull(empty.copy(dashVideos = listOf(valid), needPay = true).forAutoAdvance())
    }

    @Test
    fun backupUrlsArePlayableAndBadTracksAreRemoved() {
        val backup = track.copy(backUrl = listOf("https://example.invalid/video"))
        val data = empty.copy(dashVideos = listOf(track, backup))
        assertEquals(listOf(backup), data.forAutoAdvance()?.dashVideos)
    }
}
