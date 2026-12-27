package dev.aaa1115910.bv.player

import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.bv.player.entity.Resolution
import dev.aaa1115910.bv.player.entity.VideoListItem
import dev.aaa1115910.bv.player.entity.VideoListItemData

fun nextEpisode(
    items: List<VideoListItem>, aid: Long, cid: Long, loop: Boolean
): VideoListItemData? {
    val episodes = items.filterIsInstance<VideoListItemData>()
        .filter { it.aid > 0 && it.cid > 0 }
    val index = episodes.indexOfFirst { it.aid == aid && it.cid == cid }
    if (index < 0) return null
    return episodes.getOrNull(index + 1) ?: if (loop) episodes.first() else null
}

/** Validate the next episode before replacing the completed one. */
fun PlayData.forAutoAdvance(): PlayData? {
    if (needPay) return null
    val tracks = dashVideos.filter {
        Resolution.fromCode(it.quality) != null &&
            (it.baseUrl.isNotBlank() || it.backUrl.any(String::isNotBlank))
    }
    return if (tracks.isEmpty()) null else copy(dashVideos = tracks)
}
