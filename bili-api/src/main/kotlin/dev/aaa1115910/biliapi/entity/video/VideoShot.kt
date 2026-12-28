package dev.aaa1115910.biliapi.entity.video

import dev.aaa1115910.biliapi.http.BiliHttpApi
import java.io.DataInputStream

data class VideoShot(
    val times: List<UShort>,
    val images: List<String>,
    val imageCountX: Int,
    val imageCountY: Int,
    val imageWidth: Int,
    val imageHeight: Int
) {
    data class Tile(val url: String, val x: Int, val y: Int)

    fun tileAt(seconds: Long): Tile? {
        if (imageCountX !in 1..100 || imageCountY !in 1..100 || times.isEmpty()) return null
        val time = seconds.coerceIn(0, 65535).toUShort()
        val index = times.binarySearch(time).let { if (it < 0) (-it - 2).coerceAtLeast(0) else it }
            .coerceAtMost(times.lastIndex)
        val sheet = images.getOrNull(index / (imageCountX * imageCountY)) ?: return null
        return Tile(sheet, index % imageCountX, index / imageCountX % imageCountY)
    }

    companion object {
        suspend fun fromVideoShot(videoShot: dev.aaa1115910.biliapi.http.entity.video.VideoShot): VideoShot? {
            if (videoShot.image.isEmpty()) return null
            val times = videoShot.index?.takeIf { it.size >= 2 } ?: run {
                val url = videoShot.pvData ?: return null
                val bytes = BiliHttpApi.downloadLimited(url, 128 * 1024)
                val input = DataInputStream(bytes.inputStream())
                List(bytes.size / 2) { input.readUnsignedShort().toUShort() }
            }
            if (times.size < 2) return null
            return VideoShot(
                times.drop(1), videoShot.image, videoShot.imgXLen, videoShot.imgYLen,
                videoShot.imgXSize, videoShot.imgYSize
            )
        }
    }
}
