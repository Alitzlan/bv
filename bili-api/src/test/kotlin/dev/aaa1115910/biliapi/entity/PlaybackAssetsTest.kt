package dev.aaa1115910.biliapi.entity

import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMask
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMaskType
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMobMaskFrame
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuWebMaskFrame
import dev.aaa1115910.biliapi.entity.video.VideoShot
import dev.aaa1115910.biliapi.http.entity.danmaku.DanmakuXml
import com.sun.net.httpserver.HttpServer
import dev.aaa1115910.biliapi.http.streamAsset
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import dev.aaa1115910.biliapi.repositories.loadSeekPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackAssetsTest {
    @Test
    fun appSegmentMp4KeepsEmbeddedAudioAndActualDuration() {
        val reply = bilibili.app.playerunite.v1.playViewUniteReply {
            vodInfo = bilibili.playershared.vodInfo {
                format = "mp4"
                videoCodecid = 7
                timelength = 4_137_795L
                streamList += bilibili.playershared.stream {
                    streamInfo = bilibili.playershared.streamInfo { quality = 112 }
                }
                streamList += bilibili.playershared.stream {
                    streamInfo = bilibili.playershared.streamInfo { quality = 64 }
                    segmentVideo = bilibili.playershared.segmentVideo {
                        segment += bilibili.playershared.responseUrl {
                            url = "https://example.invalid/video.mp4"
                            backupUrl += "https://backup.invalid/video.mp4"
                            length = 999_991L
                        }
                    }
                }
            }
        }
        val data = PlayData.fromPlayViewUniteReply(reply)
        val track = (data + data).dashVideos.single()
        assertTrue(track.muxed)
        assertEquals(64, track.quality)
        assertEquals(7, track.codecId)
        assertEquals(999_991L, track.partialDurationMs)
        assertEquals(listOf("https://backup.invalid/video.mp4"), track.backUrl)
        assertTrue(data.dashAudios.isEmpty())
    }

    @Test
    fun webMp4RespectsPreviewAndDoesNotMistakeSegmentsForMirrors() {
        val file = dev.aaa1115910.biliapi.http.entity.video.Durl(
            1, 99_900, 12345, "", "", "https://example.invalid/video.mp4"
        )
        val response = dev.aaa1115910.biliapi.http.entity.video.PlayUrlData(
            from = "", result = "", message = "", quality = 32, format = "mp4",
            timeLength = 100_000, acceptFormat = "mp4", videoCodecId = 7,
            seekParam = "start", seekType = "second", durl = listOf(file)
        )
        val track = PlayData.fromPlayUrlData(response).dashVideos.single()
        assertTrue(track.muxed)
        assertNull(track.partialDurationMs)
        assertTrue(PlayData.fromPlayUrlData(response.copy(isPreview = 1)).needPay)
        assertTrue(PlayData.fromPlayUrlData(response.copy(isDrm = true)).dashVideos.isEmpty())
        assertTrue(PlayData.fromPlayUrlData(response.copy(
            durl = listOf(file, file.copy(order = 2))
        )).dashVideos.isEmpty())
    }

    @Test
    fun rejectedOrEmptyAppPreviewFallsBackToWeb() = runBlocking {
        val shot = VideoShot(listOf(0u, 7u, 13u), listOf("sheet"), 10, 10, 160, 90)
        for (failure in listOf(false, true)) {
            val calls = mutableListOf<ApiType>()
            val result = loadSeekPreview(ApiType.App) {
                calls.add(it)
                if (it == ApiType.Web) shot else if (failure) error("-400") else null
            }
            assertEquals(listOf(ApiType.App, ApiType.Web), calls)
            assertEquals(VideoShot.Tile("sheet", 0, 0), result?.tileAt(6))
            assertEquals(VideoShot.Tile("sheet", 1, 0), result?.tileAt(7))
        }
    }

    @Test
    fun successfulPreviewOrCancellationNeverStartsAnotherRequest() = runBlocking {
        val shot = VideoShot(listOf(0u), listOf("sheet"), 10, 10, 160, 90)
        for (api in ApiType.entries) {
            val calls = mutableListOf<ApiType>()
            assertEquals(shot, loadSeekPreview(api) { calls.add(it); shot })
            assertEquals(listOf(api), calls)
        }
        val calls = mutableListOf<ApiType>()
        val failure = assertFails {
            loadSeekPreview(ApiType.App) { calls.add(it); throw CancellationException() }
        }
        assertIs<CancellationException>(failure)
        assertEquals(listOf(ApiType.App), calls)
    }

    @Test
    fun chunkedAssetsRespectByteBudget() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val data = ByteArray(40_000) { it.toByte() }
        server.createContext("/asset") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(data) }
        }
        server.createContext("/failure") { exchange ->
            exchange.sendResponseHeaders(503, -1)
            exchange.close()
        }
        server.start()
        try {
            HttpClient(OkHttp).use { client ->
                val base = "http://127.0.0.1:${server.address.port}"
                val output = ByteArrayOutputStream()
                assertFails { client.streamAsset("$base/asset", output, data.size - 1) }
                assertTrue(output.size() < data.size)
                output.reset()
                assertFails { client.streamAsset("$base/failure", output, data.size) }
                assertEquals(0, output.size())
                client.streamAsset("$base/asset", output, data.size)
                assertTrue(output.toByteArray().contentEquals(data))
            }
        } finally {
            server.stop(0)
        }
    }

    private fun fixture(kind: String) =
        File(javaClass.getResource("/3540266_25_2.exp.$kind")!!.toURI())

    @Test
    fun onlyRequestedSegmentsInflate() {
        val binary = fixture("mobmask").readBytes()
        val index = ByteBuffer.wrap(binary)
        val secondOffset = index.getLong(40).toInt()
        binary[secondOffset] = 0
        val segments = DanmakuMask.fromBinary(binary, DanmakuMaskType.MobMask).segments
        assertEquals(14, segments.size)
        val first = segments.first().frames
        assertEquals(249, first.size)
        assertEquals(7200, assertIs<DanmakuMobMaskFrame>(first.first()).image.size)
        assertEquals(segments[1].range.first - 1, first.last().range.last)
        assertFails { segments[1].frames }
        assertTrue(segments[2].frames.isNotEmpty())
    }

    @Test
    fun realMaskPlaybackAndSeeksStayWithinOneSegment() {
        for (type in DanmakuMaskType.entries) {
            val file = fixture(type.name.lowercase())
            val segments = DanmakuMask.fromFile(file, type).segments
            repeat(3) {
                for (segment in segments + segments.reversed()) {
                    val frames = segment.frames
                    assertEquals(segment.range.first, frames.first().range.first)
                    assertEquals(segment.range.last, frames.last().range.last)
                    if (type == DanmakuMaskType.WebMask) {
                        assertTrue(assertIs<DanmakuWebMaskFrame>(frames.first()).svg.contains("<svg"))
                    }
                }
            }
        }
    }

    @Test
    fun malformedIndexIsRejectedBeforeAllocating() {
        val bytes = fixture("webmask").readBytes()
        ByteBuffer.wrap(bytes).putInt(12, Int.MAX_VALUE)
        assertFails { DanmakuMask.fromBinary(bytes, DanmakuMaskType.WebMask) }
    }

    @Test
    fun seeksSelectTheRightSheetAndRejectMissingTiles() {
        val shot = VideoShot(List(12) { it.toUShort() }, listOf("a", "b"), 2, 2, 160, 90)
        assertEquals(VideoShot.Tile("a", 0, 0), shot.tileAt(-1))
        assertEquals(VideoShot.Tile("a", 1, 1), shot.tileAt(3))
        assertEquals(VideoShot.Tile("b", 0, 0), shot.tileAt(4))
        assertNull(shot.tileAt(100_000))
        assertNull(shot.copy(imageCountX = 0).tileAt(0))
        assertNull(shot.copy(times = emptyList()).tileAt(0))
    }

    @Test
    fun streamingDanmakuSkipsBadRowsAndCapsLargeFeeds() {
        val row = "<d p=\"1,1,25,16777215,0,0,hash,123,1\">A&amp;B</d>"
        val xml = "<i><chatid>123</chatid><d p=\"broken\">skip</d>" + row.repeat(13_000) + "</i>"
        val data = DanmakuXml.parse(xml.byteInputStream())
        assertEquals(123L, data.chatId)
        assertEquals(12_000, data.data.size)
        assertEquals("A&B", data.data.first().text)
    }
}
