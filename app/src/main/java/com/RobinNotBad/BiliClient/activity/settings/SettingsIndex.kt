package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.activity.settings.login.AccountAuditActivity
import com.RobinNotBad.BiliClient.activity.settings.login.AccountSwitchActivity
import com.RobinNotBad.BiliClient.ui.widget.IslandPolicy
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.FolderPagePrefs
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 设置搜索、原分组的去向列表与带定位信息的旧链接共用同一批目标。 */
object SettingsIndex {
    /**
     * [targetId] 区分同名目标，改文案或移动分组不影响定位。
     * [path] 只用于显示，[keywords] 只用于检索。[highlightId] 是列表已有的行标识，
     * 导航行没有存档键时仍可按原始名称定位。
     */
    data class Entry(
        val name: String,
        val desc: String = "",
        val keywords: String = "",
        val targetId: String,
        val path: String,
        val legacyGroup: String? = null,
        val highlightId: String = "",
        val open: (Activity) -> Unit
    ) {
        internal fun matchesAlias(query: String): Boolean =
            keywords.split(' ').any { it.equals(query, ignoreCase = true) }

        internal fun rank(query: String): Int? = when {
            name.equals(query, ignoreCase = true) -> 0
            keywords.contains(query, ignoreCase = true) && matchesAlias(query) -> 1
            name.contains(query, ignoreCase = true) -> 2
            keywords.contains(query, ignoreCase = true) -> 3
            desc.contains(query, ignoreCase = true) -> 4
            else -> null
        }
    }

    /** 相同优先级沿用目录顺序。先排序再按目标去重，避免说明命中抢走同一目标的精确命中。 */
    fun search(entries: List<Entry>, query: String): List<Entry> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return entries.mapNotNull { entry -> entry.rank(term)?.let { it to entry } }
            .sortedBy { it.first }
            .distinctBy { it.second.targetId }
            .map { it.second }
    }

    fun build(): List<Entry> = Catalog(BiliTerminal.context!!).build()

    internal fun currentEntry(entries: List<Entry>, old: Entry): Entry? =
        entries.firstOrNull { it.targetId == old.targetId }

    /** 只从当前可用项里取新回调，旧结果失效时让首页刷新。 */
    fun openCurrent(activity: Activity, entry: Entry): Boolean {
        val current = currentEntry(build(), entry) ?: return false
        current.open(activity)
        return true
    }

    fun legacyEntries(group: String): List<Entry> = legacyEntries(build(), group)

    internal fun legacyEntries(entries: List<Entry>, group: String): List<Entry> =
        entries.filter { it.legacyGroup == group }.distinctBy { it.targetId }
            .groupBy { it.path }.values.flatten()

    /** 仅在旧组内精确定位。无法区分的同名行退回去向列表，避免打开其他作用范围的开关。 */
    internal fun legacyTarget(entries: List<Entry>, highlight: String?, highlightId: String?): Entry? {
        if (!highlightId.isNullOrBlank()) {
            return entries.singleOrNull { it.targetId == highlightId || it.highlightId == highlightId }
        }
        if (highlight.isNullOrBlank()) return null
        return entries.singleOrNull { it.name == highlight }
            ?: entries.singleOrNull { it.matchesAlias(highlight) }
    }

    fun openLegacyTarget(activity: Activity, group: String, highlight: String?, highlightId: String?): Boolean {
        if (highlight.isNullOrBlank() && highlightId.isNullOrBlank()) return false
        val target = legacyTarget(legacyEntries(group), highlight, highlightId) ?: return false
        target.open(activity)
        return true
    }

    private class Catalog(private val context: Context) {
        private val entries = ArrayList<Entry>()
        private fun text(@StringRes id: Int): String = if (id == 0) "" else context.getString(id)
        private val home = text(R.string.pagename_setting_main)
        private val titles = HashMap<String, String>()
        private val paths = HashMap<String, String>()

        fun build(): List<Entry> {
            roots()
            appearanceEntries()
            entries += PlayerSettingsCatalog.entries(context)
            browseEntries()
            movedEntries()
            downloadEntries()
            notifyEntries()
            accountEntries()
            aboutEntries()
            optionalEntries()
            if (BuildConfig.DEBUG) developerEntries()
            return entries.filter { it.name.isNotBlank() && it.targetId.isNotBlank() }
        }

        /** 目录标题和路径只在登记分组时计算一次。 */
        private fun group(
            id: String, title: Int, desc: Int = 0, parent: String? = null, aliases: String = ""
        ) {
            val name = text(title)
            val path = parent?.let { paths.getValue(it) } ?: home
            titles[id] = name
            paths[id] = if (parent == null) name else "$path › $name"
            entries += Entry(name, text(desc), aliases, "host.group.$id", path) {
                openGroup(it, id, name)
            }
        }

        private fun item(
            group: String, id: String, title: Int, desc: Int, key: String = "", aliases: String = ""
        ) {
            val name = text(title)
            val groupTitle = titles.getValue(group)
            entries += Entry(name, text(desc), aliases, "host.option.$id", paths.getValue(group), highlightId = key) {
                openGroup(it, group, groupTitle, name, key)
            }
        }

        private fun page(
            id: String, title: Int, desc: Int, parent: String?, cls: Class<*>,
            aliases: String = "", legacy: String? = null
        ) {
            val name = text(title)
            val path = parent?.let { paths.getValue(it) } ?: home
            paths[id] = if (parent == null) name else "$path › $name"
            entries += Entry(name, text(desc), aliases, "host.page.$id", path, legacy) {
                it.startActivity(Intent(it, cls))
            }
        }

        private fun roots() {
            group("ui", R.string.reorganize_ui, R.string.settingtext_settingmainactivity_006,
                aliases = text(R.string.settingtext_settingmainactivity_005))
            group("content", R.string.reorganize_content, R.string.settingtext_settingmainactivity_008,
                aliases = text(R.string.settingtext_settingmainactivity_007))
            group("watch", R.string.reorganize_groups_watch, R.string.reorganize_groups_watch_desc)
            group("download", R.string.reorganize_download, R.string.settingtext_settingmainactivity_012,
                aliases = "缓存与下载")
            page("settings_transfer", R.string.pagename_settings_transfer, R.string.desc_settings_transfer_entry,
                null, SettingsTransferActivity::class.java, "备份 恢复 设置迁移 导出 导入 JSON")
            group(GROUP_NOTIFY, R.string.reorganize_notify, R.string.settingtext_settingmainactivity_010,
                aliases = text(R.string.settingtext_settingmainactivity_009))
            group("account", R.string.reorganize_account, R.string.settingtext_settingmainactivity_004)
            group(GROUP_DISGUISE, R.string.reorganize_disguise, R.string.desc_setting_disguise_index,
                aliases = text(R.string.text_setting_disguise_group))
            SettingsPlugins.managementOrNull()?.let { management ->
                entries += Entry(text(R.string.reorganize_plugin_title), text(R.string.reorganize_plugin_desc),
                    targetId = "host.plugins.management", path = home) { management.open(it) }
            }
            group("about", R.string.reorganize_about, R.string.settingtext_settingmainactivity_016)

            // 旧入口只指向去向列表，避免把列表里提到的每个词都当成入口本身的别名。
            val moved = text(R.string.reorganize_search_moved)
            entries += Entry(text(R.string.settingtext_settinggroupactivity_046),
                text(R.string.settingtext_settinggroupactivity_047), text(R.string.pagename_settingprefactivity_001),
                "host.legacy.pref", moved) { it.startActivity(Intent(it, SettingPrefActivity::class.java)) }
            val labLabel = text(R.string.settingtext_settingmainactivity_013)
            entries += Entry(labLabel, targetId = "host.legacy.lab", path = moved) { openGroup(it, "lab", labLabel) }
        }

        private fun appearanceEntries() {
            // 字号直接放在外观首页，与其他组共用树的可见条件。
            for (node in AppearanceTree.visibleNodesOf(AppearanceTree.GROUP_UI)) {
                appearanceItem(AppearanceTree.GROUP_UI, node)
            }
            for (group in AppearanceTree.GROUPS) {
                this.group(group.id, group.title, group.desc, AppearanceTree.GROUP_UI, group.keywords)
                for (node in AppearanceTree.visibleNodesOf(group.id)) appearanceItem(group.id, node)
            }
            titles[GROUP_ROUND_ADAPT] = text(R.string.section_ui_round)
            paths[GROUP_ROUND_ADAPT] = paths.getValue(AppearanceTree.GROUP_LAYOUT) + " › " + titles.getValue(GROUP_ROUND_ADAPT)
            item(GROUP_ROUND_ADAPT, "round_enable_all", R.string.btn_round_adapt_enable_all, R.string.round_adapt_quick_note, "",
                "一键开启圆屏适配 全部圆屏 圆屏推荐边距")
            item(GROUP_ROUND_ADAPT, "round_disable_all", R.string.btn_round_adapt_disable_all, R.string.round_adapt_quick_note, "",
                "一键关闭圆屏适配 关闭全部圆屏")
            item(GROUP_ROUND_ADAPT, "round_general", R.string.setting_round_general, R.string.desc_round_general, SettingsKeys.UI_ROUND,
                "圆屏适配 圆形屏幕 圆屏布局 底栏 底部避让 弧形滚动条 更新页 播放器布局编辑页 播放器圆屏 弧形按钮 " +
                    "听歌圆屏 短视频圆屏 表圈弧 弹窗圆屏 对话框 圆屏阅读 正文留白 行距 下载仪表 下载总进度 弧形进度条 下载列表 " +
                    "伪装页 计算器 蓝牙 菜单圆屏 主菜单 相切圆 严格 M3 菜单边距")
            item(GROUP_ROUND_ADAPT, "round_list", R.string.setting_index_round_list, R.string.desc_ui_round_list_effect, SettingsKeys.UI_ROUND_LIST_EFFECT,
                "圆屏列表 曲率 鱼眼 逐行缩放 逐行淡出 边缘渐隐 上下渐隐")
            item(GROUP_ROUND_ADAPT, "round_topbar", R.string.setting_round_topbar, R.string.desc_round_topbar, SettingsKeys.UI_ROUND_TOPBAR,
                "顶栏居中 时钟 标题 限宽 操作按钮")
            item(GROUP_ROUND_ADAPT, "round_reply", R.string.setting_round_reply, R.string.desc_round_reply, SettingsKeys.UI_ROUND_REPLY,
                "圆屏评论 评论圆屏 评论区 点赞 回复 居中")
            item(GROUP_ROUND_ADAPT, "round_image", R.string.setting_round_image, R.string.desc_round_image, SettingsKeys.UI_ROUND_IMAGE,
                "图片查看器 图片播放器 看图 下载键 页码 底部居中")
            if (IslandPolicy.FEATURE_ENABLED) {
                // 入口由外观树提供，子页只补齐内部可调整的行。
                titles[GROUP_ISLAND] = text(R.string.setting_topbar_island)
                paths[GROUP_ISLAND] = paths.getValue(AppearanceTree.GROUP_LAYOUT) + " › " + titles.getValue(GROUP_ISLAND)
                item(GROUP_ISLAND, "island_playing", R.string.island_setting_playing, R.string.island_setting_playing_desc, SettingsKeys.ISLAND_PLAYING)
                item(GROUP_ISLAND, "island_downloading", R.string.island_setting_downloading, R.string.island_setting_downloading_desc, SettingsKeys.ISLAND_DOWNLOADING)
                item(GROUP_ISLAND, "island_unread", R.string.island_setting_unread, R.string.island_setting_unread_desc, SettingsKeys.ISLAND_UNREAD)
                item(GROUP_ISLAND, "island_battery", R.string.island_setting_battery, R.string.island_setting_battery_desc, SettingsKeys.ISLAND_BATTERY)
                item(GROUP_ISLAND, "island_announcement", R.string.island_setting_announcement, R.string.island_setting_announcement_desc, SettingsKeys.ISLAND_ANNOUNCEMENT)
                item(GROUP_ISLAND, "island_rotate", R.string.island_setting_rotate_name, R.string.island_setting_rotate_desc, SettingsKeys.ISLAND_ROTATE)
            }
        }

        private fun appearanceItem(group: String, node: AppearanceTree.Node) {
            val groupTitle = titles.getValue(group)
            val title = text(node.title)
            val aliases = if (node.effect == AppearanceTree.Effect.FONT_SIZE_SCALE) {
                node.keywords + " " + text(R.string.setting_font_size_scale) + " 字号 全局字号"
            } else node.keywords
            entries += Entry(title, text(node.desc), aliases, "host.appearance.${node.id}",
                paths.getValue(group), highlightId = node.key) {
                openGroup(it, group, groupTitle, title, node.key)
            }
        }

        private fun browseEntries() {
            // 仍在通用偏好页的开关只登记真实路径，沿用现有页入口，不重复创建设置项。
            paths["pref"] = paths.getValue("content") + " › " + text(R.string.settingtext_settinggroupactivity_046)
            page("menu", R.string.reorganize_groups_menu, R.string.settingtext_settinggroupactivity_041,
                "content", SettingMenuActivity::class.java, "启动页与菜单 启动页 首页 菜单设置 菜单排序")
            page("myspace", R.string.pagename_settingmyspaceactivity_001, R.string.settingtext_settingsindex_007,
                "content", SettingMySpaceActivity::class.java)
            page("info", R.string.pagename_settinginfoactivity_001, R.string.settingtext_settinggroupactivity_044,
                "content", SettingInfoActivity::class.java)
            page("replies", R.string.pagename_settingrepliesactivity_001, R.string.settingtext_settinggroupactivity_045,
                "content", SettingRepliesActivity::class.java)
            val extraInputLabels = RotaryScrollSettings.extraOptionalSearchLabels(context)
            for ((id, title) in NonPlayerSettings.groups) {
                when {
                    id == "watch" -> continue
                    id.startsWith("watch_") -> group(id, title, parent = "watch")
                    id == "updates" -> group(id, title, parent = "about")
                    else -> group(id, title, parent = "content")
                }
            }
            val rotaryKeywords = text(R.string.rotary_search_keywords)
            val rotaryDesc = text(R.string.rotary_sensitivity_desc)
            entries += Entry(
                text(R.string.rotary_enable_title), text(R.string.rotary_enable_desc),
                targetId = "host.rotary.enable",
                path = paths.getValue("watch_input"),
                keywords = rotaryKeywords,
                legacyGroup = "pref",
                highlightId = SettingsKeys.UI_ROTATORY_ENABLE
            ) {
                openGroup(it, "watch_input", titles.getValue("watch_input"), SettingsKeys.UI_ROTATORY_ENABLE)
            }
            val rotaryTiers = listOf(
                Triple("detail", R.string.rotary_sensitivity_detail_title, SettingsKeys.UI_ROTATORY_SENSITIVITY_DETAIL),
                Triple("comment", R.string.rotary_sensitivity_comment_title, SettingsKeys.UI_ROTATORY_SENSITIVITY_COMMENT),
                Triple("general", R.string.rotary_sensitivity_general_title, SettingsKeys.UI_ROTATORY_SENSITIVITY_GENERAL)
            )
            for ((tierId, titleRes, prefKey) in rotaryTiers) {
                entries += Entry(
                    text(titleRes), rotaryDesc,
                    targetId = "host.rotary.$tierId",
                    path = paths.getValue("watch_input"),
                    keywords = rotaryKeywords,
                    legacyGroup = "pref",
                    highlightId = prefKey
                ) {
                    openGroup(it, "watch_input", titles.getValue("watch_input"), prefKey)
                }
            }
            for ((key, label) in RotaryScrollSettings.searchLabels(context)) {
                entries += Entry(label, targetId = "host.rotary.$key", keywords = rotaryKeywords,
                    path = paths.getValue("watch_input"), legacyGroup = "pref", highlightId = key) {
                    openGroup(it, "watch_input", titles.getValue("watch_input"), key)
                }
            }
            for (label in extraInputLabels) {
                entries += Entry(label, targetId = "optional.input.$label",
                    path = paths.getValue("watch_input"), legacyGroup = "pref") {
                    openGroup(it, "watch_input", titles.getValue("watch_input"), label)
                }
            }
            page("categories", R.string.reorganize_groups_search_categories, R.string.settingtext_settinggroupactivity_043,
                "browse_search", SettingSearchActivity::class.java, text(R.string.pagename_setting_search))

            fun detail(id: String, title: Int, desc: Int, key: String) {
                val name = text(title)
                entries += Entry(name, text(desc), targetId = "host.detail.$id",
                    path = paths.getValue("info"), highlightId = key) {
                    openPage(it, SettingInfoActivity::class.java, name, key)
                }
            }
            detail("favorite_single", R.string.settingtext_settinginfoactivity_001, R.string.desc_fav_single, SettingsKeys.FAV_SINGLE)
            detail("favorite_notice", R.string.settingtext_settinginfoactivity_002, R.string.desc_fav_notice, SettingsKeys.FAV_NOTICE)
            detail("cover_play", R.string.settingtext_settinginfoactivity_003, R.string.desc_cover_play, SettingsKeys.COVER_PLAY_ENABLE)
            detail("tags", R.string.settingtext_settinginfoactivity_004, R.string.desc_tags_enable, SettingsKeys.TAGS_ENABLE)
            detail("related", R.string.settingtext_settinginfoactivity_005, R.string.desc_related_enable, SettingsKeys.RELATED_ENABLE)
            detail("guest", R.string.settingtext_settinginfoactivity_006, R.string.desc_live_by_guest, SettingsKeys.LIVE_BY_GUEST)
            detail("triple", R.string.settingtext_settinginfoactivity_007, R.string.desc_one_triple, SettingsKeys.LIKE_ONE_TRIPLE)
            detail("note", R.string.setting_detail_note_entry, R.string.desc_setting_detail_note_entry, SettingsKeys.DETAIL_NOTE_ENTRY)
            detail("ring", R.string.setting_detail_like_card_ring, R.string.desc_setting_detail_like_card_ring, SettingsKeys.DETAIL_LIKE_CARD_RING)
            if (OptionalFeatures.available) {
                detail("share", R.string.setting_detail_share_row_entry, R.string.desc_setting_detail_share_row_entry, SettingsKeys.DETAIL_SHARE_ROW)
            }

            fun reply(id: String, title: Int, desc: Int, key: String) {
                val name = text(title)
                entries += Entry(name, text(desc), targetId = "host.replies.$id",
                    path = paths.getValue("replies"), highlightId = key) {
                    openPage(it, SettingRepliesActivity::class.java, name, key)
                }
            }
            reply("vip_color", R.string.settingtext_settingrepliesactivity_001, R.string.desc_no_vip_color, SharedPreferencesUtil.NO_VIP_COLOR)
            reply("medal", R.string.settingtext_settingrepliesactivity_002, R.string.desc_no_medal, SharedPreferencesUtil.NO_MEDAL)
            reply("nickname", R.string.settingtext_settingrepliesactivity_003, R.string.desc_reply_marquee_name, SharedPreferencesUtil.REPLY_MARQUEE_NAME)
        }

        private fun movedEntries() {
            // 迁移行沿用原定义里的资源、存档键和显示条件。组名只决定落点，改分类不影响旧链接。
            for (row in NonPlayerSettings.visibleRows()) {
                val name = text(row.title)
                val path = paths.getValue(row.group)
                val aliases = when (row.key) {
                    "key_binding" -> "按键绑定"
                    GROUP_RECOMMEND_KEYWORDS -> "推荐屏蔽词 屏蔽词"
                    else -> ""
                }
                entries += Entry(name, text(row.desc), row.aliases + " " + aliases,
                    "host.moved.${row.key}", path, row.legacy, row.key) { a ->
                    when {
                        row.key == GROUP_RECOMMEND_KEYWORDS -> openGroup(a, GROUP_RECOMMEND_KEYWORDS, name)
                        row.key == "key_binding" -> a.startActivity(Intent(a, KeyBindingActivity::class.java))
                        row.group == "pref" -> openPage(a, SettingPrefActivity::class.java, name, row.key)
                        row.group == "info" -> openPage(a, SettingInfoActivity::class.java, name, row.key)
                        row.group == "myspace" -> openPage(a, SettingMySpaceActivity::class.java, name, row.key)
                        else -> openGroup(a, row.group, titles.getValue(row.group), name, row.key)
                    }
                }
            }
            item("updates", "channel", R.string.setting_update_channel, R.string.settingtext_settingsindex_094, SharedPreferencesUtil.UPDATE_CHANNEL)
            item("updates", "silent", R.string.setting_silent_update, R.string.desc_setting_silent_update, SettingsKeys.SILENT_UPDATE_DOWNLOAD)
        }

        private fun downloadEntries() {
            item("download", "smart_up", R.string.smart_up, R.string.smart_up_desc, SettingsKeys.SMART_UP,
                "从关注列表选择 自动缓存 UP 主 UID")
            item("download", "smart_mobile", R.string.smart_mobile, R.string.smart_mobile_desc, SettingsKeys.SMART_MOBILE)
            item("download", "smart_unplugged", R.string.smart_unplugged, R.string.smart_desc, SettingsKeys.SMART_UNPLUGGED)
            item("download", "smart_recycle", R.string.smart_recycle, R.string.smart_recycle_desc, SettingsKeys.SMART_RECYCLE)
            item("download", "smart_count", R.string.smart_count, R.string.smart_count_desc, SettingsKeys.SMART_COUNT)
            item("download", "smart_cache", R.string.smart_cache, R.string.smart_desc,
                SettingsKeys.SMART_CACHE, "自动缓存 离线下载 稍后再看 UP 主 仅音频 容量上限 数量上限 条数")
            val group = "download"
            item(group, "download_quality", R.string.cache_default_quality, R.string.settingtext_settingsindex_091,
                SettingsKeys.CACHE_DEFAULT_QUALITY, "缓存质量 默认缓存质量 默认缓存画质 离线画质 下载画质 默认下载质量")
            page("storage", R.string.storage_entry_title, R.string.storage_entry_desc, group, StorageActivity::class.java,
                "存储管理 清理空间 清理缓存")
            entries += Entry(text(R.string.file_browser_entry_title), text(R.string.file_browser_entry_desc),
                targetId = "host.page.files", path = paths.getValue(group)) { it.startActivity(FileBrowserActivity.browse(it)) }
            item(group, "video_dir", R.string.settingtext_settinggroupactivity_057, R.string.settingtext_settingsindex_031,
                aliases = "缓存路径 视频缓存保存路径 保存目录 下载目录")
            item(group, "image_dir", R.string.settingtext_settinggroupactivity_058, R.string.settingtext_settingsindex_032)
            item(group, "storage_permission", R.string.setting_btn_storage_permission, R.string.settingtext_settingsindex_092)
            item(group, "cache_refresh", R.string.storage_refresh_auto_title, R.string.storage_refresh_auto_desc, FolderPagePrefs.AUTO_REFRESH)
            item(group, "group_external_folder", R.string.storage_group_external_folder_title,
                R.string.storage_group_external_folder_desc, SettingsKeys.CACHE_GROUP_EXTERNAL_FOLDER,
                "外部视频 外部缓存 合并 文件夹 归类")
            item(group, "quick_cache", R.string.cache_quick_mode, R.string.settingtext_settingsindex_026,
                SettingsKeys.CACHE_QUICK_MODE, "长按视频快速缓存")
            item(group, "force_quality", R.string.settingtext_settinggroupactivity_055, R.string.settingtext_settingsindex_030, SettingsKeys.FORCE_HIGH_QUALITY)
            item(group, "aria2", R.string.aria2_enable, R.string.settingtext_settingsindex_021, SettingsKeys.ARIA2_ENABLED, "下载引擎")
            item(group, "legacy_downloader", R.string.settingtext_settinggroupactivity_052, R.string.settingtext_settingsindex_022, SettingsKeys.DEV_DOWNLOAD_OLD)
            item(group, "reconnect", R.string.download_auto_reconnect, R.string.download_auto_reconnect_desc, SettingsKeys.DOWNLOAD_AUTO_RECONNECT)
            item(group, "max_reconnects", R.string.download_max_reconnects, R.string.download_max_reconnects_desc,
                SettingsKeys.DOWNLOAD_MAX_RECONNECTS, "重试次数 自动重连 断线")
            item(group, "split", R.string.aria2_split, R.string.settingtext_settingsindex_025, SettingsKeys.ARIA2_SPLIT)
            item(group, "connections", R.string.download_connections, R.string.download_connections_desc,
                SettingsKeys.DOWNLOAD_CONNECTIONS, "并发 线程数")
            item(group, "parallel", R.string.settingtext_settinggroupactivity_054, R.string.settingtext_settingsindex_027,
                SettingsKeys.PARALLEL_DOWNLOAD_VIDEOS, "最大同时下载数")
        }

        private fun notifyEntries() {
            item(GROUP_NOTIFY, "new_message", R.string.settingtext_settinggroupactivity_049, R.string.settingtext_settingsindex_042,
                SettingsKeys.PRIVATE_MSG_NOTIFY_ENABLE, "私信通知 新消息提醒 通知栏提醒")
            item(GROUP_NOTIFY, "bangumi_update", R.string.settingtext_settinggroupactivity_050, R.string.settingtext_settingsindex_043,
                SettingsKeys.BANGUMI_UPDATE_NOTIFY_ENABLE)
            item(GROUP_NOTIFY, "download_progress", R.string.setting_download_progress_notify_name, R.string.desc_download_progress_notify,
                SettingsKeys.DOWNLOAD_PROGRESS_NOTIFY_ENABLE, "下载通知 下载进度通知 下载完成通知 缓存通知")
            item(GROUP_NOTIFY, "download_failed", R.string.setting_download_fail_notify_name, R.string.desc_download_fail_notify,
                SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE)
            item(GROUP_NOTIFY, "actual_quality_notify", R.string.setting_player_actual_quality_notify, R.string.desc_player_actual_quality_notify,
                SettingsKeys.PLAYER_ACTUAL_QUALITY_NOTIFY_ENABLE, "画质提示 清晰度提示 请求画质 实际画质 降档提示 降清提示")
            item(GROUP_NOTIFY, "battery", R.string.setting_battery_low_name, R.string.desc_battery_low, SettingsKeys.BATTERY_LOW_ALERT_ENABLE)
            item(GROUP_NOTIFY, "battery_level", R.string.setting_battery_low_threshold_name, R.string.desc_battery_low_threshold, SettingsKeys.BATTERY_LOW_THRESHOLD)
        }

        private fun accountEntries() {
            if (SharedPreferencesUtil.getLong(SettingsKeys.MID, 0L) == 0L) {
                item("account", "login", R.string.btn_login_confirm, R.string.settingtext_settinggroupactivity_001)
            } else {
                item("account", "login_info", R.string.settingtext_settinggroupactivity_003, R.string.settingtext_settingsindex_006)
            }
            page("switch", R.string.pagename_account_switch, R.string.settingtext_settinggroupactivity_002, "account", AccountSwitchActivity::class.java)
            item("account", "credentials", R.string.settingtext_settinggroupactivity_005, R.string.settingtext_settingsindex_083)
            page("audit", R.string.settingtext_settinggroupactivity_095, R.string.settingtext_settinggroupactivity_096, "account", AccountAuditActivity::class.java)
            item("account", "clear_audit", R.string.settingtext_settinggroupactivity_097, R.string.settingtext_settinggroupactivity_098)
            item("account", "vip", R.string.setting_vip_experience_auto_name,
                if (AccountStateStore.cached().vip) R.string.desc_vip_experience_auto_claim else R.string.desc_vip_experience_auto_claim_not_vip,
                SettingsKeys.VIP_EXPERIENCE_AUTO_CLAIM)
            item(GROUP_DISGUISE, "disguise", R.string.text_setting_disguise_enabled, R.string.settingtext_settingsindex_088, SettingsKeys.DISGUISE_ENABLED)
            item(GROUP_DISGUISE, "silent", R.string.text_setting_disguise_silent, R.string.settingtext_settingsindex_101, SettingsKeys.DISGUISE_SILENT_ENABLED)
            item(GROUP_DISGUISE, "style", R.string.text_setting_disguise_style, R.string.settingtext_settingsindex_089, SettingsKeys.DISGUISE_STYLE)
            item(GROUP_DISGUISE, "code", R.string.text_setting_disguise_code, R.string.settingtext_settingsindex_090, SettingsKeys.DISGUISE_CODE)
        }

        private fun aboutEntries() {
            page("update", R.string.pagename_update_check, R.string.settingtext_settinggroupactivity_079, "about", UpdateActivity::class.java)
            page("tutorial", R.string.pagename_tutorial_manager, R.string.settingtext_settinggroupactivity_081, "about", TutorialManagerActivity::class.java)
            page("version", R.string.pagename_about, R.string.settingtext_settinggroupactivity_077, "about", AboutActivity::class.java)
        }

        private fun optionalEntries() {
            OptionalFeatures.optionalAnnouncementEntryLabel(context)?.let { annTitle ->
                entries += Entry(
                    annTitle,
                    OptionalFeatures.optionalAnnouncementEntryDesc(context).orEmpty(),
                    targetId = "optional.announcements",
                    path = paths.getValue("about")
                ) {
                    OptionalFeatures.openOptionalAnnouncements(it)
                }
            }
            OptionalFeatures.optionalMainFeedbackTitle(context)?.let { fbTitle ->
                entries += Entry(
                    fbTitle,
                    OptionalFeatures.optionalMainFeedbackDesc(context).orEmpty(),
                    targetId = "optional.feedback_form",
                    path = home,
                    legacyGroup = GROUP_FEEDBACK
                ) {
                    OptionalFeatures.openOptionalFeedbackForm(it)
                }
                OptionalFeatures.optionalMineFeedbackTitle(context)?.let { mineTitle ->
                    entries += Entry(
                        mineTitle,
                        OptionalFeatures.optionalMineFeedbackDesc(context).orEmpty(),
                        targetId = "optional.feedback_list",
                        path = "$home › $fbTitle",
                        legacyGroup = GROUP_FEEDBACK
                    ) {
                        OptionalFeatures.openOptionalFeedbackList(it)
                    }
                }
            }
            OptionalFeatures.optionalAboutFeedbackGroupTitle(context)?.let { groupTitle ->
                entries += Entry(
                    groupTitle,
                    OptionalFeatures.optionalAboutFeedbackGroupDesc(context).orEmpty(),
                    targetId = "optional.feedback_group",
                    path = paths.getValue("about")
                ) {
                    openGroup(it, GROUP_FEEDBACK, groupTitle)
                }
            }
            if (OptionalFeatures.thirdPartySettingsAvailable) {
                group(GROUP_BANGUMI, R.string.setting_bangumi_group, R.string.desc_setting_bangumi_group)
                item(GROUP_BANGUMI, "bangumi_source", R.string.setting_bangumi_source_entry, R.string.desc_setting_bangumi_source_entry)
                item(GROUP_BANGUMI, "bangumi_danmaku", R.string.setting_bangumi_danmaku_entry, R.string.desc_setting_bangumi_danmaku_entry)
            }
            if (OptionalFeatures.migrationAvailable) {
                entries += Entry(text(R.string.setting_migration_entry), text(R.string.desc_setting_migration_entry),
                    "迁移 导入 旧版 换版本 分支 搬数据 备份 下载", "optional.migration", home) {
                    OptionalFeatures.openMigration(it)
                }
            }
            if (OptionalFeatures.hasBlockedAuthorsPage()) {
                val name = OptionalFeatures.blockedAuthorsLabel(context).orEmpty()
                entries += Entry(name, OptionalFeatures.blockedAuthorsDesc(context).orEmpty(),
                    targetId = "optional.blocked_authors", path = paths.getValue("browse_recommend"), legacyGroup = "lab") {
                    OptionalFeatures.openBlockedAuthorsPage(it)
                }
            }
            if (OptionalFeatures.accountExtraEntryAvailable()) {
                val name = OptionalFeatures.accountExtraEntryLabel(context).orEmpty()
                if (name.isNotBlank()) {
                    entries += Entry(
                        name,
                        OptionalFeatures.accountExtraEntryDesc(context).orEmpty(),
                        OptionalFeatures.accountExtraEntrySearchKeywords(context),
                        targetId = "optional.account_extra",
                        path = paths.getValue("account"),
                        legacyGroup = "account"
                    ) {
                        OptionalFeatures.openAccountExtraEntry(it)
                    }
                }
            }

            // 旧门面只返回名称时，用来源和页面隔离同名行，不用动态行号做身份。
            val replies = paths.getValue("replies")
            for (label in OptionalFeatures.translateReplySettingLabels(context)) {
                entries += Entry(label, targetId = "optional.replies.$label", path = replies) {
                    openPage(it, SettingRepliesActivity::class.java, label)
                }
            }
            if (OptionalFeatures.translateAvailable()) {
                val translateTitle = OptionalFeatures.translateGroupTitle(context).orEmpty()
                val entryLabel = OptionalFeatures.translateEntryLabel(context).orEmpty()
                val entryDesc = OptionalFeatures.translateEntryDesc(context).orEmpty()
                entries += Entry(entryLabel, entryDesc, targetId = "optional.translate", path = replies) {
                    openGroup(it, GROUP_TRANSLATE, translateTitle)
                }
                for (label in OptionalFeatures.translateSettingsSearchLabels(context)) {
                    entries += Entry(label, targetId = "optional.translate.$label", path = "$replies › $translateTitle") { a ->
                        openGroup(a, GROUP_TRANSLATE, translateTitle, label)
                    }
                }
            }
            for (entry in OptionalFeatures.settingsSearchEntries()) {
                val id = "optional.page.${entry.page.name}"
                if (entry.title.isNotBlank()) {
                    entries += Entry(entry.title, entry.subtitle, targetId = id, path = entry.pageTitle.ifBlank { home }) {
                        it.startActivity(Intent(it, entry.page))
                    }
                }
                for (name in entry.leaves) {
                    entries += Entry(name, targetId = "$id.$name", path = entry.pageTitle.ifBlank { home }) {
                        openPage(it, entry.page, name)
                    }
                }
            }
        }

        private fun developerEntries() {
            group("dev", R.string.settingtext_settingmainactivity_017, R.string.settingtext_settingmainactivity_018)
            page("test", R.string.settingtext_settinggroupactivity_084, R.string.settingtext_settinggroupactivity_085, "dev", TestActivity::class.java)
            page("todo", R.string.settingtext_settinggroupactivity_086, R.string.settingtext_settinggroupactivity_087, "dev", TodoListActivity::class.java)
            item("dev", "logv", R.string.setting_dev_logv_name, R.string.settingtext_settingsindex_096, SettingsKeys.DEV_LOGV)
            item("dev", "logd", R.string.setting_dev_logd_name, R.string.settingtext_settingsindex_096, SettingsKeys.DEV_LOGD)
            item("dev", "logi", R.string.setting_dev_logi_name, R.string.settingtext_settingsindex_096, SettingsKeys.DEV_LOGI)
            item("dev", "agent", R.string.settingtext_settinggroupactivity_092, R.string.settingtext_settingsindex_097, SettingsKeys.DEV_AGENT_MODE)
            item("dev", "log_file", R.string.settingtext_settinggroupactivity_093, R.string.settingtext_settingsindex_098, SettingsKeys.DEV_LOG_FILE)
            item("dev", "json_error", R.string.settingtext_settinggroupactivity_089, R.string.settingtext_settingsindex_099, SettingsKeys.DEV_JSONERR_DETAILED)
            item("dev", "list_error", R.string.settingtext_settinggroupactivity_090, R.string.settingtext_settingsindex_100, SettingsKeys.DEV_RECYCLERERR_DETAILED)
        }
    }

    private fun openGroup(
        activity: Activity, type: String, title: String, highlight: String? = null, highlightId: String = ""
    ) {
        val intent = Intent(activity, SettingGroupActivity::class.java)
        intent.putExtra("group_type", type)
        intent.putExtra("group_title", SettingText.resolve(activity, title))
        if (highlight != null) intent.putExtra("highlight", highlight)
        if (highlightId.isNotBlank()) intent.putExtra(SettingTargets.HIGHLIGHT_ID, highlightId)
        activity.startActivity(intent)
    }

    private fun openPage(activity: Activity, cls: Class<*>, highlight: String, highlightId: String = "") {
        val intent = Intent(activity, cls).putExtra("highlight", highlight)
        if (highlightId.isNotBlank()) intent.putExtra(SettingTargets.HIGHLIGHT_ID, highlightId)
        activity.startActivity(intent)
    }
}
