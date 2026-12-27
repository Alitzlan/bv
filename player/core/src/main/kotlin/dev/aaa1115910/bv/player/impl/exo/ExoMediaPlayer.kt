package dev.aaa1115910.bv.player.impl.exo

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import dev.aaa1115910.bv.player.AbstractVideoPlayer
import dev.aaa1115910.bv.player.OkHttpUtil
import dev.aaa1115910.bv.player.PlaybackUrls
import dev.aaa1115910.bv.player.VideoPlayerOptions
import dev.aaa1115910.bv.util.formatHourMinSec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

@OptIn(UnstableApi::class)
class ExoMediaPlayer(
    private val context: Context,
    private val options: VideoPlayerOptions
) : AbstractVideoPlayer(), Player.Listener {
    private val scope = MainScope()
    private val recovery = PlaybackRecovery()
    private var retry: Job? = null
    private var watchdog: Job? = null
    private var urls: PlaybackUrls? = null
    private var refreshUrls: (suspend () -> PlaybackUrls)? = null
    private var failed = false
    private var isReleased = false
    private val bufferBytes = playbackBufferBytes(
        Runtime.getRuntime().maxMemory(),
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    )

    var mPlayer: ExoPlayer? = null
        private set

    /**
     * Incremented whenever the internal ExoPlayer instance is replaced.
     * Compose reads this value to detach the old PlayerView and bind the new player immediately.
     */
    var playerGeneration by mutableIntStateOf(0)
        private set

    private var mMediaSource: MediaSource? = null
    override var playRequested by mutableStateOf(true)
        private set

    @OptIn(UnstableApi::class)
    private val dataSourceFactory =
        OkHttpDataSource.Factory(OkHttpUtil.generateCustomSslOkHttpClient(context)).apply {
            options.userAgent?.let { setUserAgent(it) }
            options.referer?.let { setDefaultRequestProperties(mapOf("referer" to it)) }
        }

    init {
        initPlayer()
    }

    @OptIn(UnstableApi::class)
    override fun initPlayer() {
        if (isReleased || mPlayer != null) return
        val renderersFactory = DefaultRenderersFactory(context).apply {
            setEnableDecoderFallback(true)
            setExtensionRendererMode(
                when (options.enableFfmpegAudioRenderer) {
                    true -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                    false -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                }
            )
        }
        mPlayer = ExoPlayer
            .Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(8_000, 25_000, 1_200, 3_500)
                    .setTargetBufferBytes(bufferBytes)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .setBackBuffer(0, false)
                    .build()
            )
            .setSeekForwardIncrementMs(1000 * 10)
            .setSeekBackIncrementMs(1000 * 5)
            .build()
            .apply {
                playWhenReady = playRequested
                addListener(this@ExoMediaPlayer)
            }
        playerGeneration++
    }

    @OptIn(UnstableApi::class)
    override fun setHeader(headers: Map<String, String>) {

    }

    @OptIn(UnstableApi::class)
    override fun playUrl(videoUrl: String?, audioUrl: String?) {
        setSource(PlaybackUrls(listOfNotNull(videoUrl), listOfNotNull(audioUrl)), null)
    }

    override fun setStreams(urls: PlaybackUrls, refresh: suspend () -> PlaybackUrls) {
        setSource(urls, refresh)
    }

    private fun setSource(streams: PlaybackUrls, refresh: (suspend () -> PlaybackUrls)?) {
        if (isReleased) return
        cancelRecovery()
        // Do not retain vendor codec and surface buffers across episodes on Android TV.
        if (mMediaSource != null) recreateInternalPlayer()
        urls = streams
        refreshUrls = refresh
        val (video, audio) = streams.at(0)
        mMediaSource = buildMediaSource(video, audio)
    }

    private fun buildMediaSource(videoUrl: String?, audioUrl: String?): MediaSource {
        val videoMediaSource = videoUrl?.let {
            ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(it))
        }
        val audioMediaSource = audioUrl?.let {
            ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(it))
        }

        val mediaSources = listOfNotNull(videoMediaSource, audioMediaSource)
        require(mediaSources.isNotEmpty()) { "At least one media URL is required" }
        return MergingMediaSource(*mediaSources.toTypedArray())
    }

    @OptIn(UnstableApi::class)
    override fun prepare() {
        if (isReleased) return
        val player = checkNotNull(mPlayer) { "Player has been released" }
        val mediaSource = checkNotNull(mMediaSource) { "Media source has not been configured" }
        player.setMediaSource(mediaSource)
        player.playWhenReady = playRequested
        player.prepare()
        monitor()
    }

    override fun start() {
        if (isReleased) return
        playRequested = true
        if (failed && urls != null) {
            recovery.reset()
            recover(IOException("Manual retry"), decoder = false, refresh = true)
        } else {
            if (mPlayer?.playbackState == Player.STATE_ENDED) seekTo(0)
            mPlayer?.play()
        }
    }

    override fun pause() {
        playRequested = false
        recovery.interrupt()
        mPlayer?.pause()
    }

    private fun cancelRecovery() {
        retry?.cancel()
        retry = null
        watchdog?.cancel()
        watchdog = null
        failed = false
        recovery.reset()
    }

    override fun stop() {
        playRequested = false
        cancelRecovery()
        urls = null
        refreshUrls = null
        mPlayer?.stop()
        mPlayer?.clearMediaItems()
    }

    override fun reset() {
        if (isReleased) return
        stop()
        recreateInternalPlayer()
    }

    override val isPlaying: Boolean
        get() = !isReleased && mPlayer?.isPlaying == true

    override fun seekTo(time: Long) {
        recovery.interrupt()
        mPlayer?.seekTo(time.coerceAtLeast(0))
    }

    override fun release() {
        if (isReleased) return
        isReleased = true
        playRequested = false
        cancelRecovery()
        scope.cancel()
        urls = null
        refreshUrls = null
        releaseInternalPlayer()
        mPlayerEventListener = null
    }

    private fun recreateInternalPlayer() {
        releaseInternalPlayer()
        initPlayer()
    }

    private fun releaseInternalPlayer() {
        val player = mPlayer
        mPlayer = null
        mMediaSource = null
        if (player != null) {
            runCatching { player.removeListener(this) }
            runCatching { player.stop() }
            runCatching { player.clearMediaItems() }
            runCatching { player.release() }
        }
    }

    override val currentPosition: Long
        get() = mPlayer?.currentPosition ?: 0
    override val duration: Long
        get() = mPlayer?.duration ?: 0
    override val bufferedPercentage: Int
        get() = mPlayer?.bufferedPercentage ?: 0

    override fun setOptions() {
        start()
    }

    override var speed: Float
        get() = mPlayer?.playbackParameters?.speed ?: 1f
        set(value) {
            if (!isReleased) mPlayer?.setPlaybackSpeed(value)
        }
    override val tcpSpeed: Long
        get() = 0L

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (isReleased) return
        when (playbackState) {
            Player.STATE_IDLE -> mPlayerEventListener?.onIdle()
            Player.STATE_BUFFERING -> mPlayerEventListener?.onBuffering()
            Player.STATE_READY -> {
                mPlayerEventListener?.onReady()
            }
            Player.STATE_ENDED -> {
                playRequested = false
                mPlayerEventListener?.onEnd()
            }
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isReleased) return
        if (isPlaying) {
            mPlayerEventListener?.onPlay()
        } else {
            mPlayerEventListener?.onPause()
        }
    }

    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
        if (!isReleased) mPlayerEventListener?.onSeekBack(seekBackIncrementMs)
    }

    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
        if (!isReleased) mPlayerEventListener?.onSeekForward(seekForwardIncrementMs)
    }

    override val debugInfo: String
        get() {
            return """
                player: ${androidx.media3.common.MediaLibraryInfo.VERSION_SLASHY}
                time: ${currentPosition.formatHourMinSec()} / ${duration.formatHourMinSec()}
                buffered: $bufferedPercentage%
                resolution: ${mPlayer?.videoSize?.width} x ${mPlayer?.videoSize?.height}
                audio: ${mPlayer?.audioFormat?.bitrate ?: 0} kbps
                video codec: ${mPlayer?.videoFormat?.sampleMimeType ?: "null"}
                audio codec: ${mPlayer?.audioFormat?.sampleMimeType ?: "null"} (${getAudioRendererName()})
                buffer target: ${bufferBytes / 1024 / 1024} MiB, network retries: ${recovery.networkAttempts}, decoder retries: ${recovery.decoderAttempts}
            """.trimIndent()
        }

    private fun getAudioRendererName(): String {
        val rendererCount = mPlayer?.rendererCount ?: return "UnknownRenderer"
        for (i in 0 until rendererCount) {
            val renderer = mPlayer!!.getRenderer(i)
            if (renderer.trackType == C.TRACK_TYPE_AUDIO && renderer.state == Renderer.STATE_STARTED) {
                return renderer.name
            }
        }
        return "UnknownRenderer"
    }

    override val videoWidth: Int
        get() = mPlayer?.videoSize?.width ?: 0
    override val videoHeight: Int
        get() = mPlayer?.videoSize?.height ?: 0

    override fun onPlayerError(error: PlaybackException) {
        if (isReleased || urls == null) return
        val status = generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        when {
            isInvalidNalLengthError(error) ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
                recover(error, decoder = true)
            status != null && (status in listOf(401, 403, 404, 410, 416)) ->
                recover(error, refresh = true)
            status != null && status < 500 && status != 408 && status != 429 -> fail(error)
            error.errorCode in listOf(
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
            ) -> recover(error)
            else -> fail(error)
        }
    }

    private fun monitor() {
        watchdog?.cancel()
        watchdog = scope.launch {
            while (true) {
                delay(1_000)
                val player = mPlayer ?: break
                if (!playRequested || retry != null || failed ||
                    (!player.isPlaying && player.playbackState != Player.STATE_BUFFERING)
                ) {
                    recovery.interrupt()
                    continue
                }
                if (recovery.stalled(SystemClock.elapsedRealtime(), player.currentPosition,
                        player.bufferedPosition, player.isPlaying)
                ) {
                    recover(IOException("播放进度长时间未更新"), decoder = player.isPlaying)
                }
            }
        }
    }

    private fun fail(error: Exception) {
        retry?.cancel()
        retry = null
        failed = true
        playRequested = false
        mPlayer?.pause()
        mPlayerEventListener?.onError(error)
    }

    private fun recover(error: Exception, decoder: Boolean = false, refresh: Boolean = false) {
        if (retry != null || urls == null || isReleased) return
        val wait = recovery.nextDelayMs(decoder) ?: return fail(error)
        failed = false
        mPlayerEventListener?.onBuffering()
        // Dispatch outside Player.Listener. Never replace a player during its event delivery.
        retry = scope.launch {
            val player = mPlayer ?: return@launch
            player.stop()
            delay(wait)
            val network = context.getSystemService(ConnectivityManager::class.java)
            while (!playRequested || (!decoder && network != null && network.activeNetwork == null)) {
                delay(1_000)
            }
            val attempt = recovery.networkAttempts
            val refreshSource = refreshUrls
            if (!decoder && refreshSource != null && (refresh || attempt == 2 || attempt == 5)) {
                try {
                    val fresh = withTimeoutOrNull(15_000) { refreshSource() }
                    ensureActive()
                    if (fresh != null) urls = fresh
                } catch (_: CancellationException) {
                    ensureActive()
                } catch (_: Exception) {
                    // The playback API may still be unreachable. Keep the remaining CDN options.
                }
            }
            ensureActive()
            val (video, audio) = checkNotNull(urls).at(attempt)
            val position = (player.currentPosition - if (decoder) 3_000 else 0).coerceAtLeast(0)
            val speed = player.playbackParameters
            retry = null
            try {
                if (decoder && recovery.decoderAttempts == 2) recreateInternalPlayer()
                val source = buildMediaSource(video, audio)
                mMediaSource = source
                checkNotNull(mPlayer).run {
                    setMediaSource(source, position)
                    playbackParameters = speed
                    playWhenReady = playRequested
                    prepare()
                }
            } catch (failure: Exception) {
                fail(failure)
            }
        }
    }

    private fun isInvalidNalLengthError(error: PlaybackException): Boolean {
        var throwable: Throwable? = error
        while (throwable != null) {
            val message = throwable.message.orEmpty()
            if (message.contains("Invalid NAL length", ignoreCase = true) ||
                message.contains("contentIsMalformed=true", ignoreCase = true)
            ) {
                return true
            }
            throwable = throwable.cause
        }
        return false
    }
}
