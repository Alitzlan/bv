package dev.aaa1115910.bv.viewmodel

import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.render.SimpleRenderer
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import dev.aaa1115910.biliapi.entity.DashVideo
import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMaskSegment
import dev.aaa1115910.biliapi.entity.video.HeartbeatVideoType
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.biliapi.entity.video.SubtitleAiStatus
import dev.aaa1115910.biliapi.entity.video.SubtitleAiType
import dev.aaa1115910.biliapi.entity.video.SubtitleType
import dev.aaa1115910.biliapi.entity.video.VideoShot
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.repositories.VideoPlayRepository
import dev.aaa1115910.bilisubtitle.SubtitleParser
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import dev.aaa1115910.bv.BVApp
import dev.aaa1115910.bv.entity.proxy.ProxyArea
import dev.aaa1115910.bv.player.AbstractVideoPlayer
import dev.aaa1115910.bv.player.PlaybackUrls
import dev.aaa1115910.bv.player.entity.Audio
import dev.aaa1115910.bv.player.entity.DanmakuType
import dev.aaa1115910.bv.player.entity.TvDanmakuTimeline
import dev.aaa1115910.bv.player.entity.PlayMode
import dev.aaa1115910.bv.player.entity.RequestState
import dev.aaa1115910.bv.player.entity.Resolution
import dev.aaa1115910.bv.player.entity.VideoAspectRatio
import dev.aaa1115910.bv.player.entity.VideoCodec
import dev.aaa1115910.bv.player.forAutoAdvance
import dev.aaa1115910.bv.player.nextEpisode
import dev.aaa1115910.bv.repository.VideoInfoRepository
import dev.aaa1115910.bv.util.Prefs
import dev.aaa1115910.bv.util.fException
import dev.aaa1115910.bv.util.fInfo
import dev.aaa1115910.bv.util.fWarn
import dev.aaa1115910.bv.util.swapList
import dev.aaa1115910.bv.util.swapListWithMainContext
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel
import java.io.File
import java.io.IOException

// First access is on IO, before any mask file in this process has been created.
private val maskCache by lazy {
    File(BVApp.context.cacheDir, "playback-masks").apply {
        mkdirs()
        listFiles()?.filter { it.name.startsWith("bv-mask-") && it.extension == "bin" }
            ?.forEach { it.delete() }
    }
}

@KoinViewModel
class VideoPlayerV3ViewModel(
    private val videoInfoRepository: VideoInfoRepository,
    private val videoPlayRepository: VideoPlayRepository,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }
    private var advanceJob: Job? = null
    private var loadVideoJob: Job? = null
    private var subtitleJob: Job? = null
    private var maskJob: Job? = null
    private var danmakuJob: Job? = null
    private var qualityJob: Job? = null
    private var foreground = true

    fun setForeground(visible: Boolean) {
        foreground = visible
        if (!visible) {
            advanceJob?.cancel()
            videoPlayer?.pause()
            danmakuPlayer?.pause()
        }
    }

    var videoPlayer: AbstractVideoPlayer? by mutableStateOf(null)
    var danmakuPlayer: DanmakuPlayer? by mutableStateOf(null)
    var tvDanmaku by mutableStateOf<TvDanmakuTimeline?>(null)
        private set
    var show by mutableStateOf(false)

    var loadState by mutableStateOf(RequestState.Ready)
    var errorMessage by mutableStateOf("")

    private var partialDurationMs: Long? = null
    private var playData: PlayData? by mutableStateOf(null)
    val danmakuMasks = mutableStateListOf<DanmakuMaskSegment>()
    var videoShot: VideoShot? by mutableStateOf(null)

    var availableQuality = mutableStateListOf<Resolution>()
    var availableVideoCodec = mutableStateListOf<VideoCodec>()
    var availableSubtitle = mutableStateListOf<Subtitle>()
    var availableAudio = mutableStateListOf<Audio>()
    val availableVideoList get() = videoInfoRepository.videoList

    var currentVideoHeight by mutableIntStateOf(0)
    var currentVideoWidth by mutableIntStateOf(0)

    var currentQuality by mutableStateOf(Prefs.defaultQuality)
    var currentVideoCodec by mutableStateOf(Prefs.defaultVideoCodec)
    var currentPlaySpeed by mutableFloatStateOf(Prefs.defaultPlaySpeed)
    var currentVideoAspectRatio by mutableStateOf(VideoAspectRatio.Default)
    var currentAudio by mutableStateOf(Prefs.defaultAudio)
    var currentDanmakuScale by mutableFloatStateOf(Prefs.defaultDanmakuScale)
    var currentDanmakuOpacity by mutableFloatStateOf(Prefs.defaultDanmakuOpacity)
    var currentDanmakuEnabled by mutableStateOf(Prefs.defaultDanmakuEnabled)
    var tvPlayback = false
    val currentDanmakuTypes = mutableStateListOf<DanmakuType>().apply {
        addAll(Prefs.defaultDanmakuTypes)
    }
    var currentDanmakuArea by mutableFloatStateOf(Prefs.defaultDanmakuArea)
    var currentDanmakuMask by mutableStateOf(Prefs.defaultDanmakuMask)
    var currentSubtitleId by mutableLongStateOf(-1L)
    var currentSubtitleData = mutableStateListOf<SubtitleItem>()
    var currentSubtitleFontSize by mutableStateOf(Prefs.defaultSubtitleFontSize)
    var currentSubtitleBackgroundOpacity by mutableFloatStateOf(Prefs.defaultSubtitleBackgroundOpacity)
    var currentSubtitleBottomPadding by mutableStateOf(Prefs.defaultSubtitleBottomPadding)

    var currentPlayMode by mutableStateOf(Prefs.defaultPlayMode)

    var title by mutableStateOf("")
    var partTitle by mutableStateOf("")
    var lastPlayed by mutableIntStateOf(0)
    var fromSeason by mutableStateOf(false)
    var subType by mutableIntStateOf(0)
    var epid by mutableIntStateOf(0)
    var seasonId by mutableIntStateOf(0)
    var isVerticalVideo by mutableStateOf(false)
    var proxyArea by mutableStateOf(ProxyArea.MainLand)

    var needPay by mutableStateOf(false)

    var logs by mutableStateOf("")
    var lastChangedLog by mutableLongStateOf(System.currentTimeMillis())
    var showBuffering by mutableStateOf(false)

    var playerIconIdle by mutableStateOf("")
    var playerIconMoving by mutableStateOf("")

    private var currentAid = 0L
    var currentCid by mutableLongStateOf(0L)

    private fun clearOverlay() {
        maskJob?.cancel()
        clearDanmaku()
        subtitleJob?.cancel()
        danmakuMasks.clear()
        videoShot = null
        availableSubtitle.clear()
        currentSubtitleData.clear()
        currentSubtitleId = -1L
    }

    fun retryLoad() {
        if (loadState == RequestState.Failed) {
            loadPlayUrl(currentAid, currentCid, epid.takeIf { it != 0 }, seasonId)
        }
    }

    fun loadPlayUrl(
        avid: Long,
        cid: Long,
        epid: Int? = null,
        seasonId: Int? = null,
        continuePlayNext: Boolean = false,
        prepared: PlayData? = null
    ) {
        // Mobile may enter here from an IO coroutine. Serialize cancellation and player access.
        viewModelScope.launch {
            advanceJob?.cancel()
            loadVideoJob?.cancel()
            qualityJob?.cancel()
            val restoreSubtitle = continuePlayNext && currentSubtitleId != -1L
            currentAid = avid
            currentCid = cid
            this@VideoPlayerV3ViewModel.epid = epid ?: 0
            seasonId?.let { this@VideoPlayerV3ViewModel.seasonId = it }
            videoPlayer?.stop()
            if (foreground) videoPlayer?.start()
            clearOverlay()
            playData = null
            partialDurationMs = null
            needPay = false
            errorMessage = ""
            loadState = RequestState.Doing
            availableAudio.clear()
            availableVideoCodec.clear()
            availableQuality.clear()
            loadVideoJob = launch load@{
                addLogs("加载视频 av$avid，cid $cid")
                try {
                    val data = prepared ?: loadWithRetry(avid, cid, epid ?: 0)
                    ensureActive()
                    needPay = data.needPay
                    if (data.needPay) {
                        loadState = RequestState.Done
                        return@load
                    }
                    val qualities = data.dashVideos.mapNotNull { Resolution.fromCode(it.quality) }
                        .distinct().sortedByDescending { it.code }
                    check(qualities.isNotEmpty()) { "没有可播放的视频轨道" }
                    val audios = (data.dashAudios + listOfNotNull(data.dolby, data.flac))
                        .mapNotNull { Audio.fromCode(it.codecId) }.distinct()
                    availableQuality.swapList(qualities)
                    availableAudio.swapList(audios)
                    playData = data
                    val defaults = withContext(Dispatchers.IO) {
                        Triple(Prefs.defaultQuality, Prefs.defaultVideoCodec, Prefs.defaultAudio)
                    }
                    val quality = qualities.firstOrNull { it.code <= defaults.first.code }
                        ?: qualities.last()
                    val fallback = listOf(Audio.A192K, Audio.A132K, Audio.A64K)
                    val audio = (listOf(defaults.third) + fallback + audios)
                        .firstOrNull { it in audios } ?: defaults.third
                    playQuality(quality, defaults.second, audio)
                    loadState = RequestState.Success
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    ensureActive()
                    errorMessage = error.localizedMessage ?: "无法获取播放地址"
                    loadState = RequestState.Failed
                    logger.fException(error) { "Load video failed" }
                    return@load
                }

                // Optional requests must never delay playback or survive an episode change.
                launch(Dispatchers.IO) {
                    updateSubtitle()
                    if (restoreSubtitle) withContext(Dispatchers.Main) { enableFirstSubtitle() }
                }
                updateDanmaku(currentDanmakuTypes.isNotEmpty() && (tvPlayback || currentDanmakuEnabled))
                launch(Dispatchers.IO) { updateVideoShot() }
            }
        }
    }

    private suspend fun loadWithRetry(aid: Long, cid: Long, episode: Int): PlayData {
        val network = BVApp.context.getSystemService(ConnectivityManager::class.java)
        var attempt = 0
        while (true) {
            try {
                return withTimeoutOrNull(20_000) { fetchPlayData(aid, cid, episode) }
                    ?: throw IOException("获取播放地址超时")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (attempt >= 3 || (error !is IOException && network?.activeNetwork != null)
                ) throw error
                addLogs("网络异常，正在重试")
                delay(1_000L shl attempt++)
                while (!foreground || (network != null && network.activeNetwork == null)) delay(1_000)
            }
        }
    }

    private suspend fun fetchPlayData(
        aid: Long = currentAid, cid: Long = currentCid, episode: Int = epid
    ): PlayData = withContext(Dispatchers.IO) {
        if (fromSeason) {
            videoPlayRepository.getPgcPlayData(
                aid = aid, cid = cid, epid = episode,
                preferCodec = currentVideoCodec.toBiliApiCodeType(),
                preferApiType = Prefs.apiType,
                enableProxy = proxyArea != ProxyArea.MainLand,
                proxyArea = when (proxyArea) {
                    ProxyArea.MainLand -> ""
                    ProxyArea.HongKong -> "hk"
                    ProxyArea.TaiWan -> "tw"
                }
            )
        } else {
            videoPlayRepository.getPlayData(aid, cid, Prefs.apiType)
        }
    }

    private fun DashVideo.codec() = codecs?.let(VideoCodec::fromCodecString)
        ?: VideoCodec.fromCodecId(codecId)

    fun changeTrack(
        qn: Resolution = currentQuality,
        codec: VideoCodec = currentVideoCodec,
        audio: Audio = currentAudio
    ) {
        if (loadState != RequestState.Success) return
        qualityJob?.cancel()
        qualityJob = viewModelScope.launch {
            try {
                playQuality(qn, codec, audio, keepPosition = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                addLogs("切换播放轨道失败")
                logger.fException(error) { "Track change failed" }
            }
        }
    }

    private suspend fun playQuality(
        qn: Resolution = currentQuality,
        codec: VideoCodec = currentVideoCodec,
        audio: Audio = currentAudio,
        keepPosition: Boolean = false
    ) = withContext(Dispatchers.Main.immediate) {
        val data = playData ?: return@withContext
        val tracks = data.dashVideos.filter { it.quality == qn.code }
        if (tracks.isEmpty()) return@withContext
        val codecs = tracks.map { it.codec() }.distinct()
        val selected = when {
            Build.MODEL == "AFTMM" && (codec == VideoCodec.AV1 || qn == Resolution.R4K) ->
                listOf(VideoCodec.HEVC, VideoCodec.HVC1, VideoCodec.AVC)
                    .firstOrNull { it in codecs } ?: codecs.first()
            codec in codecs -> codec
            else -> codecs.minBy { it.ordinal }
        }
        val video = tracks.first { it.codec() == selected }
        val streams = withContext(Dispatchers.IO) { data.streams(qn, selected, audio) }
        if (playData !== data) return@withContext
        availableVideoCodec.swapList(codecs)
        currentQuality = qn
        currentAudio = audio
        currentVideoCodec = selected
        partialDurationMs = video.partialDurationMs
        currentVideoHeight = video.height
        currentVideoWidth = video.width
        val player = videoPlayer ?: return@withContext
        val position = if (keepPosition) player.currentPosition else 0L
        player.setStreams(streams) {
            val fresh = fetchPlayData()
            check(!fresh.needPay)
            withContext(Dispatchers.IO) { fresh.streams(qn, selected, audio) }
        }
        player.speed = currentPlaySpeed
        player.prepare()
        if (position > 0L) player.seekTo(position)
        video.partialDurationMs?.let { length ->
            if (lastPlayed >= length) lastPlayed = 0
            val seconds = (length + 500) / 1000
            addLogs("当前仅可播放前 ${seconds / 60} 分 ${seconds % 60} 秒")
        }
        addLogs("播放 ${qn.getShortDisplayName(BVApp.context)} · ${selected.name}")
    }

    private fun PlayData.streams(qn: Resolution, codec: VideoCodec, audio: Audio): PlaybackUrls {
        val video = dashVideos.first { it.quality == qn.code && it.codec() == codec }
        val track = (dashAudios + listOfNotNull(dolby, flac)).firstOrNull { it.codecId == audio.code }
            ?: dashAudios.firstOrNull()
        val proxy = Prefs.enableProxy && proxyArea != ProxyArea.MainLand
        val official = Prefs.preferOfficialCdn
        fun candidates(primary: String, backups: List<String>): List<String> {
            val options = (listOf(primary) + backups).filter { it.isNotBlank() }.distinct()
            if (proxy) return (options.map { it.replaceUrlDomainWithAliCdn() } + options).distinct()
            if (!official) return options
            return options.sortedBy { url ->
                val host = Uri.parse(url).host.orEmpty()
                ".mcdn.bilivideo." in host || host.endsWith(".szbdyd.com") ||
                    host.all { it.isDigit() || it == '.' }
            }
        }
        val videos = candidates(video.baseUrl, video.backUrl)
        require(videos.isNotEmpty()) { "没有可用的视频地址" }
        if (video.muxed) return PlaybackUrls(videos, emptyList())
        return PlaybackUrls(videos, track?.let { candidates(it.baseUrl, it.backUrl) }.orEmpty())
    }

    private fun clearDanmaku() {
        danmakuJob?.cancel()
        danmakuJob = null
        tvDanmaku = null
        danmakuPlayer?.pause()
        danmakuPlayer?.release()
        danmakuPlayer = null
    }

    fun updateDanmaku(enabled: Boolean) {
        if (!enabled) {
            clearDanmaku()
            updateMaskPreference(currentDanmakuMask)
            return
        }
        if (loadState != RequestState.Success || danmakuJob?.isActive == true ||
            tvDanmaku != null || danmakuPlayer != null
        ) return
        val cid = currentCid
        val forTv = tvPlayback
        if (!forTv) {
            // AkDanmaku is only used on mobile and defaults to a 50 MiB cache.
            val mib = 1024 * 1024
            DanmakuConfig.CACHE_POOL_MAX_MEMORY_SIZE =
                (Runtime.getRuntime().maxMemory() / 16).coerceIn(4L * mib, 12L * mib).toInt()
            danmakuPlayer = DanmakuPlayer(SimpleRenderer())
        }
        danmakuJob = viewModelScope.launch(Dispatchers.IO) { loadDanmaku(cid, forTv) }
    }

    private suspend fun loadDanmaku(cid: Long, forTv: Boolean) {
        runCatching {
            val danmakuXmlData = BiliHttpApi.getDanmakuXml(cid = cid, sessData = Prefs.sessData)
            if (forTv) {
                val timeline = TvDanmakuTimeline.from(danmakuXmlData.data)
                withContext(Dispatchers.Main) {
                    tvDanmaku = timeline
                    addLogs("已加载 ${timeline.cues.size} 条弹幕")
                    updateMaskPreference(currentDanmakuMask)
                }
                return
            }
            if (danmakuXmlData.data.isEmpty()) return
            val danmakuItemDataList = danmakuXmlData.data.map {
                DanmakuItemData(
                    danmakuId = it.dmid,
                    position = (it.time * 1000).toLong(),
                    content = it.text,
                    mode = when (it.type) {
                        4 -> DanmakuItemData.DANMAKU_MODE_CENTER_TOP
                        5 -> DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM
                        else -> DanmakuItemData.DANMAKU_MODE_ROLLING
                    },
                    textSize = it.size,
                    textColor = Color(it.color).toArgb()
                )
            }
            withContext(Dispatchers.Main) {
                danmakuPlayer?.updateData(danmakuItemDataList)
                addLogs("已加载 ${danmakuItemDataList.size} 条弹幕")
            }
        }.onFailure {
            if (it is CancellationException) throw it
            addLogs("加载弹幕失败：${it.localizedMessage}")
            logger.fWarn { "Load danmaku filed: ${it.stackTraceToString()}" }
        }
    }

    private suspend fun updateSubtitle() {
        runCatching {
            val subtitleData = videoPlayRepository.getSubtitle(
                aid = currentAid,
                cid = currentCid,
                preferApiType = Prefs.apiType
            )
            withContext(Dispatchers.Main) {
                availableSubtitle.clear()
                availableSubtitle.add(
                    Subtitle(
                        id = -1,
                        lang = "",
                        langDoc = "关闭",
                        url = "",
                        type = SubtitleType.CC,
                        aiType = SubtitleAiType.Normal,
                        aiStatus = SubtitleAiStatus.None
                    )
                )
                availableSubtitle.addAll(subtitleData)
                availableSubtitle.sortBy { it.id }
            }
            addLogs("获取到 ${subtitleData.size} 条字幕: ${subtitleData.map { it.langDoc }}")
            logger.fInfo { "Update subtitle size: ${subtitleData.size}" }
        }.onFailure {
            if (it is CancellationException) throw it
            addLogs("获取字幕失败：${it.localizedMessage}")
            logger.fWarn { "Update subtitle failed: ${it.stackTraceToString()}" }
        }
    }

    private fun enableFirstSubtitle() {
        runCatching {
            logger.info { "Load first subtitle" }
            logger.info { "availableSubtitle: ${availableSubtitle.toList()}" }
            loadSubtitle(
                availableSubtitle
                    .firstOrNull { it.id != -1L }?.id
                    ?: throw IllegalStateException("No available subtitle")
            )
        }.onFailure {
            logger.error { "Load first subtitle failed: ${it.stackTraceToString()}" }
        }
    }

    private suspend fun addLogs(text: String) {
        logger.fInfo { text }
        withContext(Dispatchers.Main) {
            logs = (logs.lines() + text.take(300)).takeLast(8).joinToString("\n").trimStart()
            lastChangedLog = System.currentTimeMillis()
        }
    }

    fun uploadHistory(time: Int) {
        // Ending a partial MP4 is not completion of the full episode.
        if (time < 0 && partialDurationMs != null) return
        // Capture the outgoing episode synchronously, before the next selection updates state.
        val aid = currentAid
        val cid = currentCid
        val episode = epid
        val season = seasonId
        val seasonType = subType
        val pgc = fromSeason
        if (aid <= 0 || cid <= 0 || loadState != RequestState.Success) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(10_000) {
                    if (!pgc) {
                        videoPlayRepository.sendHeartbeat(
                            aid = aid, cid = cid, time = time, preferApiType = Prefs.apiType
                        )
                    } else {
                        videoPlayRepository.sendHeartbeat(
                            aid = aid, cid = cid, time = time, type = HeartbeatVideoType.Season,
                            subType = seasonType, epid = episode, seasonId = season,
                            preferApiType = Prefs.apiType
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.warn { "Heartbeat failed: ${error.message}" }
            }
        }
    }

    fun loadSubtitle(id: Long) {
        subtitleJob?.cancel()
        subtitleJob = viewModelScope.launch(Dispatchers.IO) {
            if (id == -1L) {
                withContext(Dispatchers.Main) {
                    currentSubtitleData.clear()
                    currentSubtitleId = -1
                }
                return@launch
            }
            var subtitleName = ""
            runCatching {
                val subtitle = availableSubtitle.find { it.id == id } ?: return@runCatching
                subtitleName = subtitle.langDoc
                val responseText = BiliHttpApi.downloadLimited(subtitle.url, 2 * 1024 * 1024)
                    .toString(Charsets.UTF_8)
                val subtitleData = SubtitleParser.fromBccString(responseText)
                withContext(Dispatchers.Main) {
                    currentSubtitleId = id
                    currentSubtitleData.swapList(subtitleData.sortedBy { it.from.totalMills })
                }
            }.onFailure {
                if (it is CancellationException) throw it
                logger.fInfo { "Load subtitle failed: ${it.stackTraceToString()}" }
                addLogs("加载字幕 $subtitleName 失败: ${it.localizedMessage}")
            }.onSuccess {
                logger.fInfo { "Load subtitle $subtitleName success" }
                addLogs("加载字幕 $subtitleName 成功，数量: ${currentSubtitleData.size}")
            }
        }
    }

    private fun String.replaceUrlDomainWithAliCdn(): String {
        val replaceDomainKeywords = listOf(
            "mirroraliov",
            "mirrorakam"
        )
        if (replaceDomainKeywords.none { this.contains(it) }) return this

        return Uri.parse(this)
            .buildUpon()
            .authority("upos-sz-mirrorali.bilivideo.com")
            .build()
            .toString()
    }

    fun updateMaskPreference(enabled: Boolean) {
        currentDanmakuMask = enabled
        maskJob?.cancel()
        danmakuMasks.clear()
        if (tvPlayback && enabled && tvDanmaku?.cues?.isNotEmpty() == true && loadState == RequestState.Success) {
            maskJob = viewModelScope.launch(Dispatchers.IO) { updateDanmakuMask() }
        }
    }

    private suspend fun updateDanmakuMask() {
        val file = try {
            File.createTempFile("bv-mask-", ".bin", maskCache)
        } catch (_: IOException) {
            return
        }
        try {
            val masks = videoPlayRepository.getDanmakuMask(
                destination = file, aid = currentAid, cid = currentCid, preferApiType = Prefs.apiType
            )
            if (masks.isEmpty()) return
            danmakuMasks.swapListWithMainContext(masks)
            awaitCancellation() // Keep the file only while this episode's overlay is enabled.
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.fWarn { "Mask unavailable: ${error.message}" }
        } finally {
            file.delete()
        }
    }

    private suspend fun updateVideoShot() {
        withContext(Dispatchers.Main) { videoShot = null }
        runCatching {
            val videoShot = videoPlayRepository.getVideoShot(
                aid = currentAid,
                cid = currentCid,
                preferApiType = Prefs.apiType
            )
            withContext(Dispatchers.Main) { this@VideoPlayerV3ViewModel.videoShot = videoShot }
            logger.fInfo { "Load video shot success" }
        }.onFailure {
            if (it is CancellationException) throw it
            logger.fWarn { "Load video shot failed: ${it.stackTraceToString()}" }
        }
    }

    fun playNextVideo() {
        logger.fInfo { "Video finished" }
        if (partialDurationMs != null) {
            viewModelScope.launch { addLogs("可播放片段已结束，当前接口未提供完整视频") }
            return
        }
        when (currentPlayMode) {
            PlayMode.Single -> {
                logger.info { "Play mode: $currentPlayMode, do nothing" }
            }

            PlayMode.Sequential -> {
                logger.info { "Play mode: $currentPlayMode, play next video in list" }
                playNextVideoInList()
            }

            PlayMode.SingleLoop -> {
                logger.info { "Play mode: $currentPlayMode, replay current video" }
                danmakuPlayer?.seekTo(0L)
                danmakuPlayer?.pause()
                videoPlayer?.seekTo(0L)
                videoPlayer?.start()
            }

            PlayMode.ListLoop -> {
                logger.info { "Play mode: $currentPlayMode, play next video in list or loop to first" }
                playNextVideoInList(loop = true)
            }
        }
    }

    private fun playNextVideoInList(loop: Boolean = false) {
        val next = nextEpisode(availableVideoList, currentAid, currentCid, loop) ?: return
        val mode = currentPlayMode
        advanceJob?.cancel()
        advanceJob = viewModelScope.launch {
            // Do not tear down the finished stream or change its history before the
            // next episode has returned a playable track. Manual selections cancel this job.
            val data = try {
                loadWithRetry(next.aid, next.cid, next.epid ?: 0).forAutoAdvance()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.fWarn { "Auto-advance unavailable: ${error.message}" }
                null
            }
            ensureActive()
            if (!foreground || mode != currentPlayMode || videoPlayer?.playRequested != false) {
                return@launch
            }
            if (data == null) {
                addLogs("本集已播完，下一集暂时无法自动播放")
                return@launch
            }
            advanceJob = null
            partTitle = next.title
            loadPlayUrl(next.aid, next.cid, next.epid, next.seasonId,
                continuePlayNext = true, prepared = data)
        }
    }

    override fun onCleared() {
        advanceJob?.cancel()
        loadVideoJob?.cancel()
        subtitleJob?.cancel()
        runCatching { videoPlayer?.pause() }
        runCatching { videoPlayer?.release() }
        videoPlayer = null
        clearOverlay()
        super.onCleared()
    }
}
