package dev.aaa1115910.bv.entity.carddata

import java.text.SimpleDateFormat

data class VideoCardData(
    val avid: Long,
    val title: String,
    val cover: String,
    val upName: String,
    val reason: String = "",
    val play: Int? = null,
    val playString: String = play.countText(),
    val danmaku: Int? = null,
    val danmakuString: String = danmaku.countText(),
    val time: Long? = null,
    val timeString: String = time.durationText(),
    val jumpToSeason: Boolean = false,
    val epId: Int? = null,
    val pubTime: Int? = null,
    val pubTimeString: String = if (pubTime != null && pubTime > 0) {
        SimpleDateFormat("yyyy-MM-dd").format(java.util.Date(pubTime * 1000L))
    } else "",
)

private fun Int?.countText() = when {
    this == null || this < 0 -> ""
    this >= 10_000 -> "${this / 10_000}万"
    else -> toString()
}

private fun Long?.durationText(): String {
    if (this == null || this <= 0) return ""
    val seconds = this / 1000
    val minutes = seconds / 60 % 60
    val hours = seconds / 3600
    return buildString(8) {
        if (hours > 0) append(hours).append(':')
        if (minutes < 10) append('0')
        append(minutes).append(':')
        if (seconds % 60 < 10) append('0')
        append(seconds % 60)
    }
}
