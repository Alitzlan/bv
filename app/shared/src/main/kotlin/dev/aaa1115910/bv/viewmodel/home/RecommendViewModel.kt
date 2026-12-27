package dev.aaa1115910.bv.viewmodel.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.aaa1115910.biliapi.entity.home.RecommendPage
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
class RecommendViewModel(
    private val recommendVideoRepository: RecommendVideoRepository
) : ViewModel() {
    private val logger = KotlinLogging.logger {}
    val recommendVideoList = mutableStateListOf<UgcItem>()

    private val pageRequest = Mutex()
    @Volatile private var nextPage = RecommendPage()
    var refreshing by mutableStateOf(true)
    var loading by mutableStateOf(false)
        private set

    suspend fun loadMore(beforeAppendData: () -> Unit = {}) {
        if (!pageRequest.tryLock()) return
        try {
            loading = true
            val apiType = Prefs.apiType
            val maxPages = if (recommendVideoList.isEmpty()) 3 else 1
            for (index in 0 until maxPages) {
                val page = nextPage
                val result = recommendVideoRepository.getRecommendVideos(
                    page = page, preferApiType = apiType
                )
                val continueLoading = withContext(Dispatchers.Main.immediate) {
                    if (nextPage !== page) return@withContext false
                    if (index == 0) beforeAppendData()
                    nextPage = result.nextPage
                    recommendVideoList.addAll(result.items)
                    recommendVideoList.size < 24 && result.items.isNotEmpty()
                }
                if (!continueLoading) break
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.fError { "Load recommend videos failed: ${error.message}" }
            withContext(Dispatchers.Main) {
                "加载推荐视频失败: ${error.localizedMessage}".toast(BVApp.context)
            }
        } finally {
            loading = false
            pageRequest.unlock()
        }
    }

    fun clearData() {
        recommendVideoList.clear()
        resetPage()
    }

    fun resetPage() {
        nextPage = RecommendPage()
        refreshing = true
    }
}