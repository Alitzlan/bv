package dev.aaa1115910.bv.player.impl.exo

import android.os.Debug
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.PlaceholderSurface
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.PlaybackException
import androidx.test.platform.app.InstrumentationRegistry
import dev.aaa1115910.bv.player.PlaybackUrls
import dev.aaa1115910.bv.player.VideoPlayerOptions
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Loopback only. The MP4 fixture is 24s of silent, generated ffmpeg testsrc at 96x54. */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = MockWebServer()
    private lateinit var player: ExoMediaPlayer
    private lateinit var surface: Surface
    private val interrupted = AtomicInteger()
    private val refreshes = AtomicInteger()
    private lateinit var stream: PlaybackUrls

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync { block() }

    @Before
    fun start() {
        val data = instrumentation.context.assets.open("testsrc.mp4").use { it.readBytes() }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/offline") return MockResponse().setResponseCode(503)
                if (request.path == "/interrupted" && interrupted.getAndIncrement() == 0) {
                    return MockResponse().setHeader("Content-Type", "video/mp4")
                        .setBody(Buffer().write(data))
                        .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                }
                if (request.path == "/expired") return MockResponse().setResponseCode(403)
                val offset = request.getHeader("Range")?.substringAfter("=")
                    ?.substringBefore("-")?.toIntOrNull() ?: 0
                val response = MockResponse().setHeader("Content-Type", "video/mp4")
                    .setHeader("Accept-Ranges", "bytes")
                    .setBody(Buffer().write(data, offset, data.size - offset))
                if (offset > 0) {
                    response.setResponseCode(206)
                    response.setHeader("Content-Range", "bytes $offset-${data.lastIndex}/${data.size}")
                }
                return response
            }
        }
        server.start()
        stream = PlaybackUrls(listOf(server.url("/video").toString()), emptyList())
        main {
            player = ExoMediaPlayer(instrumentation.targetContext, VideoPlayerOptions())
            surface = PlaceholderSurface.newInstance(instrumentation.targetContext, false)
            player.mPlayer!!.setVideoSurface(surface)
        }
    }

    @After
    fun close() {
        main {
            player.release()
            surface.release()
        }
        server.shutdown()
    }

    private fun waitForPlayback(position: Long) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        var playing = false
        while (!playing && SystemClock.elapsedRealtime() < deadline) {
            main { playing = player.isPlaying && player.currentPosition >= position }
            Thread.sleep(100)
        }
        assertTrue("No progress past $position, requests ${server.requestCount}", playing)
    }

    @Test
    fun expiredUrlRefreshesThenResumesAfterInterruption() {
        val expired = PlaybackUrls(listOf(server.url("/expired").toString()), emptyList())
        main {
            player.setStreams(expired) { refreshes.incrementAndGet(); stream }
            player.prepare()
            player.speed = 1.5f
        }
        waitForPlayback(1_000)
        assertEquals(1, refreshes.get())
        main {
            player.seekTo(8_000)
            player.onPlayerError(PlaybackException("network", null,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
            player.pause()
        }
        Thread.sleep(2500)
        main {
            assertFalse(player.isPlaying)
            player.start()
        }
        waitForPlayback(9_000)
        main {
            assertEquals(1.5f, player.speed)
            assertTrue(player.videoWidth > 0)
        }
    }

    @Test
    fun droppedTcpTransferAndUnreachableCdnRecover() {
        val paths = listOf("/offline", "/interrupted").map { server.url(it).toString() }
        main {
            player.setStreams(PlaybackUrls(paths, emptyList())) { stream }
            player.prepare()
        }
        waitForPlayback(2_000)
        assertTrue("Expected a ranged retry after mid-response disconnect", interrupted.get() >= 2)
        waitForPlayback(14_000)
        main { assertTrue((player.mPlayer!!.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 0) }
    }

    @Test
    fun episodeChurnAndContinuousPlayback() {
        val args = InstrumentationRegistry.getArguments()
        val episodes = args.getString("episodes")?.toInt() ?: 8
        val seconds = args.getString("soakSeconds")?.toInt() ?: 5
        fun sample(label: String) {
            val runtime = Runtime.getRuntime()
            val used = (runtime.totalMemory() - runtime.freeMemory()) / 1024
            Log.i("BVPlaybackTest", "$label pssKiB=${Debug.getPss()} heapKiB=$used")
        }
        repeat(episodes) { i ->
            main {
                player.setStreams(stream) { stream }
                player.mPlayer!!.setVideoSurface(surface)
                player.mPlayer!!.repeatMode = Player.REPEAT_MODE_ONE
                player.prepare()
            }
            waitForPlayback(600)
            if (i == 0 || (i + 1) % 5 == 0) sample("episode=${i + 1}")
        }
        val deadline = SystemClock.elapsedRealtime() + seconds * 1_000L
        var frames = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(5_000)
            var count = 0
            main { count = player.mPlayer!!.videoDecoderCounters!!.renderedOutputBufferCount }
            assertTrue("Video stopped rendering $frames -> $count", count > frames)
            frames = count
            sample("frames=$count")
        }
    }

    @Test
    fun switchingAndReleasingCancelPendingRecovery() {
        main {
            player.setStreams(stream) { refreshes.incrementAndGet(); stream }
            player.prepare()
        }
        waitForPlayback(500)
        main {
            val failure = PlaybackException("timeout", null,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            player.onPlayerError(failure)
            player.setStreams(stream) { refreshes.incrementAndGet(); stream }
            player.mPlayer!!.setVideoSurface(surface)
            player.prepare()
        }
        waitForPlayback(1_500)
        main {
            player.onPlayerError(PlaybackException("timeout", null,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
            player.release()
            player.reset()
            player.initPlayer()
            player.start()
        }
        val requests = server.requestCount
        Thread.sleep(2000)
        assertNull(player.mPlayer)
        assertEquals(requests, server.requestCount)
        assertEquals(0, refreshes.get())
    }
}
