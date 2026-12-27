package dev.aaa1115910.bv.viewmodel.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.aaa1115910.biliapi.entity.rank.PopularVideoPage
import dev.aaa1115910.biliapi.entity.ugc.UgcItem
import dev.aaa1115910.biliapi.repositories.RecommendVideoRepository
import dev.aaa1115910.bv.BVApp
import dev.aaa1115910.bv.util.Prefs
import dev.aaa1115910.bv.util.fError
import dev.aaa1115910.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

@KoinViewModel
class PopularViewModel(
    private val recommendVideoRepository: RecommendVideoRepository
) : ViewModel() {
    private val logger = KotlinLogging.logger {}
    val popularVideoList = mutableStateListOf<UgcItem>()

    @Volatile private var hasMore = true
    private val pageRequest = Mutex()
    @Volatile private var nextPage = PopularVideoPage()
    var refreshing by mutableStateOf(false)
    var loading by mutableStateOf(false)
        private set

    suspend fun loadMore(beforeAppendData: () -> Unit = {}) {
        if (!hasMore || !pageRequest.tryLock()) return
        try {
            loading = true
            val apiType = Prefs.apiType
            val page = nextPage
            val result = recommendVideoRepository.getPopularVideos(
                page = page, preferApiType = apiType
            )
            withContext(Dispatchers.Main.immediate) {
                if (nextPage !== page) return@withContext
                beforeAppendData()
                nextPage = result.nextPage
                popularVideoList.addAll(result.list)
                hasMore = !result.noMore
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.fError { "Load popular videos failed: ${error.message}" }
            withContext(Dispatchers.Main) {
                "加载热门视频失败: ${error.localizedMessage}".toast(BVApp.context)
            }
        } finally {
            loading = false
            pageRequest.unlock()
        }
    }

    fun clearData() {
        popularVideoList.clear()
        resetPage()
    }

    fun resetPage() {
        hasMore = true
        nextPage = PopularVideoPage()
        refreshing = true
    }
}