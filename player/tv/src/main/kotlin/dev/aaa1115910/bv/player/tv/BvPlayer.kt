package dev.aaa1115910.bv.player.tv

import android.os.CountDownTimer
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.tv.material3.Text
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMaskFrame
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMaskSegment
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.bv.player.AbstractVideoPlayer
import dev.aaa1115910.bv.player.TvDanmakuView
import dev.aaa1115910.bv.player.entity.TvDanmakuTimeline
import dev.aaa1115910.bv.player.BvVideoPlayer
import dev.aaa1115910.bv.player.VideoPlayerListener
import dev.aaa1115910.bv.player.entity.Audio
import dev.aaa1115910.bv.player.entity.DanmakuType
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerClockData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerConfigData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerDanmakuMasksData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerDebugInfoData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerHistoryData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerLoadStateData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerLogsData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerSeekData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerStateData
import dev.aaa1115910.bv.player.entity.LocalVideoPlayerVideoInfoData
import dev.aaa1115910.bv.player.entity.PlayMode
import dev.aaa1115910.bv.player.entity.RequestState
import dev.aaa1115910.bv.player.entity.Resolution
import dev.aaa1115910.bv.player.entity.VideoAspectRatio
import dev.aaa1115910.bv.player.entity.VideoCodec
import dev.aaa1115910.bv.player.entity.VideoListItem
import dev.aaa1115910.bv.player.entity.VideoPlayerClockData
import dev.aaa1115910.bv.player.entity.VideoPlayerDebugInfoData
import dev.aaa1115910.bv.player.entity.VideoPlayerSeekData
import dev.aaa1115910.bv.player.entity.VideoPlayerStateData
import dev.aaa1115910.bv.player.tv.controller.VideoPlayerController
import dev.aaa1115910.bv.player.util.danmakuMask
import dev.aaa1115910.bv.util.countDownTimer
import dev.aaa1115910.bv.util.fInfo
import dev.aaa1115910.bv.util.formatHourMinSec
import dev.aaa1115910.bv.util.ifElse
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlinx.coroutines.delay

@Composable
fun BvPlayer(
    modifier: Modifier = Modifier,
    videoPlayer: AbstractVideoPlayer,
    danmakuTimeline: TvDanmakuTimeline?,
    onSendHeartbeat: (Int) -> Unit,
    onClearBackToHistoryData: () -> Unit,
    onRetry: () -> Unit,
    onLoadNextVideo: () -> Unit,
    onExit: () -> Unit,
    onLoadNewVideo: (VideoListItem) -> Unit,
    onResolutionChange: (Resolution) -> Unit,
    onCodecChange: (VideoCodec) -> Unit,
    onAspectRatioChange: (VideoAspectRatio) -> Unit,
    onPlaySpeedChange: (Float) -> Unit,
    onAudioChange: (Audio) -> Unit,
    onDanmakuSwitchChange: (List<DanmakuType>) -> Unit,
    onDanmakuSizeChange: (Float) -> Unit,
    onDanmakuOpacityChange: (Float) -> Unit,
    onDanmakuAreaChange: (Float) -> Unit,
    onDanmakuMaskChange: (Boolean) -> Unit,
    onSubtitleChange: (Subtitle) -> Unit,
    onSubtitleSizeChange: (TextUnit) -> Unit,
    onSubtitleBackgroundOpacityChange: (Float) -> Unit,
    onSubtitleBottomPadding: (Dp) -> Unit,
    onPlayModeChange: (PlayMode) -> Unit
) {
    val logger = KotlinLogging.logger("BvPlayer")
    //val tvVideoPlayerData = LocalTvVideoPlayerData.current
    val videoPlayerConfigData = LocalVideoPlayerConfigData.current
    val videoPlayerHistoryData = LocalVideoPlayerHistoryData.current
    val videoPlayerLoadStateData = LocalVideoPlayerLoadStateData.current
    val videoPlayerLogsData = LocalVideoPlayerLogsData.current
    val videoPlayerVideoInfoData = LocalVideoPlayerVideoInfoData.current

    val focusRequester = remember { FocusRequester() }


    var showLogs by remember { mutableStateOf(false) }
    var showBackToHistory by remember { mutableStateOf(false) }
    var isPlaying by rememberSaveable { mutableStateOf(false) }
    var isError by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var exception by remember { mutableStateOf<Exception?>(null) }
    //var proxyArea by remember { mutableStateOf(ProxyArea.MainLand) }

    var duration by remember { mutableLongStateOf(0L) }
    var bufferedPercentage by remember { mutableStateOf(0) }
    var currentVideoAspectRatio by remember { mutableStateOf(VideoAspectRatio.Default) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    //var currentPlaySpeed by remember { mutableFloatStateOf(Prefs.defaultPlaySpeed) }
    var aspectRatioValue by remember { mutableFloatStateOf(16f / 9f) }
    val aspectRatio by animateFloatAsState(
        targetValue = aspectRatioValue,
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "aspectRatio",
    )
    var lastPlayed by remember { mutableLongStateOf(0L) }
    var defaultAspectRatio by remember { mutableFloatStateOf(16 / 9f) }

    var clock: Triple<Int, Int, Int> by remember { mutableStateOf(Triple(0, 0, 0)) }

    var hideLogsTimer: CountDownTimer? by remember { mutableStateOf(null) }
    var clockRefreshTimer: CountDownTimer? by remember { mutableStateOf(null) }
    var hideBackToHistoryTimer: CountDownTimer? by remember { mutableStateOf(null) }

    val updateSeek = {
        currentPosition = videoPlayer.currentPosition.coerceAtLeast(0L)
        duration = videoPlayer.duration.coerceAtLeast(0L)
        bufferedPercentage = videoPlayer.bufferedPercentage
    }

    val updateVideoAspectRatio: () -> Unit = {
        aspectRatioValue = when (currentVideoAspectRatio) {
            VideoAspectRatio.Default -> defaultAspectRatio
            VideoAspectRatio.FourToThree -> 4 / 3f
            VideoAspectRatio.SixteenToNine -> 16 / 9f
        }
        logger.info { "Update video player aspectRatio: $aspectRatioValue" }
    }

    val sendHeartbeat: () -> Unit = {
        val position = videoPlayer.currentPosition.coerceAtLeast(0L)
        val total = videoPlayer.duration
        if (total > 0) onSendHeartbeat(if (position >= total) -1 else (position / 1000).toInt())
    }

    // updateBackToHistory() 中使用 videoPlayerHistoryData.lastPlayed 无法获取到新值
    LaunchedEffect(videoPlayerHistoryData.lastPlayed) {
        lastPlayed = videoPlayerHistoryData.lastPlayed.toLong()
    }

    LaunchedEffect(videoPlayerVideoInfoData.width, videoPlayerVideoInfoData.height) {
        val newAspectRatio =
            videoPlayerVideoInfoData.width / videoPlayerVideoInfoData.height.toFloat()
        defaultAspectRatio = newAspectRatio.takeIf { it > 0 } ?: (16 / 9f)
        updateVideoAspectRatio()
    }

    val updateBackToHistory: () -> Unit = {
        // 此处使用 videoPlayerHistoryData.lastPlayed 无法获取到新值
        //if (videoPlayerHistoryData.lastPlayed > 0 && hideBackToHistoryTimer == null) {
        if (lastPlayed > 0 && hideBackToHistoryTimer == null) {
            logger.info { "show showBackToHistory: ${videoPlayerHistoryData.lastPlayed}" }
            showBackToHistory = true
            hideBackToHistoryTimer = countDownTimer(5000, 1000, "hideBackToHistoryTimer") {
                showBackToHistory = false
                hideBackToHistoryTimer = null
                //playerViewModel.lastPlayed = 0
                onClearBackToHistoryData()
            }
        }
    }

    val videoPlayerListener = object : VideoPlayerListener {
        override fun onError(error: Exception) {
            logger.info { "onError: $error" }
            isError = true
            isPlaying = false
            isBuffering = false
            exception = error.cause as? Exception ?: error
        }

        override fun onReady() {
            logger.info { "onReady" }
            isError = false
            isBuffering = false
            exception = null
            // Progressive streams have no dimensions until the decoder is ready.
            if (videoPlayerVideoInfoData.width == 0 && videoPlayer.videoWidth > 0 &&
                videoPlayer.videoHeight > 0
            ) {
                defaultAspectRatio = videoPlayer.videoWidth.toFloat() / videoPlayer.videoHeight
            }
            updateVideoAspectRatio()

            //reset default play speed
            logger.info { "Reset default play speed: ${videoPlayerConfigData.currentVideoSpeed}" }
            videoPlayer.speed = videoPlayerConfigData.currentVideoSpeed
        }

        override fun onPlay() {
            logger.info { "onPlay" }
            isPlaying = true
            isBuffering = false
            updateBackToHistory()
        }

        override fun onPause() {
            logger.info { "onPause" }
            isPlaying = false
        }

        override fun onBuffering() {
            logger.info { "onBuffering" }
            isError = false
            isBuffering = true
            isPlaying = false
        }

        override fun onEnd() {
            logger.info { "onEnd" }
            isPlaying = false
            if (!videoPlayerConfigData.incognitoMode) onSendHeartbeat(-1)

            onLoadNextVideo()
        }

        override fun onIdle() {
            isPlaying = false
        }

        override fun onSeekBack(seekBackIncrementMs: Long) = updateSeek()

        override fun onSeekForward(seekForwardIncrementMs: Long) = updateSeek()
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    LaunchedEffect(videoPlayerLoadStateData) {
        when (videoPlayerLoadStateData.loadState) {
            RequestState.Doing -> {
                isError = false
                isBuffering = true
                exception = null
            }
            RequestState.Failed -> {
                isBuffering = false
                exception = Exception(videoPlayerLoadStateData.errorMessage)
                isError = true
            }
            RequestState.Done -> isBuffering = false
            else -> Unit
        }
    }

    LaunchedEffect(videoPlayer) {
        while (true) {
            updateSeek()
            delay(if (videoPlayer.isPlaying) 200 else 500)
        }
    }

    LaunchedEffect(videoPlayer, videoPlayerConfigData.incognitoMode) {
        if (videoPlayerConfigData.incognitoMode) return@LaunchedEffect
        delay(5_000)
        while (true) {
            if (videoPlayer.isPlaying) sendHeartbeat()
            delay(15_000)
        }
    }

    LaunchedEffect(videoPlayerLogsData.logs) {
        hideLogsTimer?.cancel()
        showLogs = true
        hideLogsTimer = countDownTimer(3000, 1000, "hideLogsTimer") {
            showLogs = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            hideBackToHistoryTimer?.cancel()
            hideLogsTimer?.cancel()
        }
    }

    DisposableEffect(Unit) {
        clockRefreshTimer = countDownTimer(
            millisInFuture = Long.MAX_VALUE,
            countDownInterval = 1000,
            tag = "clockRefreshTimer",
            showLogs = false,
            onTick = {
                val calendar = Calendar.getInstance()
                val hour = calendar.get(Calendar.HOUR_OF_DAY)
                val minute = calendar.get(Calendar.MINUTE)
                val second = calendar.get(Calendar.SECOND)
                clock = Triple(hour, minute, second)
            }
        )
        onDispose {
            clockRefreshTimer?.cancel()
        }
    }

    CompositionLocalProvider(
        LocalVideoPlayerSeekData provides VideoPlayerSeekData(
            duration = duration,
            position = currentPosition,
            bufferedPercentage = bufferedPercentage
        ),
        LocalVideoPlayerClockData provides VideoPlayerClockData(
            hour = clock.first,
            minute = clock.second,
            second = clock.third
        ),
        //LocalVideoPlayerHistoryData provides LocalVideoPlayerHistoryData.current.copy(
        //    showBackToHistory = showBackToHistory
        //),
        //LocalVideoPlayerHistoryData provides VideoPlayerHistoryData(
        //    lastPlayed = videoPlayerHistoryData.lastPlayed,
        //    showBackToHistory = showBackToHistory
        //),
        LocalVideoPlayerStateData provides VideoPlayerStateData(
            isPlaying = isPlaying,
            isBuffering = isBuffering && videoPlayer.playRequested,
            isError = isError,
            exception = exception,
            showBackToHistory = showBackToHistory
        ),
        LocalVideoPlayerDebugInfoData provides VideoPlayerDebugInfoData(
            debugInfo = if (videoPlayerConfigData.showPlayerDebugInfo) videoPlayer.debugInfo else ""
        ),
    ) {
        VideoPlayerController(
            modifier = modifier
                .focusRequester(focusRequester),
            videoPlayer = videoPlayer,

            onPlay = {
                if (videoPlayerLoadStateData.loadState == RequestState.Failed) onRetry()
                else videoPlayer.start()
            },
            onPause = {
                videoPlayer.pause()
                if (!videoPlayerConfigData.incognitoMode) sendHeartbeat()
            },
            onExit = {
                if (!videoPlayerConfigData.incognitoMode) sendHeartbeat()
                onExit()
            },
            onGoTime = {
                videoPlayer.seekTo(it)
            },
            onBackToHistory = {
                val time = videoPlayerHistoryData.lastPlayed.toLong()
                logger.fInfo { "Back to history: ${time.formatHourMinSec()}" }
                videoPlayer.seekTo(time)
                //playerViewModel.lastPlayed = 0
                onClearBackToHistoryData()
                showBackToHistory = false
                hideBackToHistoryTimer?.cancel()
                hideBackToHistoryTimer = null
            },
            onPlayNewVideo = {
                if (!videoPlayerConfigData.incognitoMode) sendHeartbeat()
                onLoadNewVideo(it)
            },
            onResolutionChange = onResolutionChange,
            onCodecChange = onCodecChange,
            onAspectRatioChange = { aspectRadio ->
                currentVideoAspectRatio = aspectRadio
                onAspectRatioChange(currentVideoAspectRatio)
                updateVideoAspectRatio()
            },
            onPlaySpeedChange = { speed ->
                logger.info { "Set default play speed: $speed" }
                onPlaySpeedChange(speed)
                videoPlayer.speed = speed
            },
            onAudioChange = onAudioChange,
            onDanmakuSwitchChange = onDanmakuSwitchChange,
            onDanmakuSizeChange = onDanmakuSizeChange,
            onDanmakuOpacityChange = onDanmakuOpacityChange,
            onDanmakuAreaChange = onDanmakuAreaChange,
            onDanmakuMaskChange = onDanmakuMaskChange,
            onSubtitleChange = { subtitle ->
                onSubtitleChange(subtitle)
            },
            onSubtitleSizeChange = { size ->
                logger.info { "On subtitle font size change: $size" }
                onSubtitleSizeChange(size)
            },
            onSubtitleBackgroundOpacityChange = { opacity ->
                logger.info { "On subtitle background opacity change: $opacity" }
                onSubtitleBackgroundOpacityChange(opacity)
            },
            onSubtitleBottomPadding = { padding ->
                logger.info { "On subtitle bottom padding change: $padding" }
                onSubtitleBottomPadding(padding)
            },
            onPlayModeChange = { playMode ->
                logger.info { "On play mode change: $playMode" }
                onPlayModeChange(playMode)
            },
            onRequestFocus = { focusRequester.requestFocus() },
        ) {
            BvVideoPlayer(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatio)
                    .align(Alignment.Center),
                videoPlayer = videoPlayer,
                playerListener = videoPlayerListener,
            )

            if (danmakuTimeline != null && danmakuTimeline.cues.isNotEmpty()) {
                TvDanmakuOverlay(
                    modifier = Modifier.align(Alignment.TopCenter),
                    videoPlayer = videoPlayer,
                    timeline = danmakuTimeline,
                    isPlaying = isPlaying && !isBuffering,
                    position = currentPosition
                )
            }

            if (showLogs) {
                Column(
                    modifier = Modifier.align(Alignment.BottomStart)
                ) {
                    Text(text = videoPlayerLogsData.logs)
                }
            }
        }
    }
}

@Composable
private fun TvDanmakuOverlay(
    modifier: Modifier,
    videoPlayer: AbstractVideoPlayer,
    timeline: TvDanmakuTimeline,
    isPlaying: Boolean,
    position: Long
) {
    val videoPlayerConfigData = LocalVideoPlayerConfigData.current
    val types = videoPlayerConfigData.currentDanmakuEnabledList.toList()
    if (types.isEmpty() || videoPlayerConfigData.currentDanmakuOpacity <= 0f) return
    val videoPlayerDanmakuMaskData = LocalVideoPlayerDanmakuMasksData.current
    var currentDanmakuMaskFrame by remember { mutableStateOf<DanmakuMaskFrame?>(null) }
    val masks = videoPlayerDanmakuMaskData.danmakuMasks
    // Re-evaluate once on paused seeks without polling or re-rendering the whole player.
    LaunchedEffect(
        videoPlayer, if (isPlaying) null else position,
        masks.firstOrNull(), videoPlayerConfigData.currentDanmakuMask
    ) {
        if (!videoPlayerConfigData.currentDanmakuMask || masks.isEmpty()) {
            currentDanmakuMaskFrame = null
            return@LaunchedEffect
        }
        var active: DanmakuMaskSegment? = null
        var frames = emptyList<DanmakuMaskFrame>()
        while (true) {
            val position = videoPlayer.currentPosition
            if (active?.range?.contains(position) != true) {
                active = masks.firstOrNull { position in it.range }
                val segment = active
                frames = withContext(Dispatchers.IO) {
                    try {
                        segment?.frames.orEmpty()
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }
            val frame = frames.firstOrNull { position in it.range }
            currentDanmakuMaskFrame = frame
            val remaining = ((frame?.range?.last ?: position + 200) - position)
            if (!isPlaying) break
            delay((remaining / videoPlayer.speed).toLong().coerceIn(80, 250))
        }
    }

    key(videoPlayer) {
        AndroidView(
            modifier = modifier
                .fillMaxWidth()
                .fillMaxHeight(videoPlayerConfigData.currentDanmakuArea)
                .ifElse(
                    { videoPlayerConfigData.currentDanmakuMask },
                    Modifier.danmakuMask(currentDanmakuMaskFrame)
                ),
            factory = { context -> TvDanmakuView(context) { videoPlayer.currentPosition } },
            update = {
                it.bind(
                    timeline, types, videoPlayerConfigData.currentDanmakuScale,
                    videoPlayerConfigData.currentDanmakuOpacity, isPlaying, position
                )
            }
        )
    }
}
