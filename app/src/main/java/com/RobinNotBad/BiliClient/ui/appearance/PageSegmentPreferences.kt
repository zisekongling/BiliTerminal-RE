package com.RobinNotBad.BiliClient.ui.appearance

import androidx.annotation.StringRes
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 逐页控制可见性，不参与页面切换或分段条手势。 */
internal object PageSegmentPreferences {
    enum class Page(val key: String, @StringRes val label: Int, val defaultShown: Boolean) {
        SEARCH("show_search_header_segments", R.string.setting_page_segments_search, false),
        USER_DETAIL("show_user_detail_header_segments", R.string.setting_page_segments_user, false),
        BANGUMI("show_bangumi_header_segments", R.string.setting_page_segments_bangumi, true),
        MOVIE("show_movie_header_segments", R.string.setting_page_segments_movie, true)
    }

    fun isShown(page: Page): Boolean = SharedPreferencesUtil.getBoolean(page.key, page.defaultShown)
}
