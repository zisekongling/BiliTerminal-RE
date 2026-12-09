package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TranslatePrefs

class SettingRepliesActivity : RefreshListActivity() {

    @SuppressLint("MissingInflatedId", "SetTextI18n", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(getString(R.string.pagename_settingrepliesactivity_001))
        Log.e("debug", "进入评论区设置")

        val sectionList: List<SettingSection> = ArrayList<SettingSection>().apply {
            add(SettingSection("switch", "众生平等", SharedPreferencesUtil.NO_VIP_COLOR, getString(R.string.desc_no_vip_color), "false"))
            add(SettingSection("switch", "粉丝铭牌消失术", SharedPreferencesUtil.NO_MEDAL, getString(R.string.desc_no_medal), "false"))
            add(SettingSection("switch", "昵称不换行显示", SharedPreferencesUtil.REPLY_MARQUEE_NAME, getString(R.string.desc_reply_marquee_name), "true"))
            add(
                SettingSection(
                    "switch",
                    getString(R.string.setting_reply_translate_enable),
                    SettingsKeys.REPLY_TRANSLATE_ENABLE,
                    getString(R.string.desc_reply_translate_enable),
                    TranslatePrefs.DEFAULT_REPLY_TRANSLATE_ENABLED.toString()
                )
            )
            add(
                SettingSection(
                    "nav",
                    getString(R.string.setting_translate_entry),
                    "",
                    getString(R.string.desc_translate_entry),
                    "",
                    SettingsAdapter.NavExtra(R.drawable.icon_translate, {
                        startActivity(Intent(this@SettingRepliesActivity, SettingGroupActivity::class.java).apply {
                            putExtra("group_type", GROUP_TRANSLATE)
                            putExtra("group_title", getString(R.string.pagename_setting_translate))
                        })
                    })
                )
            )
        }

        recyclerView.setHasFixedSize(true)

        val adapter = SettingsAdapter(this, sectionList)
        setAdapter(adapter)

        setRefreshing(false)

        scrollToHighlight(sectionList, intent.getStringExtra("highlight"))
    }
}
