package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerLongPressPolicy
import com.RobinNotBad.BiliClient.player.DanmakuLoadPolicy
import com.RobinNotBad.BiliClient.player.DashSettings
import com.RobinNotBad.BiliClient.player.LiveDanmakuFactorPolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys as K
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 老组号继续服务播放器上的按钮卡片，这里只定义按任务浏览时的顺序、归属与依赖。 */
internal object PlayerSettingsPlan {
    enum class Page(val id: String, val title: Int, val summary: Int, val icon: Int) {
        QUALITY("quality", R.string.reorganize_player_quality, R.string.reorganize_player_quality_desc, R.drawable.icon_setting_visual),
        SOUND("sound", R.string.reorganize_player_sound, R.string.reorganize_player_sound_desc, R.drawable.icon_setting_notify),
        DANMAKU("danmaku", R.string.setting_player_group_danmaku, R.string.reorganize_player_danmaku_desc, R.drawable.icon_setting_danmaku),
        SUBTITLE("subtitle", R.string.setting_player_group_subtitle, R.string.reorganize_player_subtitle_desc, R.drawable.icon_setting_font),
        HABITS("habits", R.string.reorganize_player_habits, R.string.reorganize_player_habits_desc, R.drawable.icon_setting_history),
        PICTURE("picture", R.string.reorganize_player_picture, R.string.reorganize_player_picture_desc, R.drawable.icon_setting_layout_fit),
        INTERFACE("interface", R.string.reorganize_player_interface, R.string.reorganize_player_interface_desc, R.drawable.icon_setting_ui),
        ENGINE("engine", R.string.reorganize_player_engine, R.string.reorganize_player_engine_desc, R.drawable.icon_setting_player)
    }

    enum class Fold(val title: Int) {
        DASH(R.string.setting_player_group_dash),
        VOLUME(R.string.reorganize_player_volume),
        LISTEN(R.string.setting_player_group_audio_listen),
        FILTER(R.string.reorganize_player_danmaku_filter),
        SCENE(R.string.reorganize_player_danmaku_scene),
        LOAD(R.string.reorganize_player_danmaku_advanced),
        COLLECTION(R.string.reorganize_player_collection),
        GESTURES(R.string.reorganize_player_gestures),
        LONGPRESS(R.string.reorganize_player_longpress),
        TOP(R.string.reorganize_player_top),
        COMPAT(R.string.reorganize_player_compat),
        DEBUG(R.string.reorganize_player_debug)
    }

    data class Row(val key: String, val id: String, val page: Page, val fold: Fold?)

    // 路由标识独立于文案、位置和存档名。旧模型中没有偏好键的行使用本地标记，绝不写进存档。
    const val SKIP = "@skip"
    const val DIAGNOSIS = "@diagnosis"
    const val DASH_NOTE = "@dashNote"
    const val LAYOUT = "@layout"
    const val CLEAR_AUDIO = "audio_prefetch_clear_btn"

    val rows: List<Row> = buildList {
        fun group(page: Page, fold: Fold?, vararg items: Pair<String, String>) {
            for ((key, code) in items) add(Row(key, "host.player.${page.id}.$code", page, fold))
        }
        group(Page.QUALITY, null,
            K.PLAY_QN to "default", K.PLAY_QN_WIFI to "wifi", K.PLAY_QN_MOBILE to "mobile")
        group(Page.QUALITY, Fold.DASH,
            DashSettings.KEY_ENABLED to "dash", DASH_NOTE to "cloud",
            DashSettings.KEY_THRESHOLD_QN to "threshold", DashSettings.KEY_PREFER_HEVC to "hevc",
            DashSettings.KEY_CDN_RACE to "race", DashSettings.KEY_SWITCH_KBPS to "bandwidth",
            DashSettings.KEY_BLACKLIST_SEC to "timeout", DashSettings.KEY_PRELOAD to "preload",
            DashSettings.KEY_PRELOAD_DELAY_MS to "delay", DashSettings.KEY_PRELOAD_CHUNK_KB to "size")
        group(Page.SOUND, null,
            K.PLAYER_BACKGROUND to "background", K.PLAYBACK_NOTIFICATION to "notification",
            K.PLAYER_BG_AUTO_AUDIO to "backgroundAudio", SharedPreferencesUtil.PLAYER_MEDIA_SESSION_ENABLE to "media",
            K.AUDIO_OUTPUT to "output", K.PLAYER_DEFAULT_MUTE to "mute", K.PLAYER_MUTE_MODE to "method",
            K.PLAYER_SPEAKER_WARN to "speaker")
        group(Page.SOUND, Fold.VOLUME,
            K.PLAYER_VOLUME_PAUSE_VIDEO to "pause", K.PLAYER_VOLUME_KEY_ADJUST to "adjust",
            K.SHORTVIDEO_SYSTEM_VOLUME to "shortVolume", K.AUDIO_SYSTEM_VOLUME to "audioVolume")
        group(Page.SOUND, Fold.LISTEN,
            K.AUDIO_RESUME_ENABLE to "resume", K.AUDIO_NOTIFICATION to "audioNotification",
            K.AUDIO_CROWN_VOLUME to "crown", K.AUDIO_PREFETCH_ENABLE to "prefetch",
            K.AUDIO_PREFETCH_MAX_MB to "prefetchLimit", CLEAR_AUDIO to "clear")
        group(Page.DANMAKU, null,
            K.PLAYER_DEFAULT_DANMAKU to "default", K.PLAYER_DANMAKU_SIZE to "size",
            K.PLAYER_DANMAKU_MAXLINE to "lines", K.PLAYER_DANMAKU_TRANSPARENCY to "opacity",
            K.PLAYER_DANMAKU_SPEED to "duration", K.PLAYER_DANMAKU_BLOCK_WORDS to "words")
        group(Page.DANMAKU, Fold.FILTER,
            K.PLAYER_DANMAKU_ALLOW_OVERLAP to "overlap", K.PLAYER_DANMAKU_MERGE_DUPLICATE to "merge",
            K.PLAYER_DANMAKU_FORCE_R2L to "scroll", K.PLAYER_DANMAKU_SHOW_SENDER to "sender",
            K.PLAYER_DANMAKU_SELF_BORDER to "border")
        group(Page.DANMAKU, Fold.SCENE,
            K.SHORTVIDEO_DANMAKU_SEPARATE to "separate", K.SHORTVIDEO_DANMAKU_MAXLINE to "shortLines",
            K.SHORTVIDEO_DANMAKU_ALLOW_OVERLAP to "shortOverlap", LiveDanmakuFactorPolicy.KEY to "live")
        group(Page.DANMAKU, Fold.LOAD,
            DanmakuLoadPolicy.KEY_PROTECT to "protect", K.PLAYER_DANMAKU_FPS to "fps",
            K.PLAYER_DANMAKU_CACHE_MAX_MB to "cache", SharedPreferencesUtil.NEW_DANMAKU_API to "source")
        group(Page.SUBTITLE, null,
            K.PLAYER_DEFAULT_SUBTITLE to "default", K.PLAYER_SUBTITLE_AUTOSHOW to "prompt",
            K.PLAYER_SUBTITLE_SIZE to "size", K.PLAYER_SUBTITLE_AI_ALLOWED to "ai",
            K.PLAYER_SUBTITLE_DELTA to "delay")
        group(Page.HABITS, null,
            K.PLAYER_DEFAULT_SPEED to "speed", K.PLAYER_DEFAULT_SPEED_CUSTOM to "custom",
            K.PLAYER_DEFAULT_AUTONEXT to "next", K.PLAYER_DEFAULT_LOOP to "loop", SKIP to "skip",
            K.PLAYER_FROM_LAST to "resume", K.PLAYER_DEFAULT_AUDIO_ONLY to "audio",
            K.PLAYER_LISTEN_VIDEO_KEEP_SCREEN_ON to "listenVideoKeepScreenOn")
        group(Page.HABITS, Fold.COLLECTION,
            K.PLAYER_DEFAULT_AUTONEXT_LIST to "listNext", K.PLAYER_DEFAULT_LOOP_LIST to "listLoop")
        group(Page.PICTURE, null,
            K.PLAYER_DEFAULT_ORIENTATION to "rotation",
            K.PLAYER_UI_ROUND_VIDEO_FIT to "roundVideoFit",
            K.PLAYER_SCALE to "zoom",
            K.PLAYER_QUICK_SCALE to "quickZoom", K.PLAYER_QUICK_SCALE_HOLD_MS to "quickZoomHold",
            K.PLAYER_DOUBLEMOVE to "pan",
            K.PLAYER_ZOOM_BOUNDARY_HINT to "boundary", K.PLAYER_DOUBLETAP_RESTORE_SCREEN to "restore",
            K.PLAYER_DOUBLETAP_SEEK to "double", K.PLAYER_DOUBLETAP_SEEK_SECONDS to "doubleStep",
            K.PLAYER_SWIPE_LEVELS to "levels",
            K.PLAYER_SWIPE_SEEK to "swipe", K.PLAYER_SWIPE_SEEK_SCALE to "swipeScale")
        group(Page.PICTURE, Fold.GESTURES,
            K.PLAYER_SEEK_STEP_SECONDS to "step", K.PLAYER_SEEK_DAMPING to "damping", K.PLAYER_BACK_KEY_EXIT to "exit")
        group(Page.PICTURE, Fold.LONGPRESS,
            K.PLAYER_LONGCLICK to "boost", PlayerLongPressPolicy.KEY to "rate",
            K.PLAYER_SPEED_LOCK to "speedLock",
            K.PLAYER_LONGPRESS_SWITCH to "switch", K.PLAYER_LONGPRESS_HINT_SCALE to "hint")
        group(Page.INTERFACE, null,
            LAYOUT to "layout", K.PLAYER_SHOW_VIEWPOINTS to "segments", K.PLAYER_HIGH_ENERGY to "progress",
            K.PLAYER_SHOW_ONLINE to "online", K.PLAYER_INTERACTION_CHOICE_SIZE to "interaction")
        group(Page.INTERFACE, Fold.TOP,
            K.PLAYER_UI_SHOW_TITLE to "title", K.PLAYER_UI_SHOW_BATTERY to "battery",
            K.PLAYER_UI_BATTERY_PERCENT to "percentage", K.PLAYER_UI_SHOW_CLOCK to "clock",
            K.PLAYER_UI_STATUS_WHEN_HIDDEN to "hidden", K.PLAYER_UI_STATUS_SCALE to "scale")
        group(Page.ENGINE, null, K.PLAYER to "choose")
        group(Page.ENGINE, Fold.COMPAT,
            K.PLAYER_DISPLAY to "render", K.PLAYER_CODEC to "video", K.PLAYER_AUDIO to "audio",
            K.DEV_PLAYER_ROTATE_SOFTWARE to "rotation", K.PLAYER_TEXTURE_LINEAR_FILTER to "filter")
        group(Page.ENGINE, Fold.DEBUG, K.PLAYER_INTERACTION_DEBUG to "debug", DIAGNOSIS to "diagnosis")
    }

    val byKey = rows.associateBy { it.key }

    /** 子项暂不可用时返回先要设置的父项，搜索和页面都只定位、绝不代改。 */
    fun prerequisite(
        key: String,
        enabled: (String, Boolean) -> Boolean,
        choice: (String, String) -> String
    ): String? {
        fun requires(parent: String, initial: Boolean = false) = parent.takeUnless { enabled(it, initial) }
        return when (key) {
            K.PLAYER_DEFAULT_SPEED_CUSTOM -> K.PLAYER_DEFAULT_SPEED.takeUnless {
                choice(it, "1.0") == K.PLAYER_DEFAULT_SPEED_CUSTOM_VALUE
            }
            K.PLAYER_SUBTITLE_AUTOSHOW -> K.PLAYER_DEFAULT_SUBTITLE.takeUnless {
                choice(it, K.PLAYER_DEFAULT_SUBTITLE_MANUAL) == K.PLAYER_DEFAULT_SUBTITLE_MANUAL
            }
            K.SHORTVIDEO_DANMAKU_MAXLINE, K.SHORTVIDEO_DANMAKU_ALLOW_OVERLAP ->
                requires(K.SHORTVIDEO_DANMAKU_SEPARATE, true)
            K.PLAYER_BG_AUTO_AUDIO -> requires(K.PLAYER_BACKGROUND) ?: requires(K.PLAYBACK_NOTIFICATION, true)
            K.AUDIO_PREFETCH_MAX_MB -> requires(K.AUDIO_PREFETCH_ENABLE, true)
            K.PLAYER_UI_BATTERY_PERCENT -> requires(K.PLAYER_UI_SHOW_BATTERY, true)
            K.PLAYER_DOUBLETAP_SEEK_SECONDS -> requires(K.PLAYER_DOUBLETAP_SEEK)
            K.PLAYER_SWIPE_SEEK_SCALE -> requires(K.PLAYER_SWIPE_SEEK)
            K.PLAYER_QUICK_SCALE, K.PLAYER_ZOOM_BOUNDARY_HINT -> requires(K.PLAYER_SCALE, true)
            K.PLAYER_QUICK_SCALE_HOLD_MS -> requires(K.PLAYER_SCALE, true) ?: requires(K.PLAYER_QUICK_SCALE, true)
            PlayerLongPressPolicy.KEY, K.PLAYER_SPEED_LOCK, K.PLAYER_LONGPRESS_SWITCH, K.PLAYER_LONGPRESS_HINT_SCALE ->
                requires(K.PLAYER_LONGCLICK, true)
            DashSettings.KEY_PRELOAD_DELAY_MS, DashSettings.KEY_PRELOAD_CHUNK_KB ->
                requires(DashSettings.KEY_PRELOAD, true)
            else -> null
        }
    }
}
