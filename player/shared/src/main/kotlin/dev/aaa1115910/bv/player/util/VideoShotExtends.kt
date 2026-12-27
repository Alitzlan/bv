package dev.aaa1115910.bv.player.util

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import dev.aaa1115910.biliapi.entity.video.VideoShot
import dev.aaa1115910.biliapi.http.BiliHttpApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One compressed sheet per visible seek controller. Only decode the requested tile. */
class VideoShotLoader(private val shot: VideoShot) {
    private val mutex = Mutex()
    private var lastUrl: String? = null
    private var sheet: ByteArray? = null

    @Suppress("DEPRECATION") // The replacement constructor requires Android 12.
    suspend fun load(tile: VideoShot.Tile): Bitmap? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (tile.url != lastUrl) {
                sheet = null
                lastUrl = null
                sheet = BiliHttpApi.downloadLimited(tile.url, 2 * 1024 * 1024)
                lastUrl = tile.url
            }
            val bytes = sheet ?: return@withLock null
            val decoder = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
                ?: return@withLock null
            try {
                val w = decoder.width / shot.imageCountX
                val h = decoder.height / shot.imageCountY
                if (w !in 1..1024 || h !in 1..1024) return@withLock null
                val x = tile.x * w
                val y = tile.y * h
                decoder.decodeRegion(Rect(x, y, x + w, y + h), null)
            } finally {
                decoder.recycle()
            }
        }
    }
}
