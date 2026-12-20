package com.RobinNotBad.BiliClient.activity.settings

import android.content.Context
import android.os.Build
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.player.TextureFilterPolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 原「高级与实验」内的播放开关。分类变化时保留旧键、默认推导和生效范围。 */
internal fun legacyPlayerOptions(context: Context): List<SettingSection> {
    fun toggle(name: Int, desc: Int, key: String, default: Boolean) =
        SettingSection("switch", context.getString(name), key, context.getString(desc), default.toString())
    return listOf(
        toggle(R.string.settingtext_settinggroupactivity_069, R.string.desc_new_danmaku_api,
            SharedPreferencesUtil.NEW_DANMAKU_API, true),
        toggle(R.string.settingtext_settinggroupactivity_073, R.string.desc_player_rotate_software,
            SettingsKeys.DEV_PLAYER_ROTATE_SOFTWARE, false),
        toggle(R.string.setting_player_texture_linear_filter_name, R.string.desc_player_texture_linear_filter,
            SettingsKeys.PLAYER_TEXTURE_LINEAR_FILTER, TextureFilterPolicy.defaultEnabled(Build.VERSION.SDK_INT)),
        toggle(R.string.settingtext_settinggroupactivity_074, R.string.desc_player_viewpoints,
            SettingsKeys.PLAYER_SHOW_VIEWPOINTS, true),
        toggle(R.string.settingtext_settinggroupactivity_075, R.string.setting_lab_media_session,
            SharedPreferencesUtil.PLAYER_MEDIA_SESSION_ENABLE, false),
        toggle(R.string.settingtext_settinggroupactivity_076, R.string.desc_player_interaction_debug,
            SettingsKeys.PLAYER_INTERACTION_DEBUG, false)
    )
}
