package com.RobinNotBad.BiliClient.util

import android.content.SharedPreferences
import com.RobinNotBad.BiliClient.activity.player.PlayerQuickScaleHold
import com.RobinNotBad.BiliClient.activity.player.PlayerLongPressPolicy
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.PageSegmentPreferences
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 人工选择文件的设置迁移协议。与登录凭据导出、Android 系统备份完全独立。
 *
 * v1 只复制经过逐键审核的已存公共设置；文件没有的键不动，未知键不读值/不写入。
 * 禁止从 SharedPreferences.getAll() 反推白名单，也不能把私有功能、用户输入文本、
 * 路径、设备标识、授权状态、账号及历史记录带入文件。
 */
object SettingsTransfer {
    const val FORMAT = "rebili-settings"
    const val VERSION = 1
    const val MAX_IMPORT_BYTES = 128 * 1024

    enum class Group { APPEARANCE, CONTENT, PLAYBACK, DOWNLOAD, NOTIFICATION }
    enum class Failure { FORMAT, VERSION, INVALID_SETTING, STALE, WRITE_FAILED, RESTORE_FAILED }
    class Invalid(val reason: Failure) : IllegalArgumentException(reason.name)
    enum class WriteResult { APPLIED, UNCHANGED, STALE, FAILED_RESTORED, FAILED_RESTORE }

    private class Entry(
        val group: Group,
        val fromJson: (Any?) -> Any?,
        val fromPrefs: (Any?) -> Any? = fromJson
    )

    private val specs: Map<String, Entry> = linkedMapOf<String, Entry>().apply {
        fun bool(group: Group, vararg keys: String) {
            for (key in keys) put(key, Entry(group, { it as? Boolean }))
        }
        fun enum(group: Group, key: String, vararg values: String) {
            put(key, Entry(group, { raw -> (raw as? String)?.takeIf { it in values } }))
        }
        fun int(group: Group, key: String, valid: (Int) -> Boolean) {
            put(key, Entry(group, { raw ->
                when (raw) {
                    is Int -> raw.takeIf(valid)
                    is Long -> raw.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }
                        ?.toInt()?.takeIf(valid)
                    else -> null
                }
            }, { raw -> (raw as? Int)?.takeIf(valid) }))
        }
        fun float(group: Group, key: String, min: Float, max: Float) {
            fun check(value: Float) = value.takeIf { it.isFinite() && it in min..max }
            put(key, Entry(group, { raw -> (raw as? Number)?.toFloat()?.let(::check) },
                { raw -> (raw as? Float)?.let(::check) }))
        }

        val a = Group.APPEARANCE
        val c = Group.CONTENT
        val p = Group.PLAYBACK
        val d = Group.DOWNLOAD
        val n = Group.NOTIFICATION

        bool(a, SettingsKeys.EMOTE_ANIMATED, SettingsKeys.MARQUEE_ENABLE,
            SettingsKeys.SHOW_VIDEO_DURATION, SettingsKeys.UI_AMBIENT_GLOW,
            SettingsKeys.UI_GLASS_COMPONENTS, SettingsKeys.UI_LIQUID_GLASS,
            SettingsKeys.UI_MONET, SettingsKeys.UI_DISABLE_PAGE_TRANSITIONS,
            SettingsKeys.UI_REBOUND_MOTION, SettingsKeys.UI_ROUND_LIST_EFFECT, SettingsKeys.DIALOG_BUTTON_ROW,
            SettingsKeys.DIALOG_TITLE_MARQUEE, SharedPreferencesUtil.MENU_MORE_BUTTON,
            SharedPreferencesUtil.SNACKBAR_ENABLE, SharedPreferencesUtil.LOAD_TRANSITION)
        // 尺寸、绝对 DPI、屏幕校准、圆屏强制、文件路径及桌面图标属于本机，不跨设备迁移。
        float(a, SettingsKeys.FONT_SIZE_SCALE, 0.5f, 2f)
        enum(a, SettingsKeys.THEME, "theme_bilibili_pink", "theme_zhihu_blue", "theme_iqiyi_green",
            "theme_purple_fantasy", "theme_rainbow_fantasy", "theme_classic_gray", "theme_classic_terminal")
        enum(a, SettingsKeys.UI_COLOR_MODE, "dark", "light")
        enum(a, SettingsKeys.UI_STYLE, "m3", "m3_strict", "energy", "classic")
        enum(a, SettingsKeys.MENU_STYLE, "follow", "icon", "line", "grid", "circle", "focus", "text")
        enum(a, SettingsKeys.UI_CORNER_RADIUS, "square", "rounded")
        enum(a, SettingsKeys.UI_CARD_STROKE, "theme", "thin", "bold")
        enum(a, SettingsKeys.UI_TEXT_LINE_SPACING, "standard", "compact")
        enum(a, SettingsKeys.UI_VIDEO_CARD_STYLE, "compact", "big", "bili")
        enum(a, SettingsKeys.UI_AMBIENT_GLOW_SOURCE, "top", "bottom", "left", "right", "center")
        enum(a, SettingsKeys.UI_GLASS_PRESET, "balanced", "steady", "crystal")
        int(a, SettingsKeys.UI_MONET_SEED) { true }
        enum(a, SettingsKeys.UI_BACKGROUND_FIT, "cover", "contain")
        enum(a, SettingsKeys.UI_BACKGROUND_SCRIM, "0", "25", "50", "75")
        for (page in PageSegmentPreferences.Page.values()) bool(a, page.key)

        bool(c, SettingsKeys.FAV_SINGLE, SettingsKeys.FAV_NOTICE, SettingsKeys.COVER_PLAY_ENABLE,
            SettingsKeys.TAGS_ENABLE, SettingsKeys.RELATED_ENABLE, SettingsKeys.LIVE_BY_GUEST,
            SettingsKeys.LIKE_ONE_TRIPLE, SettingsKeys.DETAIL_NOTE_ENTRY,
            SettingsKeys.DETAIL_LIKE_CARD_RING, SettingsKeys.DETAIL_AUTO_JUMP_BANGUMI,
            SettingsKeys.COPY_ENABLE, SettingsKeys.LONG_PRESS_PANEL_ENABLE,
            SettingsKeys.CREATIVE_ENABLE, SettingsKeys.SEARCH_SUGGESTIONS_ENABLE,
            SettingsKeys.IMAGE_REQUEST_JPG, SettingsKeys.IMAGE_NO_LOAD_ONSCROLL,
            SettingsKeys.UI_LONG_IMAGE_WIDTH_FILL, SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL,
            SettingsKeys.RECOMMEND_RERANK_ENABLE, SharedPreferencesUtil.LINK_ENABLE,
            SharedPreferencesUtil.NO_VIP_COLOR, SharedPreferencesUtil.NO_MEDAL,
            SharedPreferencesUtil.REPLY_MARQUEE_NAME, SharedPreferencesUtil.FOLLOW_GROUP_MODE,
            SharedPreferencesUtil.SEARCH_DEFAULT_CONTENT_ENABLE,
            SharedPreferencesUtil.RECENT_UP_DISPLAY_ENABLE,
            SharedPreferencesUtil.RECOMMEND_DEDUP_ENABLE, SharedPreferencesUtil.RECOMMEND_RESTORE_HIDE,
            SharedPreferencesUtil.VIRTUAL_COLLECTION_ENABLE,
            SharedPreferencesUtil.VIRTUAL_COLLECTION_CLICK_PLAY,
            SharedPreferencesUtil.SEARCH_CATEGORY_ARTICLE_SHOW,
            SharedPreferencesUtil.SEARCH_CATEGORY_USER_SHOW,
            SharedPreferencesUtil.SEARCH_CATEGORY_LIVE_SHOW,
            SharedPreferencesUtil.SEARCH_CATEGORY_BANGUMI_SHOW)
        enum(c, SettingsKeys.TOPBAR_LONG_PRESS_MODE, "off", "video_only", "all")
        enum(c, SharedPreferencesUtil.RECOMMEND_SOURCE, SharedPreferencesUtil.RECOMMEND_SOURCE_WEB,
            SharedPreferencesUtil.RECOMMEND_SOURCE_APP, SharedPreferencesUtil.RECOMMEND_SOURCE_BOTH)
        enum(c, SettingsKeys.SHORT_VIDEO_SOURCE, "recommend_page", "story")
        val search = listOf("video", "bangumi", "article", "user", "live")
        fun searchOrder(raw: Any?): String? = (raw as? String)?.let {
            order(it, search, false, stripUnknown = false)?.takeIf { keys -> keys.firstOrNull() == "video" }
                ?.joinToString(";")
        }
        put(SharedPreferencesUtil.SEARCH_CATEGORY_SORT, Entry(c, ::searchOrder))

        bool(p, SettingsKeys.PLAYER_LONGCLICK, SettingsKeys.PLAYER_DOUBLETAP_SEEK,
            SettingsKeys.PLAYER_LONGPRESS_SWITCH, SettingsKeys.PLAYER_SPEED_LOCK, SettingsKeys.PLAYER_SWIPE_LEVELS,
            SettingsKeys.PLAYER_SWIPE_SEEK, SettingsKeys.PLAYER_SEEK_DAMPING,
            SettingsKeys.PLAYER_BACK_KEY_EXIT, SettingsKeys.PLAYER_DOUBLETAP_RESTORE_SCREEN,
            SettingsKeys.PLAYER_FROM_LAST, SettingsKeys.PLAYER_SHOW_ONLINE, SettingsKeys.PLAYER_SCALE,
            SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT,
            SettingsKeys.PLAYER_ZOOM_BOUNDARY_HINT, SettingsKeys.PLAYER_DOUBLEMOVE, SettingsKeys.PLAYER_QUICK_SCALE,
            SettingsKeys.PLAYER_HIGH_ENERGY, SettingsKeys.PLAYER_SHOW_VIEWPOINTS,
            SettingsKeys.PLAYER_DEFAULT_MUTE, SettingsKeys.PLAYER_SPEAKER_WARN,
            SettingsKeys.PLAYER_VOLUME_PAUSE_VIDEO, SettingsKeys.PLAYER_VOLUME_KEY_ADJUST,
            SettingsKeys.PLAYER_UI_SHOW_TITLE, SettingsKeys.PLAYER_UI_SHOW_BATTERY,
            SettingsKeys.PLAYER_UI_SHOW_CLOCK, SettingsKeys.PLAYER_UI_STATUS_WHEN_HIDDEN,
            SettingsKeys.PLAYER_UI_BATTERY_PERCENT, SettingsKeys.PLAYER_DANMAKU_SELF_BORDER,
            SettingsKeys.PLAYER_DANMAKU_ALLOW_OVERLAP, SettingsKeys.PLAYER_DANMAKU_MERGE_DUPLICATE,
            SettingsKeys.PLAYER_DANMAKU_FORCE_R2L, SettingsKeys.PLAYER_DANMAKU_SHOW_SENDER,
            SettingsKeys.SHORTVIDEO_DANMAKU_SEPARATE, SettingsKeys.SHORTVIDEO_DANMAKU_ALLOW_OVERLAP,
            SettingsKeys.PLAYER_SUBTITLE_AUTOSHOW, SettingsKeys.PLAYER_SUBTITLE_AI_ALLOWED,
            SettingsKeys.AUDIO_PREFETCH_ENABLE, SettingsKeys.AUDIO_RESUME_ENABLE)
        // 不迁移输出到外部播放器、系统音量/后台权限、硬件解码、设备按键及隐私相关开关。
        enum(p, SettingsKeys.PLAYER_DEFAULT_DANMAKU, "on", "off", "last")
        enum(p, SettingsKeys.PLAYER_DEFAULT_AUDIO_ONLY, "on", "off", "last")
        bool(p, SettingsKeys.PLAYER_LISTEN_VIDEO_KEEP_SCREEN_ON)
        enum(p, SettingsKeys.PLAYER_DEFAULT_LOOP, "on", "off", "last")
        enum(p, SettingsKeys.PLAYER_DEFAULT_AUTONEXT, "on", "off", "last")
        enum(p, SettingsKeys.PLAYER_DEFAULT_LOOP_LIST, "on", "off", "last", "follow")
        enum(p, SettingsKeys.PLAYER_DEFAULT_AUTONEXT_LIST, "on", "off", "last", "follow")
        enum(p, SettingsKeys.PLAYER_DEFAULT_SPEED, "0.5", "0.75", "1.0", "1.25", "1.5",
            "1.75", "2.0", "3.0", "last", "custom")
        float(p, SettingsKeys.PLAYER_DEFAULT_SPEED_CUSTOM, 0.25f, 4f)
        enum(p, SettingsKeys.PLAYER_DEFAULT_SUBTITLE, "zh", "manual", "off")
        enum(p, SettingsKeys.PLAYER_DEFAULT_ORIENTATION, "landscape", "portrait", "auto")
        enum(p, SettingsKeys.PLAYER_SKIP_OP_ED_MODE, "0", "1", "2", "3", "4")
        enum(p, SettingsKeys.PLAYER_DANMAKU_FPS, "auto", "60", "30", "24")
        enum(p, SettingsKeys.PLAYER_QUICK_SCALE_HOLD_MS, *PlayerQuickScaleHold.values.toTypedArray())
        enum(p, PlayerLongPressPolicy.KEY, *PlayerLongPressPolicy.storedValues.toTypedArray())
        enum(p, SettingsKeys.PLAYER_UI_STATUS_SCALE, "75", "100", "125", "150")
        enum(p, SettingsKeys.PLAYER_DANMAKU_CACHE_MAX_MB, "0", "16", "32", "64", "128")
        enum(p, "player_live_danmaku_duration_factor", "1.0", "1.5", "2.0", "2.5", "3.0")
        enum(p, SettingsKeys.PLAYER_LONGPRESS_HINT_SCALE, "80", "100", "120", "150")
        enum(p, SettingsKeys.PLAYER_SWIPE_SEEK_SCALE, "0.25", "0.5", "1.0", "1.5", "2.0", "3.0")
        int(p, SettingsKeys.PLAY_QN) { it in listOf(16, 64, 80, 116, 120) }
        int(p, SettingsKeys.PLAY_QN_WIFI) { it in listOf(-1, 16, 64, 80, 116, 120) }
        int(p, SettingsKeys.PLAY_QN_MOBILE) { it in listOf(-1, 16, 64, 80, 116, 120) }
        int(p, SettingsKeys.PLAYER_DOUBLETAP_SEEK_SECONDS) { it in 1..120 }
        int(p, SettingsKeys.PLAYER_SEEK_STEP_SECONDS) { it in 3..120 }
        int(p, SettingsKeys.PLAYER_DANMAKU_MAXLINE) { it in 1..100 }
        int(p, SettingsKeys.SHORTVIDEO_DANMAKU_MAXLINE) { it in 1..30 }
        float(p, SettingsKeys.PLAYER_DANMAKU_SIZE, 0.1f, 4f)
        float(p, SettingsKeys.PLAYER_DANMAKU_TRANSPARENCY, 0f, 1f)
        float(p, SettingsKeys.PLAYER_DANMAKU_SPEED, 0.1f, 10f)
        float(p, SettingsKeys.PLAYER_SUBTITLE_DELTA, -10f, 10f)
        int(p, SettingsKeys.PLAYER_SUBTITLE_SIZE) { it in 6..40 }
        float(p, SettingsKeys.PLAYER_INTERACTION_CHOICE_SIZE, 1f, 100f)
        enum(p, SettingsKeys.AUDIO_PREFETCH_MAX_MB, "40", "80", "160", "300")
        put(SettingsKeys.PLAYER_UI_LAYOUT, Entry(p, { raw ->
            // 只接纳现版播放器自己的规范串，避免解析失败时静默替换成默认布局。
            (raw as? String)?.takeIf { it.length <= 4096 && PlayerUiLayout.encode(PlayerUiLayout.parse(it)) == it }
        }))

        bool(d, SettingsKeys.DOWNLOAD_AUTO_RECONNECT, SettingsKeys.CACHE_QUICK_MODE,
            SettingsKeys.FORCE_HIGH_QUALITY, SettingsKeys.CACHE_SORT_ASCENDING,
            FolderPagePrefs.ENABLE, FolderPagePrefs.AUTO_REFRESH)
        enum(d, SettingsKeys.CACHE_SORT_FIELD, "manual", "name", "time", "size", "duration", "collection")
        enum(d, SettingsKeys.CACHE_DEFAULT_QUALITY, "highest", "64", "16", "audio_only", "dialog")
        int(d, SettingsKeys.DOWNLOAD_CONNECTIONS) { it >= 0 }
        int(d, SettingsKeys.DOWNLOAD_MAX_RECONNECTS) {
            it in com.RobinNotBad.BiliClient.service.download.DownloadReconnectSettings.MIN_MAX_RECONNECTS..
                com.RobinNotBad.BiliClient.service.download.DownloadReconnectSettings.MAX_MAX_RECONNECTS
        }
        int(d, SettingsKeys.PARALLEL_DOWNLOAD_VIDEOS) { it in 1..10 }

        bool(n, SettingsKeys.PRIVATE_MSG_INTERCEPT_TIP_ENABLE,
            SettingsKeys.DOWNLOAD_PROGRESS_NOTIFY_ENABLE, SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE,
            SettingsKeys.PLAYER_ACTUAL_QUALITY_NOTIFY_ENABLE,
            SettingsKeys.BATTERY_LOW_ALERT_ENABLE, SharedPreferencesUtil.PRIVATE_MSG_UNREAD_BADGE_ENABLE,
            SharedPreferencesUtil.PRIVATE_MSG_NAME_MARQUEE, SharedPreferencesUtil.NIGHT_REMINDER_ENABLE)
        enum(n, SettingsKeys.BATTERY_LOW_THRESHOLD, "5", "10", "15", "20", "30")
        // 账号通知权限、隐私模式、用户的隐私同意/遥测、调试及自动联网行为留在本机。
    }

    private val publicMenu get() = MenuConfig.publicItems()
    private val publicMySpace get() = MySpaceConfig.ALL_ITEMS
    private val menuKey = SharedPreferencesUtil.MENU_ENABLED
    private val startKey = SharedPreferencesUtil.MENU_START
    private val mainKey = MySpaceConfig.KEY_MAIN
    private val moreKey = MySpaceConfig.KEY_MORE
    private val specialKeys = setOf(menuKey, startKey, mainKey, moreKey)
    val supportedKeys: Set<String> get() = specs.keys + specialKeys

    /** 仅按允许键逐项读取，调用者不需要也不应读取整个偏好表。 */
    interface Store {
        fun read(key: String): Any?
        /** null 表示删除；实现需在同一个编辑事务写入。 */
        fun commit(changes: Map<String, Any?>): Boolean
    }

    class PreferenceStore(private val prefs: SharedPreferences) : Store {
        override fun read(key: String): Any? {
            if (!prefs.contains(key)) return null
            // 旧版本可能把同一键写成了别的类型，回滚时也必须能恢复该原始值。
            val readers: List<() -> Any?> = listOf(
                { prefs.getString(key, null) }, { prefs.getBoolean(key, false) },
                { prefs.getInt(key, 0) }, { prefs.getFloat(key, 0f) },
                { prefs.getLong(key, 0L) }, { prefs.getStringSet(key, null)?.toSet() }
            )
            for (reader in readers) {
                try { return reader() } catch (_: ClassCastException) { }
            }
            return null
        }

        override fun commit(changes: Map<String, Any?>): Boolean {
            val editor = prefs.edit()
            for ((key, value) in changes) {
                when (value) {
                    null -> editor.remove(key)
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Long -> editor.putLong(key, value)
                    is String -> editor.putString(key, value)
                    is Set<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        editor.putStringSet(key, value as Set<String>)
                    }
                    else -> error("Unsupported preference value")
                }
            }
            return editor.commit()
        }
    }

    data class Export(val json: String, val count: Int, val skipped: Int)

    fun export(store: Store): Export {
        val values = JSONObject()
        var skipped = 0
        for ((key, entry) in specs) {
            val current = store.read(key) ?: continue
            val valid = entry.fromPrefs(current)
            if (valid != null) values.put(key, valid) else skipped++
        }
        val menuRaw = store.read(menuKey)
        val publicEnabled = (menuRaw as? String)?.let { order(it, publicMenu, false, stripUnknown = true) }
        if (publicEnabled != null && publicEnabled.containsAll(MenuConfig.FIXED_ITEMS)) {
            values.put(menuKey, publicEnabled.joinToString(";"))
        } else if (menuRaw != null) skipped++
        val start = store.read(startKey)
        if (start is String && start in publicMenu && MenuConfig.canStart(start) &&
            (publicEnabled == null || start in publicEnabled)) values.put(startKey, start)
        else if (start != null) skipped++

        val main = store.read(mainKey)
        val more = store.read(moreKey)
        if (main != null || more != null) {
            val normalized = if ((main == null || main is String) && (more == null || more is String))
                normalizeMySpace(main as? String, more as? String, stripUnknown = true) else null
            if (normalized != null) {
                values.put(mainKey, normalized.first.joinToString(";"))
                values.put(moreKey, normalized.second.joinToString(";"))
            } else skipped++
        }
        val json = JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("settings", values).toString(2)
        return Export(json, values.length(), skipped)
    }

    /** 纯解析：不读本机设置，不落盘，不记录文件中的值或未知键名。 */
    class Import internal constructor(
        internal val values: Map<String, Any>,
        val skipped: Int
    )

    fun decode(text: String): Import {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES || !SettingsJsonStructure.valid(text))
            throw Invalid(Failure.FORMAT)
        val root = try {
            val tokener = JSONTokener(text)
            val value = tokener.nextValue() as? JSONObject ?: throw Invalid(Failure.FORMAT)
            if (tokener.nextClean() != '\u0000') throw Invalid(Failure.FORMAT)
            value
        } catch (_: Exception) {
            throw Invalid(Failure.FORMAT)
        }
        if (root.opt("format") != FORMAT) throw Invalid(Failure.FORMAT)
        val version = root.opt("version")
        if (version !is Int && version !is Long) throw Invalid(Failure.FORMAT)
        if ((version as Number).toLong() != VERSION.toLong()) throw Invalid(Failure.VERSION)
        val record = root.opt("settings") as? JSONObject ?: throw Invalid(Failure.FORMAT)
        val values = linkedMapOf<String, Any>()
        var skipped = 0
        val keys = record.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = specs[key]
            if (entry == null && key !in specialKeys) {
                skipped++
                continue
            }
            val raw = record.opt(key)
            val valid: Any? = if (entry != null) entry.fromJson(raw) else when (key) {
                menuKey -> (raw as? String)?.let { order(it, publicMenu, false, stripUnknown = true) }
                    ?.takeIf { it.containsAll(MenuConfig.FIXED_ITEMS) }?.joinToString(";")
                startKey -> (raw as? String)?.takeIf { it in publicMenu && MenuConfig.canStart(it) }
                mainKey, moreKey -> (raw as? String)?.let {
                    order(it, publicMySpace, true, stripUnknown = true)?.joinToString(";")
                }
                else -> null
            }
            if (valid == null) throw Invalid(Failure.INVALID_SETTING)
            values[key] = valid
        }
        if (mainKey in values || moreKey in values) {
            if (mainKey !in values || moreKey !in values) throw Invalid(Failure.INVALID_SETTING)
            val normalized = normalizeMySpace(values[mainKey] as String, values[moreKey] as String, false)
                ?: throw Invalid(Failure.INVALID_SETTING)
            values[mainKey] = normalized.first.joinToString(";")
            values[moreKey] = normalized.second.joinToString(";")
        }
        if (menuKey in values && startKey in values &&
            (values[startKey] as String) !in (values[menuKey] as String).split(';'))
            throw Invalid(Failure.INVALID_SETTING)
        return Import(values.toMap(), skipped)
    }

    private fun order(raw: String, known: List<String>, allowEmpty: Boolean, stripUnknown: Boolean): List<String>? {
        if (raw.length > 8192) return null
        val keys = if (raw.isEmpty()) emptyList() else raw.split(';')
        if (keys.size > 200 || keys.any { it.isEmpty() }) return null
        val accepted = if (stripUnknown) keys.filter { it in known } else keys
        if (!allowEmpty && accepted.isEmpty()) return null
        if (accepted.any { it !in known } || accepted.distinct().size != accepted.size) return null
        return accepted
    }

    private fun normalizeMySpace(main: String?, more: String?, stripUnknown: Boolean): Pair<List<String>, List<String>>? {
        val left = order(main.orEmpty(), publicMySpace, true, stripUnknown) ?: return null
        val right = order(more.orEmpty(), publicMySpace, true, stripUnknown) ?: return null
        if (left.any { it in right }) return null
        return (left + publicMySpace.filter { it !in left && it !in right }) to right
    }

    /** 保留目标设备已存在的非公共菜单/我的入口，不能由移植文件新增、删除或搬走它们。 */
    private fun preserveLocal(restored: List<String>, current: String?, knownPublic: List<String>): List<String> {
        val merged = restored.toMutableList()
        current.orEmpty().split(';').forEachIndexed { i, key ->
            if (key.isNotBlank() && key !in knownPublic && key !in merged)
                merged.add(i.coerceAtMost(merged.size), key)
        }
        return merged
    }

    class Plan internal constructor(
        internal val expected: Map<String, Any?>,
        internal val writes: Map<String, Any?>,
        val counts: Map<Group, Int>,
        val incomingCount: Int,
        val changedCount: Int,
        val skipped: Int
    ) {
        val hasChanges: Boolean get() = writes.isNotEmpty()
        val enablesLiquidGlass: Boolean get() = writes[SettingsKeys.UI_LIQUID_GLASS] == true
    }

    /** 预览在读取文件后产生，目标设置变了则确认时拒绝陈旧预览。 */
    fun plan(imported: Import, store: Store): Plan {
        val writes = linkedMapOf<String, Any?>().apply { putAll(imported.values) }
        val counts = linkedMapOf<Group, Int>()
        var changed = 0
        val observed = linkedMapOf<String, Any?>()
        fun read(key: String): Any? = if (observed.containsKey(key)) observed[key]
            else store.read(key).also { observed[key] = it }

        val restoredMenu = (writes[menuKey] as? String)?.split(';')
        if (restoredMenu != null) {
            val merged = preserveLocal(restoredMenu, read(menuKey) as? String, publicMenu)
            // 只更新公共菜单回填标记；私有项和本地快捷项继续走目标设备的原状态。
            MenuConfig.saveEnabled(merged, { key, value -> writes[key] = value }, emptyList())
        }
        if (startKey in writes) {
            val candidate = writes[startKey] as String
            val enabled = restoredMenu ?: (read(menuKey) as? String)?.split(';') ?: MenuConfig.DEFAULT_ENABLED
            if (candidate !in enabled) throw Invalid(Failure.INVALID_SETTING)
        }
        for (key in listOf(mainKey, moreKey)) {
            val value = writes[key] as? String ?: continue
            val list = value.split(';').filter(String::isNotEmpty)
            writes[key] = preserveLocal(list, read(key) as? String, publicMySpace).joinToString(";")
        }
        val derivedMenuChanged = restoredMenu != null && writes.any { (key, value) ->
            key !in imported.values && read(key) != value
        }
        for (key in imported.values.keys) {
            if (read(key) != writes[key] || (key == menuKey && derivedMenuChanged)) {
                val group = specs[key]?.group ?: Group.CONTENT
                counts[group] = (counts[group] ?: 0) + 1
                changed++
            }
        }
        val actual = writes.filter { (key, value) -> read(key) != value }.toMutableMap()
        if (actual.isNotEmpty()) {
            // 同一 editor 递增外观版本（也让旧设置页重建，避免旧 View 缓存）。
            actual[AppearanceManager.PREF_KEY_VERSION] =
                AppearanceManager.settingsTransferNextVersion(read(AppearanceManager.PREF_KEY_VERSION))
        }
        return Plan(observed.toMap(), actual.toMap(), counts.toMap(), imported.values.size, changed, imported.skipped)
    }

    /** 一次同步提交；commit=false 已可能改内存，所以恢复本次涉及的键，绝不 clear 全表。 */
    fun apply(plan: Plan, store: Store): WriteResult {
        if (plan.expected.any { (key, value) -> store.read(key) != value }) return WriteResult.STALE
        if (!plan.hasChanges) return WriteResult.UNCHANGED
        if (runCatching { store.commit(plan.writes) }.getOrDefault(false)) return WriteResult.APPLIED
        val restore = plan.writes.keys.associateWith { plan.expected[it] }
        return if (runCatching { store.commit(restore) }.getOrDefault(false))
            WriteResult.FAILED_RESTORED else WriteResult.FAILED_RESTORE
    }
}
