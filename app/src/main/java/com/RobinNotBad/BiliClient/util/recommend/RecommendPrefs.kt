package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 推荐流相关的开关读取（默认值只在这里定义一次，调用点不要写死）。
 */
object RecommendPrefs {

    /** 「推荐视频去重」开关，默认开启：跨刷新、跨会话过滤已显示过的推荐视频。 */
    const val DEDUP_DEFAULT: Boolean = true

    /** 是否启用推荐视频去重（默认开启）。 */
    @JvmStatic
    fun dedupEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.RECOMMEND_DEDUP_ENABLE, DEDUP_DEFAULT)

    /** 「X 式重排」开关，默认关闭：它会打乱平台原本的排序，属于用户主动选择的功能。 */
    const val RERANK_DEFAULT: Boolean = false

    /** 是否启用 X 式重排。 */
    @JvmStatic
    fun rerankEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.RECOMMEND_RERANK_ENABLE, RERANK_DEFAULT)
}
