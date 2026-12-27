package dev.aaa1115910.bv.tv.screens.main.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.aaa1115910.bv.viewmodel.home.PopularViewModel
import org.koin.androidx.compose.koinViewModel

@Composable
fun PopularScreen(
    modifier: Modifier = Modifier,
    lazyListState: LazyListState,
    popularViewModel: PopularViewModel = koinViewModel()
) {
    VideoFeed(
        modifier, lazyListState, popularViewModel.popularVideoList, popularViewModel.loading
    ) { popularViewModel.loadMore() }
}
