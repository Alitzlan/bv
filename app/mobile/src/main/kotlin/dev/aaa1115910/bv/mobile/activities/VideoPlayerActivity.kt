package dev.aaa1115910.bv.mobile.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.bv.R
import dev.aaa1115910.bv.entity.PlayerType
import dev.aaa1115910.bv.mobile.screen.VideoPlayerScreen
import dev.aaa1115910.bv.mobile.theme.BVMobileTheme
import dev.aaa1115910.bv.player.VideoPlayerOptions
import dev.aaa1115910.bv.player.entity.RequestState
import dev.aaa1115910.bv.player.impl.exo.ExoPlayerFactory
import dev.aaa1115910.bv.util.Prefs
import dev.aaa1115910.bv.util.fInfo
import dev.aaa1115910.bv.viewmodel.CommentViewModel
import dev.aaa1115910.bv.viewmodel.VideoPlayerV3ViewModel
import dev.aaa1115910.bv.viewmodel.video.VideoDetailViewModel
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.androidx.viewmodel.ext.android.viewModel

class VideoPlayerActivity : ComponentActivity() {
    companion object {
        fun actionStart(
            context: Context,
            aid: Long,
            //cid: Long,
            fromSeason: Boolean = false,
            epid: Int? = null,
            seasonId: Int? = null,
        ) {
            context.startActivity(
                Intent(context, VideoPlayerActivity::class.java).apply {
                    putExtra("aid", aid)
                    //putExtra("cid", cid)
                    putExtra("fromSeason", fromSeason)
                    epid?.let { putExtra("epid", it) }
                    seasonId?.let { putExtra("seasonId", it) }
                }
            )
        }
    }

    private val playerViewModel: VideoPlayerV3ViewModel by viewModel()
    private val commentViewModel: CommentViewModel by viewModel()
    private val videoDetailViewModel: VideoDetailViewModel by viewModel()
    private val logger = KotlinLogging.logger {}

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initVideoPlayer()
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            BVMobileTheme {
                VideoPlayerScreen(
                    windowSizeClass = windowSizeClass,
                    onRetry = {
                        if (playerViewModel.currentCid == 0L) parseIntent()
                        else playerViewModel.retryLoad()
                    }
                )
            }
        }
    }

    private fun initVideoPlayer() {
        if (playerViewModel.videoPlayer != null) return
        logger.fInfo { "initVideoPlayer" }
        val options = VideoPlayerOptions(
            userAgent = when (Prefs.apiType) {
                ApiType.Web -> getString(R.string.video_player_user_agent_http)
                ApiType.App -> getString(R.string.video_player_user_agent_client)
            },
            referer = when (Prefs.apiType) {
                ApiType.Web -> getString(R.string.video_player_referer)
                ApiType.App -> null
            }
        )
        val videoPlayer = when (Prefs.playerType) {
            PlayerType.Media3 -> ExoPlayerFactory().create(this, options)
        }
        playerViewModel.videoPlayer = videoPlayer
        parseIntent()
    }

    private fun parseIntent() {
        var aid = intent.getLongExtra("aid", 0)
        var cid = intent.getLongExtra("cid", 0)
        val fromSeason = intent.getBooleanExtra("fromSeason", false)
        val epid = intent.getIntExtra("epid", 0)
        val seasonId = intent.getIntExtra("seasonId", 0)

        // Keep resolving the first episode across rotation, without retaining this Activity.
        val player = playerViewModel
        val detail = videoDetailViewModel
        val comments = commentViewModel
        player.fromSeason = fromSeason
        player.loadState = RequestState.Doing
        player.errorMessage = ""
        player.viewModelScope.launch {
            try {
                val resolved = withTimeoutOrNull(20_000) {
                    withContext(Dispatchers.IO) {
                        if (aid == 0L && cid == 0L) {
                            val ids = checkNotNull(BiliHttpApi.getAidCidByEpid(epid)) { "找不到该剧集" }
                            aid = ids.first
                            cid = ids.second
                        }
                        detail.loadDetail(aid, fromSeason)
                        checkNotNull(detail.videoDetail) { "未获取到视频详情" }
                    }
                } ?: error("获取视频详情超时")
                comments.commentType = 1
                comments.commentId = resolved.aid
                player.loadPlayUrl(
                    avid = resolved.aid,
                    cid = cid.takeIf { it > 0 } ?: resolved.cid,
                    epid = epid.takeIf { it != 0 },
                    seasonId = seasonId.takeIf { it != 0 }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                player.errorMessage = error.localizedMessage ?: "获取视频详情失败"
                player.loadState = RequestState.Failed
            }
        }
    }

    override fun onResume() {
        super.onResume()
        playerViewModel.setForeground(true)
    }

    override fun onPause() {
        super.onPause()
        playerViewModel.setForeground(false)
    }
}
