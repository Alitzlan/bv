package dev.aaa1115910.biliapi.entity.ugc

import dev.aaa1115910.biliapi.http.entity.home.RcmdIndexData
import dev.aaa1115910.biliapi.http.entity.home.RcmdTopData

data class UgcItem(
    val aid: Long,
    val bvid: String = "",
    val title: String,
    val cover: String,
    val author: String,
    val play: Int,
    val danmaku: Int,
    val duration: Int,
    val idx: Int = -1
) {
    companion object {
        private fun count(text: String?): Int {
            if (text == null) return -1
            return when {
                text.endsWith("万") -> text.dropLast(1).toDoubleOrNull()?.times(10_000)?.toInt()
                text.endsWith("亿") -> text.dropLast(1).toDoubleOrNull()?.times(100_000_000)?.toInt()
                else -> text.toIntOrNull()
            } ?: -1
        }

        fun fromRcmdItem(rcmdItem: RcmdIndexData.RcmdItem): UgcItem? {
            if (rcmdItem.cardGoto != "av") return null
            val aid = rcmdItem.args?.aid ?: rcmdItem.param?.toLongOrNull() ?: return null
            if (aid <= 0) return null
            return UgcItem(
                aid = aid,
                title = rcmdItem.title?.takeIf { it.isNotBlank() } ?: return null,
                cover = rcmdItem.cover.orEmpty(),
                author = rcmdItem.args?.upName.orEmpty(),
                play = count(rcmdItem.coverLeftText1),
                danmaku = count(rcmdItem.coverLeftText2),
                duration = rcmdItem.coverRightText?.let { convertStringTimeToSeconds(it) } ?: 0,
                idx = rcmdItem.idx
            )
        }

        fun fromRcmdItem(rcmdItem: RcmdTopData.RcmdItem) =
            UgcItem(
                aid = rcmdItem.id,
                bvid = rcmdItem.bvid,
                title = rcmdItem.title,
                cover = rcmdItem.pic,
                author = rcmdItem.owner?.name ?: "",
                play = rcmdItem.stat?.view ?: -1,
                danmaku = rcmdItem.stat?.danmaku ?: -1,
                duration = rcmdItem.duration
            )

        fun fromVideoInfo(videoInfo: dev.aaa1115910.biliapi.http.entity.video.VideoInfo) =
            UgcItem(
                aid = videoInfo.aid,
                title = videoInfo.title,
                duration = videoInfo.duration,
                author = videoInfo.owner.name,
                cover = videoInfo.pic,
                play = videoInfo.stat.view,
                danmaku = videoInfo.stat.danmaku
            )

        fun fromSmallCoverV5(card: bilibili.app.card.v1.SmallCoverV5) =
            UgcItem(
                aid = card.base.param.toLong(),
                title = card.base.title,
                duration = convertStringTimeToSeconds(card.coverRightText1),
                author = card.rightDesc1,
                cover = card.base.cover,
                play = -1,
                danmaku = -1,
                idx = card.base.idx.toInt()
            )

        fun fromRegionDynamicListItem(item: dev.aaa1115910.biliapi.http.entity.region.RegionDynamicList.Item) =
            UgcItem(
                aid = item.param.toLong(),
                title = item.title,
                duration = item.duration,
                author = item.name,
                cover = item.cover,
                play = item.play ?: -1,
                danmaku = item.danmaku ?: -1
            )

        fun fromRegionRcmdArchive(archive: dev.aaa1115910.biliapi.http.entity.region.RegionFeedRcmd.Archive) =
            UgcItem(
                aid = archive.aid,
                title = archive.title,
                duration = archive.duration,
                author = archive.author.name,
                cover = archive.cover,
                play = archive.stat.view,
                danmaku = archive.stat.danmaku
            )
    }
}

private fun convertStringTimeToSeconds(time: String): Int {
    val parts = time.split(':')
    if (parts.size !in 2..3) return 0
    var seconds = 0L
    for (part in parts) {
        val value = part.toIntOrNull() ?: return 0
        seconds = seconds * 60 + value
        if (value < 0 || seconds > Int.MAX_VALUE) return 0
    }
    return seconds.toInt()
}
