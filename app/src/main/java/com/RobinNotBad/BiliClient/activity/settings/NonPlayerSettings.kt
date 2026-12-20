package com.RobinNotBad.BiliClient.activity.settings

import android.content.Context
import androidx.annotation.StringRes
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.util.BangumiAutoJumpPolicy
import com.RobinNotBad.BiliClient.util.FolderPagePrefs
import com.RobinNotBad.BiliClient.util.LongPressPrefs
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalReportPrefs
import com.RobinNotBad.BiliClient.util.VirtualCollectionPrefs
import com.RobinNotBad.BiliClient.util.recommend.RecommendPrefs
import com.RobinNotBad.BiliClient.util.shortvideo.ShortVideoSourcePolicy

/** 从旧分组移出的选项。页面、搜索和旧入口共用标题、归属及可见条件。 */
object NonPlayerSettings {
    val groups = mapOf(
        "watch" to R.string.reorganize_groups_watch,
        "watch_back" to R.string.reorganize_groups_watch_back,
        "watch_long" to R.string.reorganize_groups_watch_long,
        "watch_perf" to R.string.reorganize_groups_watch_perf,
        "watch_input" to R.string.reorganize_groups_watch_input,
        "browse_search" to R.string.reorganize_groups_browse_search,
        "browse_recommend" to R.string.reorganize_groups_browse_recommend,
        "browse_favorites" to R.string.reorganize_groups_browse_favorites,
        "browse_follow" to R.string.reorganize_groups_browse_follow,
        "browse_images" to R.string.reorganize_groups_browse_images,
        "updates" to R.string.reorganize_groups_updates
    )

    val descriptions = mapOf(
        "watch" to R.string.reorganize_groups_watch_desc,
        "watch_back" to R.string.reorganize_groups_watch_back_desc,
        "watch_long" to R.string.reorganize_groups_watch_long_desc,
        "watch_perf" to R.string.reorganize_groups_watch_perf_desc,
        "watch_input" to R.string.reorganize_groups_watch_input_desc,
        "browse_search" to R.string.reorganize_groups_browse_search_desc,
        "browse_recommend" to R.string.reorganize_groups_browse_recommend_desc,
        "browse_favorites" to R.string.reorganize_groups_browse_favorites_desc,
        "browse_follow" to R.string.reorganize_groups_browse_follow_desc,
        "browse_images" to R.string.reorganize_groups_browse_images_desc,
        "updates" to R.string.reorganize_groups_updates_desc
    )

    /** 导航、选择行及需要动态默认值的开关由页面单独绑定。 */
    data class Row(
        val group: String,
        val key: String,
        @StringRes val title: Int,
        @StringRes val desc: Int,
        val default: Boolean?,
        val aliases: String = "",
        val legacy: String = "pref"
    ) {
        fun switch(context: Context): SettingSection = SettingSection(
            "switch", context.getString(title), key,
            context.getString(desc), requireNotNull(default).toString()
        )
    }

    val rows = listOf(
        Row("watch_back", SettingsKeys.BLOCK_RIGHT_SWIPE_BACK, R.string.setting_block_right_swipe_back,
            R.string.desc_block_right_swipe_back, false, "右划返回 右划退出 右滑退出 ROM 系统手势 侧滑返回"),
        Row("watch_back", SettingsKeys.BACK_DISABLE, R.string.settingtext_settingprefactivity_015,
            R.string.desc_back_disable, false),
        Row("watch_back", SettingsKeys.BACK_DOUBLE_EXIT, R.string.setting_back_double_exit,
            R.string.desc_back_double_exit, false),
        Row("watch_back", SettingsKeys.EXIT_TO_BACKGROUND, R.string.setting_exit_to_background,
            R.string.desc_exit_to_background, false),
        Row("watch_back", SettingsKeys.TOY_NO_SWIPE, R.string.setting_toy_no_swipe,
            R.string.desc_toy_no_swipe, true),
        Row("watch_back", SettingsKeys.THEME_HARDWARE_INPUT, R.string.theme_input_toggle,
            R.string.theme_input_desc, false, "表冠 方向键 主题实体输入"),
        Row("watch", "key_binding", R.string.setting_key_binding_name,
            R.string.desc_key_binding, null, "绑定按键 快捷键"),
        Row("watch_long", SettingsKeys.COPY_ENABLE, R.string.settingtext_settingprefactivity_002,
            R.string.desc_copy_enable, true),
        Row("watch_long", SettingsKeys.LONG_PRESS_PANEL_ENABLE, R.string.settingtext_settingprefactivity_003,
            R.string.desc_long_press_panel_enable, LongPressPrefs.DEFAULT_ENABLED),
        Row("watch_long", SettingsKeys.TOPBAR_LONG_PRESS_MODE, R.string.settingtext_settingprefactivity_029,
            R.string.desc_topbar_long_press_mode, null),
        Row("watch_perf", SharedPreferencesUtil.ASYNC_INFLATE_ENABLE, R.string.settingtext_settingprefactivity_019,
            R.string.desc_async_inflate_enable, true),
        Row("myspace", SettingsKeys.CREATIVE_ENABLE, R.string.pagename_creative_center,
            R.string.desc_creative_enable, true),
        Row("browse_search", SettingsKeys.SEARCH_SUGGESTIONS_ENABLE, R.string.settingtext_settingprefactivity_004,
            R.string.desc_search_suggestions_enable, true),
        Row("browse_search", SettingsKeys.SEARCH_HISTORY_ENABLE, R.string.reorganize_groups_search_history,
            R.string.desc_search_history_enable, true, "搜索历史 关闭历史 隐藏历史"),
        Row("browse_search", SharedPreferencesUtil.SEARCH_DEFAULT_CONTENT_ENABLE, R.string.settingtext_settingprefactivity_005,
            R.string.desc_search_default_content_enable, false),
        Row("info", SharedPreferencesUtil.LINK_ENABLE, R.string.settingtext_settingprefactivity_006,
            R.string.desc_link_enable, true),
        Row("browse_follow", SharedPreferencesUtil.RECENT_UP_DISPLAY_ENABLE, R.string.settingtext_settingprefactivity_011,
            R.string.desc_recent_up_display_enable, true),
        Row("browse_follow", SharedPreferencesUtil.FOLLOW_GROUP_MODE, R.string.settingtext_settingprefactivity_023,
            R.string.desc_follow_group_mode, false),
        Row("browse_images", SettingsKeys.UI_LONG_IMAGE_WIDTH_FILL, R.string.setting_long_image_width_fill_name,
            R.string.desc_long_image_width_fill, true),
        Row("browse_images", SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL, R.string.setting_image_preview_original_name,
            R.string.desc_image_preview_original, true),
        Row("browse_images", SettingsKeys.IMAGE_NO_LOAD_ONSCROLL, R.string.settingtext_settingprefactivity_018,
            R.string.desc_img_no_load_onscroll, true),
        Row("browse_images", SettingsKeys.IMAGE_REQUEST_JPG, R.string.settingtext_settingprefactivity_017,
            R.string.desc_img_request_jpg, false),
        Row("details", SharedPreferencesUtil.SNACKBAR_ENABLE, R.string.settingtext_settingprefactivity_020,
            R.string.reorganize_groups_notice_desc, true, "提示条 提示样式"),
        Row("download", SettingsKeys.SAVE_BAN_GALLERY, R.string.settingtext_settingprefactivity_016,
            R.string.desc_ban_gallery, true, "相册显示 隐藏视频"),
        Row("download", "refresh_gallery", R.string.reorganize_groups_refresh_gallery,
            R.string.reorganize_groups_refresh_gallery_desc, null, "刷新相册 相册显示"),
        Row("notify", SharedPreferencesUtil.MESSAGE_UPDATE_CHECK_ENABLE, R.string.settingtext_settingprefactivity_010,
            R.string.desc_message_update_check_enable, true, "检查未读 消息红点"),
        Row("notify", SharedPreferencesUtil.DYNAMIC_UPDATE_CHECK_ENABLE, R.string.settingtext_settingprefactivity_009,
            R.string.desc_dynamic_update_check_enable, true, "动态红点"),
        Row("notify", SharedPreferencesUtil.PRIVATE_MSG_AUTO_READ_ENABLE, R.string.settingtext_settingprefactivity_012,
            R.string.desc_private_msg_auto_read_enable, true),
        Row("notify", SettingsKeys.PRIVATE_MSG_INTERCEPT_TIP_ENABLE, R.string.settingtext_settingprefactivity_033,
            R.string.desc_private_msg_intercept_tip, true),
        Row("notify", SharedPreferencesUtil.NIGHT_REMINDER_ENABLE, R.string.settingtext_settingprefactivity_013,
            R.string.desc_night_reminder, true, "夜间提醒"),
        Row("disguise", SharedPreferencesUtil.PRIVACY_MODE, R.string.settingtext_settingprefactivity_007,
            R.string.desc_privacy_mode, false, "观看历史 历史记录"),
        Row("updates", SharedPreferencesUtil.AUTO_UPDATE_CHECK_ENABLE, R.string.text_update_background_check,
            R.string.text_update_background_check_desc, true),
        Row("watch_perf", PerformanceManager.KEY_HIGH_PERFORMANCE_MODE, R.string.settingtext_settinggroupactivity_060,
            R.string.desc_high_performance, null, "性能模式", legacy = "lab"),
        Row("watch_perf", SettingsKeys.POWER_SAVE_MODE, R.string.setting_power_save_mode,
            R.string.desc_power_save_mode, false, "省电 功耗 续航 电池", legacy = "lab"),
        Row("browse_recommend", SharedPreferencesUtil.RECOMMEND_DEDUP_ENABLE, R.string.settingtext_settinggroupactivity_062,
            R.string.desc_recommend_dedup, true, legacy = "lab"),
        Row("browse_recommend", SharedPreferencesUtil.RECOMMEND_RESTORE_HIDE, R.string.setting_recommend_restore_hide,
            R.string.desc_recommend_restore_hide, false, "回到上一批", legacy = "lab"),
        Row("browse_recommend", GROUP_RECOMMEND_KEYWORDS, R.string.setting_blocked_keywords,
            R.string.desc_blocked_keywords, null, "推荐屏蔽词", legacy = "lab"),
        Row("browse_recommend", SharedPreferencesUtil.RECOMMEND_SOURCE, R.string.settingtext_settinggroupactivity_063,
            R.string.settingtext_settinggroupactivity_064, null, "网页源 APP源 混合使用", legacy = "lab"),
        Row("browse_recommend", ShortVideoSourcePolicy.KEY, R.string.setting_short_video_source,
            R.string.desc_short_video_source, null, "短视频 来源 推荐 信息流 视频流", legacy = "lab"),
        Row("browse_recommend", SettingsKeys.RECOMMEND_RERANK_ENABLE, R.string.setting_recommend_rerank,
            R.string.desc_recommend_rerank, RecommendPrefs.RERANK_DEFAULT, legacy = "lab"),
        Row("info", SettingsKeys.DETAIL_AUTO_JUMP_BANGUMI, R.string.setting_detail_auto_jump_bangumi,
            R.string.desc_detail_auto_jump_bangumi, BangumiAutoJumpPolicy.DEFAULT_ENABLED, legacy = "lab"),
        Row("notify", SharedPreferencesUtil.PRIVATE_MSG_UNREAD_BADGE_ENABLE, R.string.settingtext_settinggroupactivity_070,
            R.string.desc_private_msg_unread_badge_enable, false, "未读标记 私信红点", legacy = "lab"),
        Row("notify", SharedPreferencesUtil.PRIVATE_MSG_NAME_MARQUEE, R.string.setting_private_msg_name_marquee,
            R.string.desc_private_msg_name_marquee, true, "昵称滚动", legacy = "lab"),
        Row("browse_favorites", VirtualCollectionPrefs.CLICK_PLAY, R.string.settingtext_settinggroupactivity_094,
            R.string.desc_virtual_collection_click_play, VirtualCollectionPrefs.DEFAULT_CLICK_PLAY, legacy = "lab"),
        Row("browse_favorites", VirtualCollectionPrefs.ENABLE, R.string.settingtext_settinggroupactivity_071,
            R.string.desc_virtual_collection, VirtualCollectionPrefs.DEFAULT_ENABLE, "收藏夹 缓存 文件夹 连播", legacy = "lab"),
        Row("download", FolderPagePrefs.ENABLE, R.string.reorganize_groups_cache_folder,
            R.string.desc_cache_folder_page, FolderPagePrefs.DEFAULT_ENABLE, legacy = "lab"),
        Row("disguise", SettingsKeys.TELEMETRY_ENABLE, R.string.setting_telemetry,
            R.string.desc_setting_telemetry, TerminalReportPrefs.DEFAULT_TELEMETRY_ENABLED, "匿名统计", legacy = "feedback"),
        Row("disguise", SettingsKeys.CRASH_REPORT_AUTO, R.string.setting_crash_auto,
            R.string.desc_setting_crash_auto, TerminalReportPrefs.DEFAULT_CRASH_REPORT_ENABLED, "崩溃上报", legacy = "feedback"),
        Row("disguise", SettingsKeys.FEEDBACK_ATTACH_MID, R.string.setting_feedback_attach_mid,
            R.string.desc_setting_feedback_attach_mid, false, "反馈附带账号 ID", legacy = "feedback")
    )

    fun visibleRows(): List<Row> = rows.filter { it.key != SettingsKeys.TOY_NO_SWIPE || OptionalFeatures.available }

    fun row(key: String): Row = rows.first { it.key == key }
}
