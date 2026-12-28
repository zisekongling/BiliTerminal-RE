package com.RobinNotBad.BiliClient.activity.settings

import android.content.Context
import android.content.Intent
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsPlan.Fold
import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsPlan.Page
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.player.DashSettings
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerSettingsGroups
import com.RobinNotBad.BiliClient.player.SkipOpEdPrefs
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.SettingsKeys as K
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil as Prefs

/** 页面、搜索与原内置播放器的高亮链接共用同一份播放器行。 */
internal object PlayerSettingsCatalog {
    const val EXTRA_PAGE = "player_page"
    const val EXTRA_TARGET = "player_target"
    const val EXTRA_LAYOUT = "player_layout_target"

    data class Item(
        val route: PlayerSettingsPlan.Row,
        val section: SettingSection,
        val legacyName: String,
        val lab: Boolean = false
    )

    fun open(context: Context, page: Page, target: String? = null) {
        context.startActivity(Intent(context, SettingTerminalPlayerActivity::class.java)
            .putExtra(EXTRA_PAGE, page.id).putExtra(EXTRA_TARGET, target))
    }

    fun pageRow(context: Context, page: Page): SettingSection {
        val summary = when (page) {
            Page.QUALITY -> context.getString(R.string.appearance_net_quality_effective,
                qualityName(context, NetworkPlaybackQuality.defaultQn(context)))
            Page.ENGINE -> engineName(context)
            else -> context.getString(page.summary)
        }
        return nav(context, page.title, summary, page.icon) { open(context, page) }
    }

    fun nav(context: Context, title: Int, summary: String, icon: Int, click: () -> Unit) =
        SettingSection("nav", context.getString(title), "", summary, "",
            SettingsAdapter.NavExtra(icon, { click() }))

    private fun engineName(context: Context): String = context.getString(
        when (Prefs.getString(K.PLAYER, "null")) {
            "terminalPlayer" -> R.string.text_activitysettingplayerchoose_06
            "mtvPlayer" -> R.string.text_activitysettingplayerchoose_02
            "aliangPlayer" -> R.string.text_activitysettingplayerchoose_04
            else -> R.string.reorganize_player_engine_none
        }
    )

    private fun qualityName(context: Context, value: Int) =
        SettingQualityActivity.qnMap.entries.firstOrNull { it.value == value }?.key
            ?: context.getString(R.string.net_quality_follow_default)

    private fun quality(context: Context, key: String, title: Int): SettingSection {
        val base = Prefs.getInt(K.PLAY_QN, NetworkPlaybackQuality.DEFAULT_QN)
        val current = Prefs.getInt(key, if (key == K.PLAY_QN) base else NetworkPlaybackQuality.FOLLOW_DEFAULT)
        val summary = if (current == NetworkPlaybackQuality.FOLLOW_DEFAULT)
            context.getString(R.string.reorganize_player_follow, qualityName(context, base))
        else qualityName(context, current)
        return nav(context, title, summary, Page.QUALITY.icon) { SettingQualityActivity.open(context, key) }
    }

    /** 保留旧的存档键、默认值、额外回调及互斥关系，只有新界面需要的标题和说明会替换。 */
    private fun renamed(section: SettingSection, name: String, desc: String = section.desc) =
        SettingSection(section.type, name, section.id, desc, section.defaultValue, section.extra, section.oppositeKey)
            .also { it.enabled = section.enabled }

    private fun present(context: Context, section: SettingSection): SettingSection = when (section.id) {
        K.PLAYER_BACKGROUND -> renamed(section, context.getString(R.string.reorganize_player_background),
            if (backgroundBlocked()) context.getString(R.string.reorganize_player_blocked) else section.desc)
        K.PLAYER_DEFAULT_DANMAKU -> renamed(section, context.getString(R.string.reorganize_player_danmaku_default))
        K.PLAYER_DEFAULT_SUBTITLE -> renamed(section, context.getString(R.string.reorganize_player_subtitle_default))
        else -> section
    }

    fun backgroundBlocked() = Prefs.getBoolean(K.PLAYER_BACKGROUND, false) &&
        !Prefs.getBoolean(K.PLAYBACK_NOTIFICATION, true)

    fun prerequisite(key: String) = PlayerSettingsPlan.prerequisite(key, { id, fallback ->
        if (id == DashSettings.KEY_PRELOAD) DashSettings.preloadEnabled() else Prefs.getBoolean(id, fallback)
    }, Prefs::getString)

    fun requiresText(context: Context, parent: Item): String = when (parent.route.key) {
        K.PLAYER_DEFAULT_SPEED -> context.getString(R.string.reorganize_player_require_speed)
        K.PLAYER_DEFAULT_SUBTITLE -> context.getString(R.string.reorganize_player_require_subtitle)
        else -> context.getString(R.string.reorganize_player_requires, parent.section.name)
    }

    /** 搜索预热不统计磁盘缓存。仅打开听歌所在页时需要读实际占用。 */
    fun items(context: Context, page: Page? = null): List<Item> {
        val sections = linkedMapOf<String, SettingSection>()
        val appended = mutableListOf<Item>()
        for (group in PlayerSettingsGroups.build(context, includeCacheUsage = page == Page.SOUND)) {
            for (section in group.sections) {
                val key = when (group.key) {
                    PlayerSettingsGroups.SKIP -> PlayerSettingsPlan.SKIP
                    PlayerSettingsGroups.DASH -> section.id.ifEmpty { PlayerSettingsPlan.DASH_NOTE }
                    PlayerSettingsGroups.DISPLAY -> section.id.ifEmpty { PlayerSettingsPlan.DIAGNOSIS }
                    else -> section.id
                }
                if (key in PlayerSettingsPlan.byKey) {
                    sections[key] = section
                } else {
                    // 提供方追加的行按原顺序留在所属页面，原样复用它的读写逻辑。
                    val (task, fold) = when (group.key) {
                        PlayerSettingsGroups.AUDIO_LISTEN -> Page.SOUND to Fold.LISTEN
                        PlayerSettingsGroups.DANMAKU -> Page.DANMAKU to Fold.FILTER
                        else -> continue
                    }
                    // 旧门面有只提供标题的操作行。只把标题用于兼容导航，不将它当成存档键。
                    val token = key.ifBlank { "legacy.${section.name}" }
                    val id = "host.player.extra.${group.key}.$token"
                    appended += Item(PlayerSettingsPlan.Row(key, id, task, fold), section, section.name)
                }
            }
        }
        val lab = legacyPlayerOptions(context).associateBy { it.id }
        sections.putAll(lab)
        sections[K.PLAY_QN] = quality(context, K.PLAY_QN, R.string.reorganize_player_base)
        sections[K.PLAY_QN_WIFI] = quality(context, K.PLAY_QN_WIFI, R.string.reorganize_player_wifi)
        sections[K.PLAY_QN_MOBILE] = quality(context, K.PLAY_QN_MOBILE, R.string.reorganize_player_mobile)
        sections[K.PLAYER] = nav(context, R.string.pagename_setting_player_choose, engineName(context), Page.ENGINE.icon) {
            context.startActivity(Intent(context, SettingPlayerChooseActivity::class.java))
        }
        sections[PlayerSettingsPlan.LAYOUT] = nav(context, R.string.reorganize_player_layout,
            context.getString(R.string.setting_player_ui_entry_desc), Page.INTERFACE.icon) {
            context.startActivity(Intent(context, SettingPlayerUiActivity::class.java))
        }
        return (PlayerSettingsPlan.rows.mapNotNull { route ->
            val row = sections[route.key] ?: return@mapNotNull null
            Item(route, present(context, row), row.name, route.key in lab)
        } + appended).filter { page == null || it.route.page == page }
    }

    private fun aliases(context: Context, key: String): String {
        fun text(id: Int) = context.getString(id)
        return when (key) {
            K.PLAY_QN -> text(R.string.settingtext_settingsindex_003) + " " + text(R.string.reorganize_player_quality_keywords)
            K.PLAY_QN_WIFI -> text(R.string.net_quality_wifi_title) + " " + text(R.string.net_quality_wifi_desc)
            K.PLAY_QN_MOBILE -> text(R.string.net_quality_mobile_title) + " " + text(R.string.net_quality_mobile_desc) +
                " " + text(R.string.reorganize_player_mobile_keywords)
            K.PLAYER_UI_ROUND_VIDEO_FIT -> text(R.string.round_video_fit_keywords)
            K.PLAYER_QUICK_SCALE, K.PLAYER_QUICK_SCALE_HOLD_MS -> text(R.string.player_quick_scale_keywords)
            K.PLAYER_BACKGROUND -> text(R.string.reorganize_player_bg_keywords)
            K.PLAYER_INTERACTION_CHOICE_SIZE, K.PLAYER_SUBTITLE_SIZE, K.PLAYER_DANMAKU_SIZE ->
                text(R.string.reorganize_player_size_keywords)
            K.PLAYER_DANMAKU_SPEED -> text(R.string.reorganize_player_speed_keywords)
            K.AUDIO_OUTPUT -> text(R.string.reorganize_player_sound_keywords)
            PlayerSettingsPlan.LAYOUT -> text(R.string.pagename_setting_player_ui) + " " + text(R.string.reorganize_player_layout_keywords)
            PlayerSettingsPlan.SKIP -> text(R.string.setting_player_group_skip)
            else -> ""
        }
    }

    private fun pageAlias(context: Context, page: Page): String {
        val oldTitle = when (page) {
            Page.SOUND -> R.string.setting_player_group_silent
            Page.HABITS -> R.string.setting_player_group_defaults
            Page.PICTURE -> R.string.setting_player_group_gesture
            Page.INTERFACE -> R.string.setting_player_group_toolbar
            Page.ENGINE -> R.string.setting_player_group_decode
            else -> return ""
        }
        return context.getString(oldTitle) +
            if (page == Page.PICTURE) " " + context.getString(R.string.setting_player_group_display) else ""
    }

    /** 旧的内置播放器搜索链接可能只有中文组标题。新链接始终按路由标识定位。 */
    fun legacyPage(context: Context, highlight: String): Page? = Page.values().firstOrNull {
        context.getString(it.title) == highlight || pageAlias(context, it).split(" ").contains(highlight)
    }

    val layoutElements = mapOf(
        "topbar" to R.string.setting_player_ui_label_topbar,
        "progress" to R.string.setting_player_ui_label_progress,
        "online" to R.string.setting_player_ui_label_online,
        "blank" to R.string.setting_player_ui_label_blank,
        "play" to R.string.setting_player_ui_label_play,
        "add" to R.string.setting_player_ui_add_slot,
        "reset" to R.string.setting_player_ui_reset
    )

    fun entries(context: Context): List<SettingsIndex.Entry> = buildList {
        fun text(id: Int) = context.getString(id)
        val root = text(R.string.reorganize_player_root)
        fun path(page: Page) = "$root › ${text(page.title)}"
        add(SettingsIndex.Entry(root, text(R.string.reorganize_player_root_desc),
            text(R.string.settingtext_settingmainactivity_001) + " " +
                text(R.string.settingtext_settingmainactivity_002) + " " + text(R.string.pagename_settingterminalplayeractivity_001),
            targetId = "host.player", path = text(R.string.pagename_setting_main)) {
            it.startActivity(Intent(it, SettingTerminalPlayerActivity::class.java))
        })
        val items = items(context)
        for (page in Page.values()) {
            add(SettingsIndex.Entry(text(page.title), text(page.summary), pageAlias(context, page),
                targetId = "host.player.${page.id}", path = root) { open(it, page) })
            val groups = items.filter { it.route.page == page }.groupBy { it.route.fold }
            for ((fold, group) in groups) {
                if (fold != null) {
                    val id = foldId(fold)
                    add(SettingsIndex.Entry(text(fold.title), targetId = id, path = path(page)) { open(it, page, id) })
                }
                for (item in group) {
                    val route = item.route
                    val row = item.section
                    if (route.id.isBlank() || row.name.isBlank() || row.type == "title" || route.key == PlayerSettingsPlan.DIAGNOSIS) continue
                    val parent = prerequisite(route.key)?.let { key -> items.firstOrNull { it.route.key == key } }
                    val desc = if (parent != null) requiresText(context, parent) + " " + row.desc else row.desc
                    val keywords = listOf(item.legacyName, aliases(context, route.key)).joinToString(" ")
                    val location = if (fold == null) path(page) else path(page) + " › " + text(fold.title)
                    add(SettingsIndex.Entry(row.name, desc, keywords, targetId = route.id, path = location,
                        legacyGroup = if (item.lab) "lab" else null, highlightId = row.id) { activity ->
                        when (route.key) {
                            K.PLAY_QN, K.PLAY_QN_WIFI, K.PLAY_QN_MOBILE -> SettingQualityActivity.open(activity, route.key)
                            K.PLAYER -> activity.startActivity(Intent(activity, SettingPlayerChooseActivity::class.java))
                            PlayerSettingsPlan.SKIP -> activity.startActivity(Intent(activity, SettingSkipActivity::class.java))
                            PlayerSettingsPlan.LAYOUT -> activity.startActivity(Intent(activity, SettingPlayerUiActivity::class.java))
                            else -> open(activity, page, route.id)
                        }
                    })
                }
            }
        }
        if (SkipOpEdPrefs.FEATURE_ENABLED) {
            val title = text(R.string.player_s_skip_mode_name)
            add(SettingsIndex.Entry(title, text(R.string.player_s_skip_mode_desc), targetId = "host.player.skip.rule",
                path = path(Page.HABITS) + " › " + text(R.string.player_skip_page_name)) {
                it.startActivity(Intent(it, SettingSkipActivity::class.java).putExtra("highlight", title))
            })
        }
        val editorPath = path(Page.INTERFACE) + " › " + text(R.string.reorganize_player_layout)
        fun editorEntry(key: String, title: Int) = SettingsIndex.Entry(text(title),
            targetId = "host.player.layout.$key", path = editorPath) {
            it.startActivity(Intent(it, SettingPlayerUiActivity::class.java).putExtra(EXTRA_LAYOUT, key))
        }
        for (button in PlayerButtons.ALL) add(editorEntry("button.${button.key}", button.nameRes))
        for ((key, title) in layoutElements) add(editorEntry(key, title))
    }

    fun foldId(fold: Fold) = "host.player.fold.${fold.name}"
}
