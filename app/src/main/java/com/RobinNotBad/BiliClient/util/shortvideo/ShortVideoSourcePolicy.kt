package com.RobinNotBad.BiliClient.util.shortvideo

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 短视频信息流的来源（控制台反馈 #344：「能把短视频改成自己的推荐页视频吗？」）。
 *
 * 两个来源共用同一套播放器与翻页链路（接口见 `activity/video/ShortVideoFeedSource`）：
 * - [Source.RECOMMEND_PAGE]：首页推荐流（跟随「推荐源」设置走网页 / APP / 混合），
 *   与自己刷推荐页看到的内容同源，**默认值**；
 * - [Source.STORY]：原来的竖屏短视频信息流（`x/v2/feed/index/story`），留作回退。
 *
 * 纯逻辑：不读资源、不发请求，JVM 单测直接跑（`ShortVideoSourcePolicyTest`）。
 */
object ShortVideoSourcePolicy {

    enum class Source {
        /** 推荐页视频（默认）。 */
        RECOMMEND_PAGE,

        /** 原竖屏短视频信息流。 */
        STORY
    }

    /** 存档键，登记在 [SettingsKeys] 里（设置键集中一处）。 */
    const val KEY = SettingsKeys.SHORT_VIDEO_SOURCE

    const val VALUE_RECOMMEND_PAGE = "recommend_page"
    const val VALUE_STORY = "story"

    /**
     * 默认来源：推荐页视频。
     *
     * 用户明确要求「这个功能默认开启」——装好/升级后直接就是推荐页视频，
     * 不需要先去设置里找开关；想回原来的竖屏流才需要手动切。
     */
    val DEFAULT: Source = Source.RECOMMEND_PAGE

    /** 设置页 `list_choose` 的存档值，顺序与 [displayNameRes] 一一对应。 */
    @JvmField
    val storedValues: List<String> = listOf(VALUE_RECOMMEND_PAGE, VALUE_STORY)

    /** 设置页显示名。 */
    @JvmField
    val displayNameRes: List<Int> = listOf(
        R.string.setting_short_video_source_recommend,
        R.string.setting_short_video_source_story
    )

    /** 存档值 → 来源；没存过、存了旧值或乱码一律按默认（推荐页视频）。 */
    @JvmStatic
    fun decide(stored: String?): Source =
        if (stored == VALUE_STORY) Source.STORY else Source.RECOMMEND_PAGE

    /** 当前设置。 */
    @JvmStatic
    fun configured(): Source = decide(SharedPreferencesUtil.getString(KEY, VALUE_RECOMMEND_PAGE))
}
