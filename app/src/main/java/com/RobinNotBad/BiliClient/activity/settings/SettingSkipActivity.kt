package com.RobinNotBad.BiliClient.activity.settings

import android.content.Intent
import android.os.Bundle
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.player.SkipOpEdPolicy
import com.RobinNotBad.BiliClient.player.SkipOpEdPrefs
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys

/**
 * 「跳过设置」二级页：片头片尾 + 可选功能自己追加的分组。
 *
 * 为什么单独一页：片头片尾是"到点跳走"这类设置里公开侧唯一确定的一项，行数不多但和其它
 * 播放器设置混在一起会淹没重点。入口在「选择播放器」页的「播放器界面」与「清晰度」之间。
 *
 * 页尾还会追加 [OptionalFeatures.settingsSections] 返回的分组：公开构建里它恒为空表，
 * 所以这一页就是纯片头片尾设置。
 */
class SettingSkipActivity : RefreshListActivity() {
    override val allowEdgeToEdgeRoundBottom: Boolean get() = true

    /** 设置项全表。列表位置与它一一对应，`list_choose` 回写时靠 position 反查（见 [applyListChooseResult]）。 */
    private val sections = ArrayList<SettingSection>()

    private var settingsAdapter: SettingsAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(getString(R.string.player_skip_page_name))

        recyclerView.setHasFixedSize(true)
        sections.addAll(buildSections())
        val adapter = SettingsAdapter(this, sections)
        settingsAdapter = adapter
        setAdapter(adapter)
        setRefreshing(false)
        RoundChoiceListOverlay.install(this, recyclerView, useNearestEdge = true)

        scrollToHighlight(sections, intent.getStringExtra("highlight"))
    }

    /**
     * 承接 `list_choose` 的选择结果。**不写这个回调就是「点了没反应」**——值不会被存下来，
     * 行上的当前值又会按存档重新算，于是看起来永远停在「关闭」。
     * 回写逻辑与分组页 / 播放器设置页共用 [applyListChooseResult]。
     */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // 提供方可在选择期间失效，按返回时有效的选项核对。onResume 会统一刷新。
        applyListChooseResult(requestCode, resultCode, data, buildSections()) { }
    }

    /**
     * 每次回到本页都重建一遍：开关可能刚在别处被改过，追加的分组也可能换了一批行。
     * 列表很短（十来行），重建比逐个跟踪状态便宜也更不容易漏。
     */
    override fun onResume() {
        super.onResume()
        sections.clear()
        sections.addAll(buildSections())
        settingsAdapter?.notifyDataSetChanged()
    }

    private fun buildSections(): List<SettingSection> {
        val out = ArrayList<SettingSection>(6)

        // ---- 片头片尾：番剧与普通投稿都生效，判据在 SkipOpEdPolicy ----
        out.add(SettingSection("title", getString(R.string.player_skip_section_op_ed), "", "", ""))
        if (SkipOpEdPrefs.FEATURE_ENABLED) {
            out.add(
                listChoose(
                    getString(R.string.player_s_skip_mode_name),
                    SettingsKeys.PLAYER_SKIP_OP_ED_MODE,
                    getString(R.string.player_s_skip_mode_desc),
                    SkipOpEdPrefs.currentMode().toString(),
                    listOf(
                        getString(R.string.player_s_skip_mode_off),
                        getString(R.string.player_s_skip_mode_op),
                        getString(R.string.player_s_skip_mode_ed),
                        getString(R.string.player_s_skip_mode_both),
                        getString(R.string.player_s_skip_mode_ask)
                    ),
                    listOf(
                        SkipOpEdPolicy.MODE_OFF.toString(),
                        SkipOpEdPolicy.MODE_OP.toString(),
                        SkipOpEdPolicy.MODE_ED.toString(),
                        SkipOpEdPolicy.MODE_BOTH.toString(),
                        SkipOpEdPolicy.MODE_ASK.toString()
                    )
                )
            )
        }

        // ---- 可选功能追加的分组（公开构建为空）----
        // 页尾的说明也由它们自己带：公开构建里这一页就是纯片头片尾，没有多余的话。
        out.addAll(OptionalFeatures.settingsSections())
        return out
    }

    /** 与 `PlayerSettingsGroups.listChoose` 同构：一行「点进去选一项」，值按字符串存档。 */
    private fun listChoose(
        name: String,
        key: String,
        desc: String,
        default: String,
        displayNames: List<String>,
        actualValues: List<String>
    ) = SettingSection(
        "list_choose", name, key, desc, default,
        SettingsAdapter.ListChooseHolder.ListChooseExtra(displayNames, actualValues)
    )
}
