package dev.aaa1115910.biliapi.http.entity.home


import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Ignore ad payloads, tracking, and UI configuration. A non-video card can omit all fields.
@Serializable
data class RcmdIndexData(val items: List<RcmdItem>) {
    @Serializable
    data class RcmdItem(
        val args: Args? = null,
        @SerialName("card_goto") val cardGoto: String? = null,
        val cover: String? = null,
        @SerialName("cover_left_text_1") val coverLeftText1: String? = null,
        @SerialName("cover_left_text_2") val coverLeftText2: String? = null,
        @SerialName("cover_right_text") val coverRightText: String? = null,
        val idx: Int = -1,
        val title: String? = null,
        val param: String? = null
    ) {
        @Serializable
        data class Args(
            val aid: Long? = null,
            @SerialName("up_name") val upName: String? = null
        )
    }
}
