package com.RobinNotBad.BiliClient.util.display

/**
 * 设备大类（`device.category`）。
 *
 * 契约允许 watch / phone / dictionary_pen / other。本项目**不产出 dictionary_pen**：
 * 点读笔没有可靠的公开特征，硬猜只会把数据搞脏，拿不准一律归 other。
 */
object DisplayDeviceCategory {

    /** 主要做手表 / 儿童手表的品牌关键词（小写子串匹配）。 */
    val WATCH_BRAND_KEYWORDS = listOf(
        "xtc", "imoo", "小天才", "okii", "amazfit", "garmin", "ticwatch", "teemo",
        "abardeen", "糖猫", "360儿童"
    )

    /** 短边不小于这个 dp、且没有手表特征时按手机算。 */
    const val PHONE_MIN_SHORT_EDGE_DP = 320f

    fun of(watchUi: Boolean, shortEdgeDp: Float, brandHints: String): String {
        if (watchUi) return "watch"
        val hints = brandHints.lowercase()
        if (WATCH_BRAND_KEYWORDS.any { hints.contains(it) }) return "watch"
        if (shortEdgeDp >= PHONE_MIN_SHORT_EDGE_DP) return "phone"
        return "other"
    }
}
