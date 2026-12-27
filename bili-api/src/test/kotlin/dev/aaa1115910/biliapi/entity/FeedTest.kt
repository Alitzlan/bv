package dev.aaa1115910.biliapi.entity

import dev.aaa1115910.biliapi.entity.ugc.UgcItem
import dev.aaa1115910.biliapi.http.entity.home.RcmdIndexData
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class FeedTest {
    @Test
    fun existingPreferencesWinOverTheAppDefault() {
        assertEquals(ApiType.App, ApiType.fromPreference(null))
        assertEquals(ApiType.App, ApiType.fromPreference(-1))
        assertEquals(ApiType.Web, ApiType.fromPreference(0))
        assertEquals(ApiType.App, ApiType.fromPreference(1))
    }

    @Test
    fun mixedAppCardsDoNotRequireUnusedMetadata() {
        val feed = Json { ignoreUnknownKeys = true }.decodeFromString<RcmdIndexData>(
            """{"config":{},"items":[{"card_goto":"ad"},{"card_goto":"av"},
                {"card_goto":"av","args":{"aid":7,"up_name":"A"},"title":"one",
                 "cover_left_text_1":"1.2万","cover_right_text":"1:02:03","idx":32},
                {"card_goto":"av","param":"8","title":"two","cover_right_text":"直播"}]}"""
        )
        val videos = feed.items.mapNotNull { UgcItem.fromRcmdItem(it) }
        assertEquals(listOf(7L, 8L), videos.map { it.aid })
        assertEquals(12000, videos.first().play)
        assertEquals(3723, videos.first().duration)
        assertEquals(0, videos.last().duration)
    }
}
