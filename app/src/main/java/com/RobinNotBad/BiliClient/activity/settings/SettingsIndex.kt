package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Intent
import androidx.annotation.StringRes
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.FeedbackActivity
import com.RobinNotBad.BiliClient.activity.feedback.FeedbackListActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.activity.settings.login.AccountAuditActivity
import com.RobinNotBad.BiliClient.activity.settings.login.AccountSwitchActivity
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.SponsorCategoryLabels
import com.RobinNotBad.BiliClient.ui.widget.IslandPolicy
import com.RobinNotBad.BiliClient.util.FeedbackUnread
import com.RobinNotBad.BiliClient.util.OptionalFeatures

/**
 * 全局设置搜索索引：集中维护「分组 / 子页面 / 内联设置项 / 叶子设置项」的可搜索条目。
 *
 * 条目 name 与各设置页中 SettingSection 的 name 保持一致，供搜索命中后跳转定位。
 */
object SettingsIndex {

    /**
     * 一条可搜索的设置。
     *
     * [keywords] 只参与匹配、不显示在结果里：给「用户嘴里的叫法」与「界面上的叫法」不一致的
     * 项目补别名（例如「播放器界面」也叫「播放器按钮」），避免为了可搜性去改界面文案。
     */
    data class Entry(
        val name: String,
        val desc: String = "",
        val keywords: String = "",
        val open: (Activity) -> Unit
    )

    /** 取界面文案资源。本索引只在 Activity 里构建，此时 BiliTerminal.context 必然已就绪。 */
    private fun text(@StringRes id: Int): String = BiliTerminal.context!!.getString(id)

    /**
     * 「界面与外观」的搜索条目：分组入口 + 组内每一项，全部从 [AppearanceTree] 派生。
     *
     * 以前这里是把这几十项的标题再抄一遍，靠「名字逐字一致」才能高亮定位；现在与设置页
     * 共用同一张表、同一个 `@StringRes`，不存在抄错一个字的可能。
     *
     * highlight 一律用 [AppearanceTree.Node.title] 取名，与页内 SettingSection.name 同源。
     */
    private fun appearanceEntries(): List<Entry> {
        val list = ArrayList<Entry>()
        for (group in AppearanceTree.GROUPS) {
            val groupTitle = text(group.title)
            // 分组本身：keywords 加上标题文字，搜分组名也能命中。
            list += Entry(groupTitle, text(group.desc), group.keywords + " " + groupTitle) { a ->
                openGroup(a, group.id, groupTitle, null)
            }
            for (node in AppearanceTree.nodesOf(group.id)) {
                // 灵动岛入口跟着功能总开关一起出现 / 消失（总闸在 IslandPolicy.FEATURE_ENABLED）
                if (IslandPolicy.FEATURE_ENABLED || node.gate != AppearanceTree.Gate.ISLAND_ENABLED) {
                    list += Entry(
                        text(node.title),
                        if (node.desc != 0) text(node.desc) else "",
                        node.keywords
                    ) { a -> openGroup(a, group.id, groupTitle, text(node.title)) }
                }
            }
        }
        return list
    }

    fun build(): List<Entry> {
        val list = ArrayList<Entry>()

        // 分组标题：搜索条目名与 openGroup 的 group_title 用的是同一份文案，
        // 抽成局部变量，免得同一个资源键在下面重复书写。
        val groupAccount = text(R.string.settingtext_settingmainactivity_003) // 账号与登录
        val groupUi = text(R.string.settingtext_settingmainactivity_005) // 界面与外观
        val groupContent = text(R.string.settingtext_settingmainactivity_007) // 内容与浏览
        val groupNotify = text(R.string.settingtext_settingmainactivity_009) // 通知设置
        val groupDownload = text(R.string.settingtext_settingmainactivity_011) // 缓存与下载
        val groupLab = text(R.string.settingtext_settingmainactivity_013) // 高级与实验
        val groupAbout = text(R.string.settingtext_settingmainactivity_015) // 关于与帮助
        val groupFeedback = text(R.string.settingtext_settinggroupactivity_082) // 反馈与统计

        // ---- 一级分组 ----
        list += Entry(text(R.string.settingtext_settingmainactivity_001), text(R.string.settingtext_settingmainactivity_002)) { a ->
            a.startActivity(Intent(a, SettingPlayerChooseActivity::class.java))
        }
        list += Entry(groupAccount, text(R.string.settingtext_settingmainactivity_004)) { a -> openGroup(a, "account", groupAccount) }
        list += Entry(groupUi, text(R.string.settingtext_settingmainactivity_006)) { a -> openGroup(a, "ui", groupUi) }
        list += Entry(groupContent, text(R.string.settingtext_settingmainactivity_008)) { a -> openGroup(a, "content", groupContent) }
        list += Entry(groupNotify, text(R.string.settingtext_settingmainactivity_010)) { a -> openGroup(a, GROUP_NOTIFY, groupNotify) }
        list += Entry(
            text(R.string.text_setting_disguise_group),
            text(R.string.desc_setting_disguise_index)
        ) { a ->
            openGroup(a, GROUP_DISGUISE, text(R.string.text_setting_disguise_group))
        }
        list += Entry(groupDownload, text(R.string.settingtext_settingmainactivity_012), keywords = "缓存与下载") { a -> openGroup(a, "download", groupDownload) }
        list += Entry(groupLab, text(R.string.settingtext_settingsindex_001)) { a -> openGroup(a, "lab", groupLab) }
        list += Entry(groupAbout, text(R.string.settingtext_settingmainactivity_016)) { a -> openGroup(a, "about", groupAbout) }
        // 「番剧设置」（26.11.07）：组内两页都在 private/ 里，与设置页那张卡片用同一条判断。
        // 不存在的组不收录，否则搜索会把用户送进一个点了没反应的页面。
        if (OptionalFeatures.thirdPartySettingsAvailable) {
            val groupBangumi = text(R.string.setting_bangumi_group)
            list += Entry(groupBangumi, text(R.string.desc_setting_bangumi_group)) { a ->
                openGroup(a, GROUP_BANGUMI, groupBangumi)
            }
            list += Entry(
                text(R.string.setting_bangumi_source_entry),
                text(R.string.desc_setting_bangumi_source_entry)
            ) { a ->
                openGroup(
                    a, GROUP_BANGUMI, groupBangumi,
                    text(R.string.setting_bangumi_source_entry)
                )
            }
            list += Entry(
                text(R.string.setting_bangumi_danmaku_entry),
                text(R.string.desc_setting_bangumi_danmaku_entry)
            ) { a ->
                openGroup(
                    a, GROUP_BANGUMI, groupBangumi,
                    text(R.string.setting_bangumi_danmaku_entry)
                )
            }
        }
        // 「数据迁移」（26.11）：整页在 private/ 里，不存在时不收录，理由同上。
        if (OptionalFeatures.migrationAvailable) {
            list += Entry(
                text(R.string.setting_migration_entry),
                text(R.string.desc_setting_migration_entry),
                "迁移 导入 旧版 换版本 分支 搬数据 备份 下载"
            ) { a ->
                OptionalFeatures.openMigration(a)
            }
        }

        // ---- 子页面 ----
        list += Entry(text(R.string.pagename_setting_player_choose), text(R.string.settingtext_settingsindex_002)) { a ->
            a.startActivity(Intent(a, SettingPlayerChooseActivity::class.java))
        }
        // 「播放器界面」（自定义播放器按钮布局）入口：26.11.06 曾藏起来，26.11.09 已恢复，
        // 入口在「选择播放器」页的卡片；这里同样保留可搜索条目。
        // 26.11.15：标题加「（实验性）」，并补「播放器按钮」这类用户口语别名（keywords 只参与匹配）。
        list += Entry(
            text(R.string.pagename_setting_player_ui),
            text(R.string.setting_player_ui_entry_desc),
            "播放器按钮 按钮设置 按钮布局 界面按钮 播放界面布局 实验 实验性 左列 右列 中间暂停键 画面元素 一组按钮 收纳格 更多"
        ) { a ->
            a.startActivity(Intent(a, SettingPlayerUiActivity::class.java))
        }
        // 界面一致性审查：整页逐条补录，与终端播放器页同口径。收注册表里的全部按钮（选择器卡片里
        // 每按钮一行）、五个画面元素行、「添加按钮 / 分组」与「恢复默认布局」；分区名这类行内文案
        // 不是设置项，补在上面的 keywords 里。该页目前不读 "highlight" extra：点条目只是把页面
        // 打开，不会滚到具体那一行。
        addLeafItems(list, text(R.string.pagename_setting_player_ui), SettingPlayerUiActivity::class.java,
            PlayerButtons.ALL.map { text(it.nameRes) } + listOf(
                text(R.string.setting_player_ui_label_topbar),
                text(R.string.setting_player_ui_label_progress),
                text(R.string.setting_player_ui_label_online),
                text(R.string.setting_player_ui_label_blank),
                text(R.string.setting_player_ui_label_play),
                text(R.string.setting_player_ui_add_slot),
                text(R.string.setting_player_ui_reset)
            ))
        list += Entry(text(R.string.settingtext_settingsindex_003), text(R.string.settingtext_settingsindex_004)) { a ->
            a.startActivity(Intent(a, SettingQualityActivity::class.java))
        }
        list += Entry(
            text(R.string.net_quality_wifi_title),
            text(R.string.net_quality_wifi_desc)
        ) { a ->
            a.startActivity(Intent(a, SettingQualityActivity::class.java))
        }
        list += Entry(
            text(R.string.net_quality_mobile_title),
            text(R.string.net_quality_mobile_desc)
        ) { a ->
            a.startActivity(Intent(a, SettingQualityActivity::class.java))
        }
        list += Entry(
            text(R.string.storage_entry_title),
            text(R.string.storage_entry_desc)
        ) { a ->
            a.startActivity(Intent(a, StorageActivity::class.java))
        }
        list += Entry(
            text(R.string.file_browser_entry_title),
            text(R.string.file_browser_entry_desc)
        ) { a ->
            a.startActivity(FileBrowserActivity.browse(a))
        }
        list += Entry(text(R.string.pagename_settingterminalplayeractivity_001), text(R.string.settingtext_settingsindex_005)) { a ->
            a.startActivity(Intent(a, SettingTerminalPlayerActivity::class.java))
        }
        list += Entry(
            text(R.string.btn_login_confirm),
            text(R.string.settingtext_settinggroupactivity_001)
        ) { a -> openGroup(a, "account", groupAccount, text(R.string.btn_login_confirm)) }
        list += Entry(text(R.string.pagename_account_switch), text(R.string.settingtext_settinggroupactivity_002)) { a ->
            a.startActivity(Intent(a, AccountSwitchActivity::class.java))
        }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_003),
            text(R.string.settingtext_settingsindex_006)
        ) { a -> openGroup(a, "account", groupAccount, text(R.string.settingtext_settinggroupactivity_003)) }
        // 「登录凭证状态」（26.11.15 补收录）：弹窗类条目，名字与页内 SettingSection.name 严格一致。
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_005),
            text(R.string.settingtext_settingsindex_083)
        ) { a -> openGroup(a, "account", groupAccount, text(R.string.settingtext_settinggroupactivity_005)) }
        // 「登录活动记录」（26.11.29，P3）：本地审计日志页，自带页面不必先跳分组
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_095),
            text(R.string.settingtext_settinggroupactivity_096)
        ) { a -> a.startActivity(Intent(a, AccountAuditActivity::class.java)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_097),
            text(R.string.settingtext_settinggroupactivity_098)
        ) { a ->
            openGroup(
                a,
                "account",
                text(R.string.settingtext_settingmainactivity_003),
                text(R.string.settingtext_settinggroupactivity_097)
            )
        }
        // 「每日自动领取大会员经验」（26.12.12）：在「账号与登录」的大会员段里。
        // 非大会员时页内那一行是禁用的，但搜索条目仍保留——用户搜「大会员 经验」找到它，
        // 跳过去正好看到「仅大会员可用」的说明，比搜不到更解释得清。
        list += Entry(
            text(R.string.setting_vip_experience_auto_name),
            text(R.string.desc_vip_experience_auto_claim)
        ) { a -> openGroup(a, "account", groupAccount, text(R.string.setting_vip_experience_auto_name)) }
        list += Entry(text(R.string.pagename_setting_menu), text(R.string.settingtext_settinggroupactivity_041)) { a ->
            a.startActivity(Intent(a, SettingMenuActivity::class.java))
        }
        list += Entry(text(R.string.pagename_settingmyspaceactivity_001), text(R.string.settingtext_settingsindex_007)) { a ->
            a.startActivity(Intent(a, SettingMySpaceActivity::class.java))
        }
        list += Entry(text(R.string.pagename_setting_search), text(R.string.settingtext_settinggroupactivity_043)) { a ->
            a.startActivity(Intent(a, SettingSearchActivity::class.java))
        }
        list += Entry(text(R.string.pagename_settinginfoactivity_001), text(R.string.settingtext_settinggroupactivity_044)) { a ->
            a.startActivity(Intent(a, SettingInfoActivity::class.java))
        }
        list += Entry(text(R.string.pagename_settingrepliesactivity_001), text(R.string.settingtext_settinggroupactivity_045)) { a ->
            a.startActivity(Intent(a, SettingRepliesActivity::class.java))
        }
        list += Entry(text(R.string.settingtext_settinggroupactivity_046), text(R.string.settingtext_settinggroupactivity_047)) { a ->
            a.startActivity(Intent(a, SettingPrefActivity::class.java))
        }
        list += Entry(text(R.string.pagename_about), text(R.string.settingtext_settinggroupactivity_077)) { a ->
            a.startActivity(Intent(a, AboutActivity::class.java))
        }
        list += Entry(text(R.string.pagename_update_check), text(R.string.settingtext_settinggroupactivity_079)) { a ->
            a.startActivity(Intent(a, UpdateActivity::class.java))
        }
        // 「更新通道」（26.11.15 补收录）：在「关于与帮助」页里，是稳定 / 测试 / 实验三档下拉。
        list += Entry(
            text(R.string.setting_update_channel),
            text(R.string.settingtext_settingsindex_094)
        ) { a -> openGroup(a, "about", groupAbout, text(R.string.setting_update_channel)) }
        // 「静默下载更新」（26.11.16）：开关在「关于与帮助」页里，靠 highlight 定位到那一项
        list += Entry(
            text(R.string.setting_silent_update),
            text(R.string.desc_setting_silent_update)
        ) { a -> openGroup(a, "about", groupAbout, text(R.string.setting_silent_update)) }
        list += Entry(text(R.string.pagename_announcementsactivity_001), text(R.string.settingtext_settinggroupactivity_080)) { a ->
            a.startActivity(Intent(a, AnnouncementsActivity::class.java))
        }
        // 「反馈与统计」（26.10.16 起独立成屏）：入口 + 叶子项，全局搜索都要能找到。
        // 叶子项靠 highlight 按项名滚动定位，所以名字必须与 buildFeedbackGroup() 里的
        // SettingSection.name 严格一致（同「通知设置」那两条的做法）。
        list += Entry(groupFeedback, text(R.string.settingtext_settingsindex_008)) { a ->
            openGroup(a, GROUP_FEEDBACK, groupFeedback)
        }
        list += Entry(text(R.string.pagename_feedback), text(R.string.feedback_entry_desc)) { a ->
            a.startActivity(Intent(a, FeedbackActivity::class.java))
        }
        // 「我的反馈」（26.10.16 新增）：独立 Activity 子页面，按 AGENTS 约定要进搜索索引
        list += Entry(
            text(R.string.feedback_mine_entry_title),
            text(R.string.feedback_mine_entry_desc) + FeedbackUnread.badgeSuffix()
        ) { a ->
            a.startActivity(Intent(a, FeedbackListActivity::class.java))
        }
        list += Entry(text(R.string.setting_telemetry), text(R.string.settingtext_settingsindex_009)) { a ->
            openGroup(a, GROUP_FEEDBACK, groupFeedback, text(R.string.setting_telemetry))
        }
        list += Entry(text(R.string.setting_crash_auto), text(R.string.settingtext_settingsindex_010)) { a ->
            openGroup(a, GROUP_FEEDBACK, groupFeedback, text(R.string.setting_crash_auto))
        }
        list += Entry(text(R.string.setting_feedback_attach_mid), text(R.string.settingtext_settingsindex_011)) { a ->
            openGroup(a, GROUP_FEEDBACK, groupFeedback, text(R.string.setting_feedback_attach_mid))
        }
        list += Entry(text(R.string.pagename_tutorial_manager), text(R.string.settingtext_settinggroupactivity_081)) { a ->
            a.startActivity(Intent(a, TutorialManagerActivity::class.java))
        }

        // ---- 界面与外观 ----
        // 分组入口与组内每一项全部由 AppearanceTree 派生（见 appearanceEntries()），不再逐条硬编码：
        // 标题与设置页取同一个 @StringRes，改文案不会让搜索跳不过去。
        list += appearanceEntries()
        // 顶栏灵动岛子页的叶子项：树里只有入口那一行（layout_size 组的 island 节点，已随树派生收录），
        // 子页里的 5 个筛选开关与轮换间隔仍要能搜到。
        // 26.11.08 曾暂时关闭并隐藏入口，26.11.09 恢复，
        // 26.11.15 用户要求「隐藏并永久关闭」——总闸在 IslandPolicy.FEATURE_ENABLED，这里跟着一起消失。
        if (IslandPolicy.FEATURE_ENABLED) {
            val islandTitle = text(R.string.setting_topbar_island)
            list += Entry(
                text(R.string.island_setting_playing),
                text(R.string.island_setting_playing_desc)
            ) { a -> openGroup(a, GROUP_ISLAND, islandTitle, text(R.string.island_setting_playing)) }
            list += Entry(
                text(R.string.island_setting_downloading),
                text(R.string.island_setting_downloading_desc)
            ) { a -> openGroup(a, GROUP_ISLAND, islandTitle, text(R.string.island_setting_downloading)) }
            list += Entry(
                text(R.string.island_setting_unread),
                text(R.string.island_setting_unread_desc)
            ) { a -> openGroup(a, GROUP_ISLAND, islandTitle, text(R.string.island_setting_unread)) }
            list += Entry(
                text(R.string.island_setting_battery),
                text(R.string.island_setting_battery_desc)
            ) { a -> openGroup(a, GROUP_ISLAND, islandTitle, text(R.string.island_setting_battery)) }
            list += Entry(
                text(R.string.island_setting_announcement),
                text(R.string.island_setting_announcement_desc)
            ) { a -> openGroup(a, GROUP_ISLAND, islandTitle, text(R.string.island_setting_announcement)) }
            list += Entry(
                text(R.string.island_setting_rotate_name),
                text(R.string.island_setting_rotate_desc)
            ) { a -> openGroup(a, GROUP_ISLAND, islandTitle, text(R.string.island_setting_rotate_name)) }
        }

        // ---- 伪装与安全 内联项（26.11.15 补收录）----
        // 三处名字与 buildDisguiseGroup() 里的 SettingSection.name 逐字一致。
        list += Entry(
            text(R.string.text_setting_disguise_enabled),
            text(R.string.settingtext_settingsindex_088)
        ) { a -> openGroup(a, GROUP_DISGUISE, text(R.string.text_setting_disguise_group), text(R.string.text_setting_disguise_enabled)) }
        list += Entry(
            text(R.string.text_setting_disguise_silent),
            text(R.string.settingtext_settingsindex_101)
        ) { a -> openGroup(a, GROUP_DISGUISE, text(R.string.text_setting_disguise_group), text(R.string.text_setting_disguise_silent)) }
        list += Entry(
            text(R.string.text_setting_disguise_style),
            text(R.string.settingtext_settingsindex_089)
        ) { a -> openGroup(a, GROUP_DISGUISE, text(R.string.text_setting_disguise_group), text(R.string.text_setting_disguise_style)) }
        list += Entry(
            text(R.string.text_setting_disguise_code),
            text(R.string.settingtext_settingsindex_090)
        ) { a -> openGroup(a, GROUP_DISGUISE, text(R.string.text_setting_disguise_group), text(R.string.text_setting_disguise_code)) }

        // ---- 缓存与下载 内联项 ----
        list += Entry(
            text(R.string.aria2_enable),
            text(R.string.settingtext_settingsindex_021)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.aria2_enable)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_052),
            text(R.string.settingtext_settingsindex_022)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.settingtext_settinggroupactivity_052)) }
        // 断线自动重连（26.12.09）：搜索也要能找到，否则关了开关的人想开回去只能凭记忆翻分组。
        list += Entry(
            text(R.string.download_auto_reconnect),
            text(R.string.download_auto_reconnect_desc)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.download_auto_reconnect)) }
        list += Entry(
            text(R.string.aria2_split),
            text(R.string.settingtext_settingsindex_025)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.aria2_split)) }
        list += Entry(
            text(R.string.cache_quick_mode),
            text(R.string.settingtext_settingsindex_026),
            keywords = "长按视频快速缓存"
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.cache_quick_mode)) }
        // 26.12.10：原先另有一条指向不存在设置项的「最大同时下载数」索引，已删；旧叫法补进 keywords，
        // 搜老说法仍能命中本条（keywords 只参与匹配、不显示）。
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_054),
            text(R.string.settingtext_settingsindex_027),
            keywords = "最大同时下载数"
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.settingtext_settinggroupactivity_054)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_055),
            text(R.string.settingtext_settingsindex_030)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.settingtext_settinggroupactivity_055)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_057),
            text(R.string.settingtext_settingsindex_031),
            keywords = "缓存路径 视频缓存保存路径"
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.settingtext_settinggroupactivity_057)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_058),
            text(R.string.settingtext_settingsindex_032)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.settingtext_settinggroupactivity_058)) }
        // 26.11.15 补收录：默认缓存画质（长按缓存 / 批量下载都读它）与存储权限授权入口。
        // 26.12.10：原先另有一条指向不存在设置项的「默认缓存质量」索引，已删；旧叫法补进 keywords。
        list += Entry(
            text(R.string.cache_default_quality),
            text(R.string.settingtext_settingsindex_091),
            keywords = "默认缓存质量 默认缓存画质"
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.cache_default_quality)) }
        list += Entry(
            text(R.string.setting_btn_storage_permission),
            text(R.string.settingtext_settingsindex_092)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.setting_btn_storage_permission)) }
        // 反馈 #211：缓存页自动刷新开关（默认开）。设置页里的总搜索也要能找到它，
        // 否则关了开关的人下次想开回去只能凭记忆翻分组。
        list += Entry(
            text(R.string.storage_refresh_auto_title),
            text(R.string.storage_refresh_auto_desc)
        ) { a -> openGroup(a, "download", groupDownload, text(R.string.storage_refresh_auto_title)) }

        // ---- 高级与实验 内联项 ----
        // 新版播放器的三个入口（新版播放器 / 沉浸细进度线 / 界面形态）26.11.22 起已移除并强制关，
        // 搜索里也不再给出直达条目；恢复见 player/PlayerUiSwitch.kt。
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_060),
            text(R.string.settingtext_settingsindex_033)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_060)) }
        // 反馈 #344：短视频来源（默认「推荐页视频」）。放在索引里，搜索「短视频」「来源」都能直达。
        list += Entry(
            text(R.string.setting_short_video_source),
            text(R.string.desc_short_video_source),
            "短视频 来源 推荐 信息流 视频流"
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.setting_short_video_source)) }
        list += Entry(
            text(R.string.setting_power_save_mode),
            text(R.string.desc_power_save_mode),
            "省电 功耗 续航 省电模式 电池"
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.setting_power_save_mode)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_062),
            text(R.string.settingtext_settingsindex_034)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_062)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_063),
            text(R.string.settingtext_settingsindex_035)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_063)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_069),
            text(R.string.settingtext_settingsindex_036)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_069)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_070),
            text(R.string.settingtext_settinggroupactivity_070)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_070)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_071),
            text(R.string.settingtext_settingsindex_037)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_071)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_094),
            text(R.string.settingtext_settingsindex_082)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_094)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_073),
            text(R.string.settingtext_settingsindex_038)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_073)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_074),
            text(R.string.settingtext_settingsindex_039)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_074)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_075),
            text(R.string.settingtext_settingsindex_040)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_075)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_076),
            text(R.string.settingtext_settingsindex_041)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.settingtext_settinggroupactivity_076)) }
        // 「缓存页文件夹入口」（26.11.15 补收录）：页内名字是尚未进 strings.xml 的中文字面量，
        // 这里必须用同一个字面量当匹配键（SettingText 没有映射，两边显示的就是这个字面量）。
        list += Entry(
            "缓存页文件夹入口",
            text(R.string.settingtext_settingsindex_093)
        ) { a -> openGroup(a, "lab", groupLab, "缓存页文件夹入口") }
        // 「纹理线性过滤」（26.12.06 补收录）：页内此前是尚未进 strings.xml 的字面量；界面一致性审查后
        // 名字已补进 strings.xml，页内字面量同步换成同一资源（值逐字相同，按名高亮不受影响）。
        list += Entry(
            text(R.string.setting_player_texture_linear_filter_name),
            text(R.string.desc_player_texture_linear_filter)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.setting_player_texture_linear_filter_name)) }
        // 「私信名字跑马灯」（界面一致性审查补收录）：在「功能开关」段，页内名字与 SettingSection.name 同源。
        list += Entry(
            text(R.string.setting_private_msg_name_marquee),
            text(R.string.desc_private_msg_name_marquee)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.setting_private_msg_name_marquee)) }
        // 注：圆屏列表 / 弹窗按钮并排 / 弹窗标题跑马灯 / 卡片显示时长 / 表情动图 这五项已随
        // 「界面与外观」重做并入 AppearanceTree（layout_size 的 round_list、details 的 dialog_row /
        // dialog_marquee / card_duration / emote），由 appearanceEntries() 派生，这里不再硬编码。
        // 「X 式重排」（26.11.21，默认关）：设置页那行的 name 同样取自这个资源。
        list += Entry(
            text(R.string.setting_recommend_rerank),
            text(R.string.desc_recommend_rerank)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.setting_recommend_rerank)) }
        list += Entry(
            text(R.string.setting_recommend_restore_hide),
            text(R.string.desc_recommend_restore_hide)
        ) { a -> openGroup(a, "lab", groupLab, text(R.string.setting_recommend_restore_hide)) }
        // 「屏蔽的作者」是「高级与实验」的**子页**，没有高亮项可落，直接打开。
        list += Entry(
            text(R.string.setting_blocked_authors),
            text(R.string.desc_blocked_authors)
        ) { a -> openGroup(a, "recommend_block", text(R.string.setting_blocked_authors)) }
        // 「推荐屏蔽词」（反馈 #467）同样是子页，且整页只有「添加」与「点一行删除」两类行，
        // 没有可高亮的单条设置项，所以也直接打开子页。
        list += Entry(
            text(R.string.setting_blocked_keywords),
            text(R.string.desc_blocked_keywords)
        ) { a -> openGroup(a, "recommend_keywords", text(R.string.setting_blocked_keywords)) }

        // ---- 叶子设置项（独立设置页）----
        // 26.11.07：详情页动作区两个默认隐藏的入口。名字必须与 SettingInfoActivity 里
        // SettingSection.name 严格一致——那两处都取同一批字符串资源，改名只需改资源。
        val detailLeaves = mutableListOf(
            text(R.string.settingtext_settinginfoactivity_001),
            text(R.string.settingtext_settinginfoactivity_002),
            text(R.string.settingtext_settinginfoactivity_003),
            text(R.string.settingtext_settinginfoactivity_004),
            text(R.string.settingtext_settinginfoactivity_005),
            text(R.string.settingtext_settinginfoactivity_006),
            text(R.string.settingtext_settinginfoactivity_007),
            text(R.string.setting_detail_note_entry),
            text(R.string.setting_detail_like_card_ring)
        )
        // 「分享到其他设备」只在带私有功能的构建里存在（设置页那条也一样），
        // 公开构建不收录，否则搜索会把用户送进一个点了没反应的开关。
        if (OptionalFeatures.available) {
            detailLeaves += text(R.string.setting_detail_share_row_entry)
        }
        addLeafItems(list, text(R.string.pagename_settinginfoactivity_001), SettingInfoActivity::class.java, detailLeaves)
        addLeafItems(list, text(R.string.pagename_settingrepliesactivity_001), SettingRepliesActivity::class.java, listOf(
            text(R.string.settingtext_settingrepliesactivity_001),
            text(R.string.settingtext_settingrepliesactivity_002),
            text(R.string.settingtext_settingrepliesactivity_003),
            text(R.string.setting_reply_translate_enable)
        ))
        val translateTitle = text(R.string.pagename_setting_translate)
        list += Entry(
            text(R.string.setting_translate_entry),
            text(R.string.desc_translate_entry),
            "评论翻译 Index-Translate 大模型 翻译引擎 语种"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle) }
        list += Entry(
            text(R.string.setting_translate_engine),
            text(R.string.desc_translate_engine),
            "Index-Translate gRPC 翻译接口 引擎"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_engine)) }
        list += Entry(
            text(R.string.setting_translate_target_lang),
            text(R.string.desc_translate_target_lang),
            "译文语言 目标语种 中文 英语 日语"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_target_lang)) }
        list += Entry(
            text(R.string.setting_translate_source_lang),
            text(R.string.desc_translate_source_lang),
            "源语种 原文语言 自动检测"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_source_lang)) }
        list += Entry(
            text(R.string.setting_translate_model),
            text(R.string.desc_translate_model),
            "model 35B 9B 2B 模型"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_model)) }
        list += Entry(
            text(R.string.setting_translate_instruction),
            text(R.string.desc_translate_instruction),
            "instruction prompt 提示词 指令约束"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_instruction)) }
        list += Entry(
            text(R.string.setting_translate_glossary),
            text(R.string.desc_translate_glossary),
            "glossary 专有名词 术语表"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_glossary)) }
        list += Entry(
            text(R.string.setting_translate_max_tokens),
            text(R.string.desc_translate_max_tokens),
            "max_tokens token 长度"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_max_tokens)) }
        list += Entry(
            text(R.string.setting_translate_temperature),
            text(R.string.desc_translate_temperature),
            "temperature 温度 随机性"
        ) { a -> openGroup(a, GROUP_TRANSLATE, translateTitle, text(R.string.setting_translate_temperature)) }
        addLeafItems(list, text(R.string.settingtext_settinggroupactivity_046), SettingPrefActivity::class.java, listOf(
            text(R.string.settingtext_settingprefactivity_002),
            text(R.string.settingtext_settingprefactivity_003),
            text(R.string.settingtext_settingprefactivity_029),
            text(R.string.pagename_creative_center),
            text(R.string.settingtext_settingprefactivity_004),
            text(R.string.settingtext_settingprefactivity_005),
            text(R.string.settingtext_settingprefactivity_006),
            text(R.string.settingtext_settingprefactivity_007),
            text(R.string.settingtext_settingprefactivity_009),
            text(R.string.settingtext_settingprefactivity_010),
            text(R.string.settingtext_settingprefactivity_011),
            text(R.string.settingtext_settingprefactivity_012),
            text(R.string.settingtext_settingprefactivity_013),
            text(R.string.text_update_background_check),
            text(R.string.settingtext_settingprefactivity_015),
            text(R.string.settingtext_settingprefactivity_016),
            text(R.string.settingtext_settingprefactivity_017),
            text(R.string.settingtext_settingprefactivity_018),
            text(R.string.settingtext_settingprefactivity_019),
            text(R.string.settingtext_settingprefactivity_020),
            text(R.string.settingtext_settingprefactivity_023),
            text(R.string.settingtext_settingprefactivity_025),
            text(R.string.settingtext_settingprefactivity_026),
            text(R.string.settingtext_settingprefactivity_027),
            // 「私信拦截提示」（26.11.15 补收录）：在「更新提醒」段里，此前漏收。
            text(R.string.settingtext_settingprefactivity_033),
            // 「搜索历史」「表冠兼容模式」（26.11.23 补收录）：这两行的名字此前是直接写死的中文、
            // 没有对应的 settingtext_* 资源，按资源名逐条收录时漏掉了——设置首页搜「搜索历史」
            // 一条都不命中，用户只能靠「内容与浏览 → 通用偏好」一层层点进去。
            // 界面一致性审查：名字已补进 strings.xml，页内字面量同步换成同一资源（值逐字相同）。
            text(R.string.setting_search_history_name),
            text(R.string.setting_ui_rotatory_compat_name),
            // 「玩具页禁用右划返回」（界面一致性审查补收录）：名字与页内 SettingSection.name 同源。
            text(R.string.setting_toy_no_swipe),
            // 表冠缩放（26.12.08）：图片/视频两个开关 + 两条灵敏度，名字与页内 SettingSection.name 一致。
            text(R.string.setting_crown_image_zoom_name),
            text(R.string.setting_crown_video_zoom_name),
            text(R.string.setting_crown_image_step_name),
            text(R.string.setting_crown_video_step_name),
            // 长图按宽填满屏宽（26.12.12）：同一页「交互优化」段，名字与页内 SettingSection.name 同源。
            text(R.string.setting_long_image_width_fill_name),
            // 图片按原比例预览（26.12.12）：同一段，评论区 / 动态首图不再压成横幅。
            text(R.string.setting_image_preview_original_name),
            // 联动按键入口行（同一页的「交互优化」段）。
            text(R.string.setting_key_binding_name),
            // 主页面退出保护与退后台（26.12.09，反馈 #502）
            text(R.string.setting_back_double_exit),
            text(R.string.setting_exit_to_background)
        ) + listOfNotNull(OptionalFeatures.inputPreference(BiliTerminal.context!!)?.name))
        // 「通知设置」分组的叶子项：全局搜索要能找到这两个开关。
        // 跳转目标是 SettingGroupActivity（分组页），靠 highlight 按项名滚动定位——
        // 所以这里的名字必须与 buildNotifyGroup() 里的 SettingSection.name 严格一致。
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_049),
            text(R.string.settingtext_settingsindex_042)
        ) { a -> openGroup(a, GROUP_NOTIFY, groupNotify, text(R.string.settingtext_settinggroupactivity_049)) }
        list += Entry(
            text(R.string.settingtext_settinggroupactivity_050),
            text(R.string.settingtext_settingsindex_043)
        ) { a -> openGroup(a, GROUP_NOTIFY, groupNotify, text(R.string.settingtext_settinggroupactivity_050)) }
        // 低电量提醒（26.12.08）：阈值开关 + 档位选择，同样按项名高亮定位。
        list += Entry(
            text(R.string.setting_battery_low_name),
            text(R.string.desc_battery_low)
        ) { a -> openGroup(a, GROUP_NOTIFY, groupNotify, text(R.string.setting_battery_low_name)) }
        list += Entry(
            text(R.string.setting_battery_low_threshold_name),
            text(R.string.desc_battery_low_threshold)
        ) { a -> openGroup(a, GROUP_NOTIFY, groupNotify, text(R.string.setting_battery_low_threshold_name)) }
        // 「下载失败提示」（界面一致性审查补收录）：紧跟在「低电量」段后面一行，此前索引里没有。
        // 名字必须与 buildNotifyGroup() 里的 SettingSection.name 严格一致。
        list += Entry(
            text(R.string.setting_download_fail_notify_name),
            text(R.string.desc_download_fail_notify)
        ) { a -> openGroup(a, GROUP_NOTIFY, groupNotify, text(R.string.setting_download_fail_notify_name)) }

        addLeafItems(list, text(R.string.pagename_settingterminalplayeractivity_001), SettingTerminalPlayerActivity::class.java, listOf(
            // 组标题（页内按八组带标题展开，点组名直接滚到那一组开头）
            text(R.string.setting_player_group_gesture),
            text(R.string.setting_player_group_skip),
            text(R.string.setting_player_group_display),
            text(R.string.setting_player_group_decode),
            text(R.string.setting_player_group_toolbar),
            text(R.string.settingtext_settingsindex_044),
            text(R.string.setting_player_longpress_speed_name),
            text(R.string.settingtext_settingsindex_045),
            text(R.string.settingtext_settingsindex_046),
            text(R.string.settingtext_settingsindex_047),
            text(R.string.settingtext_settingsindex_048),
            // 手势组里此前漏收录的三项（26.11.06 补）：名字与页内 SettingSection.name 严格一致
            text(R.string.settingtext_settingterminalplayeractivity_004),
            text(R.string.setting_player_swipe_seek_scale_name),
            // 「播放默认值」分组：开播时自动应用，各项名字与页内 SettingSection.name 严格一致（搜索靠名字定位）
            text(R.string.settingtext_settingsindex_049),
            text(R.string.settingtext_settingsindex_050),
            text(R.string.settingtext_settingsindex_051),
            text(R.string.settingtext_settingsindex_052),
            text(R.string.settingtext_settingsindex_053),
            text(R.string.settingtext_settingsindex_054),
            text(R.string.settingtext_settingsindex_055),
            text(R.string.settingtext_settingsindex_056),
            text(R.string.settingtext_settingsindex_057),
            text(R.string.settingtext_settingsindex_058),
            text(R.string.settingtext_settingsindex_059),
            text(R.string.settingtext_settingsindex_060),
            text(R.string.settingtext_settingsindex_061),
            text(R.string.settingtext_settingsindex_062),
            text(R.string.settingtext_settingsindex_063),
            // 倍速选了「自定义…」后填数值的那一行（反馈 #287）；名字与页内 SettingSection.name 一致。
            text(R.string.setting_player_custom_speed),
            // 「自动跳过片头片尾」26.10.10 撤回时摘掉过，26.10.22 恢复（默认关闭）。
            // 关键词必须与页内 SettingSection.name 严格一致，否则搜索命中定位不到。
            text(R.string.settingtext_settingsindex_064),
            text(R.string.player_s_skip_mode_name),

            text(R.string.settingtext_settingsindex_065),
            text(R.string.settingtext_settingsindex_066),
            text(R.string.settingtext_settingsindex_067),
            text(R.string.settingtext_settingsindex_068),
            text(R.string.settingtext_settingsindex_069),
            text(R.string.settingtext_settingsindex_070),
            text(R.string.settingtext_settingsindex_071),
            text(R.string.settingtext_settingsindex_072),
            // 弹幕组里此前漏收录的三项（26.11.06 补）
            text(R.string.player_port_danmaku_guard_name),
            text(R.string.player_port_live_danmaku_factor_name),
            text(R.string.danmaku_cache_limit_name),
            // 批次 3（26.11.06）新增的三项：名字必须与页内 SettingSection.name 严格一致
            text(R.string.danmaku_self_border_name),
            text(R.string.player_s_longpress_switch_name),
            text(R.string.player_s_hint_scale_name),
            text(R.string.settingtext_settingsindex_073),
            text(R.string.settingtext_settingsindex_074),
            text(R.string.settingtext_settingsindex_075),
            text(R.string.settingtext_settingsindex_081),
            text(R.string.settingtext_settingsindex_080),
            // 顶部标题栏三件套（26.11.06 新增，名字与页内 SettingSection.name 严格一致）
            text(R.string.setting_player_ui_show_title),
            text(R.string.setting_player_ui_show_battery),
            text(R.string.setting_player_ui_battery_percent),
            text(R.string.setting_player_ui_show_clock),
            // 26.11.15 补收录的 7 项：返回键退出、快进步长、弹幕屏蔽词、短视频弹幕三项、弹幕停留时长。
            // 名字与 PlayerSettingsGroups.kt 里的 SettingSection.name 严格一致（都取同一批资源）。
            // 注意「复制播放器诊断信息」不收录：它只在 PLAYER_INTERACTION_DEBUG 打开时才出现，
            // 收进来会让搜索把人送进一个点了没反应的项。
            text(R.string.setting_player_back_key_exit),
            text(R.string.player_port_seek_step_name),
            text(R.string.player_port_danmaku_block_words_name),
            // 弹幕等级屏蔽（26.12.12）：与屏蔽词同一组，名字与页内 SettingSection.name 同源
            text(R.string.player_port_danmaku_min_level_name),
            text(R.string.setting_player_danmaku_shortvideo_separate),
            text(R.string.setting_player_danmaku_shortvideo_maxline),
            text(R.string.setting_player_danmaku_shortvideo_allow_overlap),
            text(R.string.setting_player_danmaku_speed),
            text(R.string.setting_player_danmaku_fps),
            // 反馈 #241「后台播放通知条」：名字与 PlayerSettingsGroups 里的 SettingSection.name 同源。
            text(R.string.setting_player_playback_notification),
            // 静音播放组（26.12.08；26.12.10 起含「声音输出」三档）：名字与
            // PlayerSettingsGroups.silent() 里的 SettingSection.name 同源。
            // 「声音输出」原先在「选择播放器」页、这里没收录，导致搜「完全静音」「仅蓝牙」都搜不到。
            text(R.string.setting_audio_output_mode),
            text(R.string.setting_player_mute_mode),
            text(R.string.setting_player_default_mute),
            text(R.string.setting_player_speaker_warn),
            // 调音面板两项（26.12.10 从静音组挪回「手势与滑动」组）：索引本身是平铺的，
            // 收录只看名字，位置只是阅读顺序，不影响搜索命中与定位。
            text(R.string.setting_player_volume_pause),
            text(R.string.setting_player_volume_key_adjust),
            text(R.string.setting_player_bg_auto_audio),
            // 界面一致性审查补收录：手势组的「进度条阻尼微调」「短视频音量调系统音量」、
            // 默认组的「合集：循环播放 / 自动连播」、显示组的「缩放到头震动提示」。
            text(R.string.setting_player_seek_damping),
            text(R.string.player_port_system_volume_name),
            text(R.string.setting_player_default_loop_list),
            text(R.string.setting_player_default_autonext_list),
            text(R.string.setting_player_zoom_boundary_hint),
            // 听歌模式组（26.12.10）：与 PlayerSettingsGroups.audioListen() 同源
            text(R.string.setting_audio_prefetch_enable),
            text(R.string.setting_audio_prefetch_max_mb),
            text(R.string.setting_audio_prefetch_clear),
            text(R.string.setting_audio_lyric_netease),
            text(R.string.setting_audio_resume_enable),
            text(R.string.setting_audio_crown_volume)
        ))
        // 「跳过设置」二级页（26.11.14）：片头片尾 + 广告片段逐类别三档 + 进度条标记 + 「不准」记录。
        // 名字必须与页内 SettingSection.name 严格一致（类别名直接取 SponsorCategoryLabels）。
        val skipLeaves = ArrayList<String>(18)
        skipLeaves.add(text(R.string.player_skip_page_name))
        skipLeaves.add(text(R.string.player_s_skip_mode_name))
        skipLeaves.add(text(R.string.player_sb_clear_ignored_name))
        skipLeaves.add(text(R.string.player_skip_marks_body_name))
        skipLeaves.add(text(R.string.player_skip_marks_poi_name))
        for (category in SponsorCategoryLabels.selectable) {
            skipLeaves.add(text(SponsorCategoryLabels.nameRes(category)))
        }
        addLeafItems(list, text(R.string.player_skip_page_name), SettingSkipActivity::class.java, skipLeaves)
        list += Entry(
            text(R.string.player_skip_page_name),
            text(R.string.player_skip_page_desc),
            // 26.11.15：标题加「（实验性）」后仍要能被「跳广告」这类口语搜到。
            "跳广告 广告片段 跳过广告 广告 实验 实验性"
        ) { a -> a.startActivity(Intent(a, SettingSkipActivity::class.java)) }
        // 「标记哪些类别」：进度条条子的独立勾选页（与三档无关），从「跳过设置」进去。
        val markLeaves = ArrayList<String>(11)
        markLeaves.add(text(R.string.player_mark_page_name))
        for (category in SponsorCategoryLabels.selectable) {
            markLeaves.add(text(SponsorCategoryLabels.nameRes(category)))
        }
        addLeafItems(
            list,
            text(R.string.player_mark_page_name),
            SettingMarkCategoryActivity::class.java,
            markLeaves
        )
        list += Entry(
            text(R.string.player_mark_page_name),
            text(R.string.player_skip_marks_cats_name)
        ) { a -> a.startActivity(Intent(a, SettingMarkCategoryActivity::class.java)) }
        // 注：原来「显示旋转/弹幕/清晰度/分P/锁定按钮」五个开关已在 26.11.06 删除，
        // 按钮显不显示改由「播放界面布局」决定（放没放进槽位就是开关），所以这里不再收录。

        // ---- 开发者工具（仅 Debug）----
        // 用 BuildConfig.DEBUG（编译期常量）而不是 BiliTerminal.isDebugBuild()（运行期判断）：
        // release 下 R8 会把这一整个分支折叠掉，TestActivity 随之成为无用类被 strip。
        if (BuildConfig.DEBUG) {
            list += Entry(
                text(R.string.settingtext_settingmainactivity_017),
                text(R.string.settingtext_settingmainactivity_018)
            ) { a -> openGroup(a, "dev", text(R.string.settingtext_settingmainactivity_017)) }
            list += Entry(text(R.string.settingtext_settinggroupactivity_084), text(R.string.settingtext_settinggroupactivity_085)) { a ->
                a.startActivity(Intent(a, TestActivity::class.java))
            }
            list += Entry(text(R.string.settingtext_settinggroupactivity_086), text(R.string.settingtext_settinggroupactivity_087)) { a ->
                a.startActivity(Intent(a, TodoListActivity::class.java))
            }
            // 26.11.15 补收录的开发者项：三个 Logu 开关的名字此前是尚未进 strings.xml 的中文字面量；
            // 界面一致性审查后已补进 strings.xml，页内字面量同步换成同一资源（值逐字相同）。
            val devGroupTitle = text(R.string.settingtext_settingmainactivity_017)
            for (logu in listOf(
                text(R.string.setting_dev_logv_name),
                text(R.string.setting_dev_logd_name),
                text(R.string.setting_dev_logi_name)
            )) {
                list += Entry(logu, text(R.string.settingtext_settingsindex_096)) { a ->
                    openGroup(a, "dev", devGroupTitle, logu)
                }
            }
            list += Entry(
                text(R.string.settingtext_settinggroupactivity_092),
                text(R.string.settingtext_settingsindex_097)
            ) { a -> openGroup(a, "dev", devGroupTitle, text(R.string.settingtext_settinggroupactivity_092)) }
            list += Entry(
                text(R.string.settingtext_settinggroupactivity_093),
                text(R.string.settingtext_settingsindex_098)
            ) { a -> openGroup(a, "dev", devGroupTitle, text(R.string.settingtext_settinggroupactivity_093)) }
            list += Entry(
                text(R.string.settingtext_settinggroupactivity_089),
                text(R.string.settingtext_settingsindex_099)
            ) { a -> openGroup(a, "dev", devGroupTitle, text(R.string.settingtext_settinggroupactivity_089)) }
            list += Entry(
                text(R.string.settingtext_settinggroupactivity_090),
                text(R.string.settingtext_settingsindex_100)
            ) { a -> openGroup(a, "dev", devGroupTitle, text(R.string.settingtext_settinggroupactivity_090)) }
        }

        return list
    }

    private fun openGroup(activity: Activity, type: String, title: String, highlight: String? = null) {
        val intent = Intent(activity, SettingGroupActivity::class.java)
        intent.putExtra("group_type", type)
        intent.putExtra("group_title", SettingText.resolve(activity, title))
        if (highlight != null) intent.putExtra("highlight", highlight)
        activity.startActivity(intent)
    }

    private fun openPage(activity: Activity, cls: Class<*>, highlight: String) {
        val intent = Intent(activity, cls)
        intent.putExtra("highlight", highlight)
        activity.startActivity(intent)
    }

    private fun addLeafItems(list: MutableList<Entry>, page: String, cls: Class<*>, items: List<String>) {
        for (name in items) {
            list += Entry(name, page) { a -> openPage(a, cls, name) }
        }
    }
}
