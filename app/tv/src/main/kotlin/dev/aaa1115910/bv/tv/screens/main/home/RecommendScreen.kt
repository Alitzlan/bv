package dev.aaa1115910.bv.tv.screens.main.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.aaa1115910.biliapi.entity.ugc.UgcItem
import dev.aaa1115910.bv.tv.component.LoadingTip
import dev.aaa1115910.bv.entity.carddata.VideoCardData
import dev.aaa1115910.bv.tv.activities.video.VideoInfoActivity
import dev.aaa1115910.bv.tv.component.videocard.SmallVideoCard
import dev.aaa1115910.bv.tv.screens.main.ugc.gridItems
import dev.aaa1115910.bv.viewmodel.home.RecommendViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel

@Composable
fun RecommendScreen(
    modifier: Modifier = Modifier,
    lazyListState: LazyListState,
    recommendViewModel: RecommendViewModel = koinViewModel()
) {
    VideoFeed(
        modifier, lazyListState, recommendViewModel.recommendVideoList, recommendViewModel.loading
    ) { recommendViewModel.loadMore() }
}

@Composable
internal fun VideoFeed(
    modifier: Modifier,
    lazyListState: LazyListState,
    videos: SnapshotStateList<UgcItem>,
    loading: Boolean,
    loadMore: suspend () -> Unit
) {
    val context = LocalContext.current
    val requestPage by rememberUpdatedState(loadMore)
    // Observe row boundaries outside composition. Only request another page when
    // three rows remain, including after a small App API page.
    LaunchedEffect(lazyListState, videos) {
        snapshotFlow {
            val size = videos.size
            val last = lazyListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            size.takeIf { it == 0 || (last >= 0 && (last + 1) * 4 + 12 >= it) }
        }.collect { nearEnd ->
            if (nearEnd != null) withContext(Dispatchers.IO) { requestPage() }
        }
    }

    LazyColumn(
        modifier = modifier,
        state = lazyListState
    ) {
        gridItems(
            data = videos.toList(),
            columnCount = 4,
            modifier = Modifier
                .width(880.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            itemContent = { _, item ->
                val card = remember(item) {
                    VideoCardData(
                        avid = item.aid,
                        title = item.title,
                        cover = item.cover,
                        play = item.play,
                        danmaku = item.danmaku,
                        upName = item.author,
                        time = item.duration * 1000L
                    )
                }
                SmallVideoCard(
                    data = card,
                    onClick = { VideoInfoActivity.actionStart(context, item.aid) }
                )
            }
        )

        if (loading)
            item {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingTip()
                }
            }
    }
}