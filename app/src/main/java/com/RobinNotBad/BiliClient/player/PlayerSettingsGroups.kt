package com.RobinNotBad.BiliClient.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerLongPressPolicy
import com.RobinNotBad.BiliClient.activity.player.PlayerSwipeSeekScalePolicy
import com.RobinNotBad.BiliClient.activity.player.PlayerQuickScaleHold
import com.RobinNotBad.BiliClient.activity.player.PlayerZoomDiagnostics
import com.RobinNotBad.BiliClient.activity.player.PlayerZoomLastSnapshot
import com.RobinNotBad.BiliClient.activity.settings.SettingSkipActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.player.audio.AudioPrefetchCachePolicy
import com.RobinNotBad.BiliClient.player.audio.AudioPrefetchManager
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.DanmakuDiskCache
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.PlaybackKeepAliveGuide
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 内置播放器的设置项分组表。
 *
 * 为什么要单独抽出来：同一个「完整设置」列表现在有两个消费方——
 * 「完整设置」页（[com.RobinNotBad.BiliClient.activity.settings.SettingTerminalPlayerActivity]）
 * 和假播放器的按钮设置卡片（点播放器上的某个按钮，弹出这个按钮管得着的那一组）。
 * 两边必须严格一致，否则会出现「卡片里能调、完整设置里找不到」的错位。
 *
 * 分组只影响**展示顺序与标题**，不改变任何设置项的 key / 类型 / 默认值：
 * 每项仍是 [SettingSection]，落盘键仍是 [SettingsKeys] 里的那串字符串。
 */
object PlayerSettingsGroups {

    /** 手势与滑动：长按、双击、横滑这些摸屏幕的操作。 */
    const val GESTURE = "gesture"

    /** 播放默认值：开播时自动应用的一组初值。 */
    const val DEFAULTS = "defaults"

    /** 静音播放：静音方式、默认静音、调音面板的两条配套开关（26.12.08 新增）。 */
    const val SILENT = "silent"

    /** 自动跳过：片头片尾与可选功能的广告片段（26.11.11 从「画面与显示」拆出）。 */
    const val SKIP = "skip"

    /** 画面与显示：进度条、人数、缩放。 */
    const val DISPLAY = "display"

    /** 渲染与解码：Surface/Texture、硬软解、音频通路。 */
    const val DECODE = "decode"

    /** 弹幕：开关、样式、行数、速度、缓存。 */
    const val DANMAKU = "danmaku"

    /** 字幕：自动弹出、AI、校准、字号。 */
    const val SUBTITLE = "subtitle"

    /** 界面按钮：播放器控制按钮的显隐（后续由按钮布局取代）。 */
    const val TOOLBAR = "toolbar"

    /** 听歌模式：智能预缓存、歌词来源兜底（可选）、按列表独立断点续听。 */
    const val AUDIO_LISTEN = "audio_listen"

    /** DASH 双流：开关、清晰度阈值、编码偏好、CDN 竞速/切流/拉黑、预热（26.12.16 新增）。 */
    const val DASH = "dash"

    /**
     * 一组设置。
     *
     * @param key 组 id，见上面的常量；假界面按它取组。
     * @param title 已本地化的组标题（分组页/卡片上的小标题）。
     * @param sections 组内设置项，内部顺序即展示顺序。
     */
    data class Group(val key: String, val title: String, val sections: List<SettingSection>)

    /** 三态项的显示名（顺序与 [triStateValues] 一一对应；文案见 strings.xml 的 setting_player_option_*）。 */
    private fun triStateNames(context: Context) = listOf(
        context.getString(R.string.setting_player_option_on),
        context.getString(R.string.setting_player_option_off),
        context.getString(R.string.setting_player_option_last)
    )

    /** 三态项的取值，顺序与 [triStateNames] 一一对应。 */
    private val triStateValues = listOf(
        SettingsKeys.PLAYER_DEFAULT_MODE_ON,
        SettingsKeys.PLAYER_DEFAULT_MODE_OFF,
        SettingsKeys.PLAYER_DEFAULT_MODE_LAST
    )

    /**
     * 造一个「点进去选一项」的设置行。
     *
     * 用 `list_choose` 而不是 `choose`：后者是**两选一的 RadioButton、存 Boolean**，
     * 承载不了三态/九档，也存不了字符串值。
     */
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

    /** 保留原分组供按钮卡片与设置目录使用，搜索预热不扫描听歌缓存目录。 */
    fun build(context: Context, includeCacheUsage: Boolean = true): List<Group> {
        // 「播放默认值」各项的默认模式统一由**旧开关**迁移而来，保证升级后行为不变：
        // 旧开关为 true → 默认「开」，否则「关」。（旧键仍在 SettingsKeys 里，标了 legacy）
        val loopDefault = if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_LOOP, false))
            SettingsKeys.PLAYER_DEFAULT_MODE_ON else SettingsKeys.PLAYER_DEFAULT_MODE_OFF
        val audioOnlyDefault = if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_AUDIO_ONLY, false))
            SettingsKeys.PLAYER_DEFAULT_MODE_ON else SettingsKeys.PLAYER_DEFAULT_MODE_OFF
        // 反馈 #117：口径必须与 PlayerActivity.defaultOrientationMode() 完全一致，否则设置页
        // 「默认值」标签显示竖屏、实际播放却横屏（或反过来）。两个旧开关都算：
        // - player_autolandscape：旧「默认横屏」，本来就是为它准备的迁移来源；
        // - ui_landscape（设置页「横屏模式」）：旧实现里它会把播放器一起强制横屏，26.11.x 播放器
        //   方向自成一套后这条被丢掉了，迁移回来才不会让老用户升级后一律竖屏。
        // 这里只是「用户还没显式选过播放方向时」的默认值，选过就以存档为准。
        val orientationDefault =
            if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_AUTOLANDSCAPE, false) ||
                SharedPreferencesUtil.getBoolean(SettingsKeys.UI_LANDSCAPE, false)
            ) SettingsKeys.PLAYER_DEFAULT_ORIENTATION_LANDSCAPE
            else SettingsKeys.PLAYER_DEFAULT_ORIENTATION_PORTRAIT

        return listOf(
            Group(GESTURE, context.getString(R.string.setting_player_group_gesture), gesture(context)),
            Group(DEFAULTS, context.getString(R.string.setting_player_group_defaults),
                defaults(context, loopDefault, audioOnlyDefault, orientationDefault)),
            Group(SILENT, context.getString(R.string.setting_player_group_silent), silent(context)),
            Group(SKIP, context.getString(R.string.setting_player_group_skip), skip(context)),
            Group(DISPLAY, context.getString(R.string.setting_player_group_display), display(context)),
            Group(DECODE, context.getString(R.string.setting_player_group_decode), decode(context)),
            Group(DANMAKU, context.getString(R.string.setting_player_group_danmaku), danmaku(context)),
            Group(SUBTITLE, context.getString(R.string.setting_player_group_subtitle), subtitle(context)),
            Group(AUDIO_LISTEN, context.getString(R.string.setting_player_group_audio_listen), audioListen(context, includeCacheUsage)),
            Group(DASH, context.getString(R.string.setting_player_group_dash), dash(context)),
            Group(TOOLBAR, context.getString(R.string.setting_player_group_toolbar), toolbar(context))
        )
    }

    /** 按组 id 取一组；没这一组就返回 null（假界面的格子映射不到组时据此走「换一个 / 移除」）。 */
    fun group(context: Context, key: String): Group? = build(context).firstOrNull { it.key == key }

    /**
     * 拍平成「完整设置」页要的单层列表：每组前面插一行 `title`。
     *
     * 拍平后的 position 就是列表位置，[com.RobinNotBad.BiliClient.activity.settings.applyListChooseResult]
     * 与 `scrollToHighlight` 都直接按它反查，所以这里不能过滤、不能重排。
     */
    fun flatten(context: Context): List<SettingSection> {
        val out = ArrayList<SettingSection>(64)
        for (group in build(context)) {
            out.add(SettingSection("title", group.title, "", "", ""))
            out.addAll(group.sections)
        }
        return out
    }

    /**
     * 静音播放组（26.12.08；26.12.10 把「声音输出」三档并进来）。
     *
     * 组内顺序按用户实际要回答的三个问题排，别再往里塞别的东西：
     * 1. **要不要出声**——「声音输出」（正常 / 仅蓝牙 / 完全静音，存 [SettingsKeys.AUDIO_OUTPUT]）；
     * 2. **静音时怎么静**——「静音播放方式」（无极调音置零 / 系统音量置零）；
     * 3. **什么时候静**——「默认静音播放」「未连耳机外放提醒」。
     *
     * 方式必须走 [listChoose] 按**字符串**存（[SilentPlayPolicy.MODE_GAIN] / [SilentPlayPolicy.MODE_SYSTEM]）：
     * 用 choose 只能存布尔，播放页按字符串读会撞类型保险丝静默回落默认值
     * （与「显示方式」当初踩的是同一个坑，见 [decode] 里的注释）。
     *
     * 26.12.10：「调音时暂停视频」「调音支持按键与数值微调」两项挪回 [gesture]——它们管的是
     * 调音面板，跟静音无关；留在静音组里正是「越看越糊涂」的来源之一。
     */
    private fun silent(context: Context) = listOf(
        // 声音输出（反馈 #460，26.12.10 从「选择播放器」页搬进来）：原来它和静音方式分居两页，
        // 用户在「静音播放」里找不到「完全静音」，在「选择播放器」里又看不到「怎么静」。
        // 存的是字符串（normal / bt_only / mute），所以必须 list_choose；播放页每次下发音量前
        // 都重读存档，选完立刻生效，不用重进播放页、也不用重启。
        listChoose(
            context.getString(R.string.setting_audio_output_mode),
            SettingsKeys.AUDIO_OUTPUT,
            context.getString(R.string.desc_setting_audio_output_mode),
            AudioOutputPolicy.MODE_NORMAL,
            AudioOutputPolicy.MODES.map { context.getString(AudioOutputPolicy.labelRes(it)) },
            AudioOutputPolicy.MODES
        ),
        listChoose(
            context.getString(R.string.setting_player_mute_mode),
            SettingsKeys.PLAYER_MUTE_MODE,
            context.getString(R.string.desc_player_mute_mode),
            SilentPlayPolicy.DEFAULT_MODE,
            listOf(
                context.getString(R.string.setting_player_mute_mode_gain),
                context.getString(R.string.setting_player_mute_mode_system)
            ),
            listOf(SilentPlayPolicy.MODE_GAIN, SilentPlayPolicy.MODE_SYSTEM)
        ),
        // 默认静音：播放页开播前并进「这一次要不要静音」的判据（见 PlayerApi.buildTerminalPlayerIntent）
        SettingSection("switch", context.getString(R.string.setting_player_default_mute),
            SettingsKeys.PLAYER_DEFAULT_MUTE, context.getString(R.string.desc_player_default_mute), "false"),
        // 反馈 #501：未连耳机且有外放声音时，起播前弹窗确认（默认关闭，不打扰日常外放用户）
        SettingSection(
            "switch",
            context.getString(R.string.setting_player_speaker_warn),
            SettingsKeys.PLAYER_SPEAKER_WARN,
            context.getString(R.string.desc_player_speaker_warn),
            "false"
        )
    )

    private fun gesture(context: Context) = listOf(
        SettingSection("switch", context.getString(R.string.setting_player_longpress_boost),
            SettingsKeys.PLAYER_LONGCLICK, "", "true"),
        // #61：长按加速的**倍率**。上面那个开关管「允不允许长按加速」，这一项管「加速到几倍」。
        // 存档键/档位/默认值全部来自 PlayerLongPressPolicy（播放页每次长按重读，改完即生效）。
        listChoose(
            context.getString(R.string.setting_player_longpress_speed_name),
            PlayerLongPressPolicy.KEY,
            context.getString(R.string.setting_player_longpress_speed_desc),
            PlayerLongPressPolicy.DEFAULT_STORED,
            PlayerLongPressPolicy.displayNames,
            PlayerLongPressPolicy.storedValues
        ),
        SettingSection("switch", context.getString(R.string.setting_player_speed_lock),
            SettingsKeys.PLAYER_SPEED_LOCK, context.getString(R.string.desc_player_speed_lock),
            PlayerSpeedLockPolicy.DEFAULT_ENABLED.toString()),
        SettingSection("switch", context.getString(R.string.setting_player_doubletap_seek),
            SettingsKeys.PLAYER_DOUBLETAP_SEEK, "", "false"),
        // task-14 ③：长按倍速期间上下划切视频（上划=下一条）。默认开，无连播队列时静默。
        SettingSection("switch",
            context.getString(R.string.player_s_longpress_switch_name),
            SettingsKeys.PLAYER_LONGPRESS_SWITCH,
            context.getString(R.string.player_s_longpress_switch_desc),
            LongPressSwitchPolicy.DEFAULT_SWITCH_ENABLED.toString()),
        // task-14 ④：长按倍速提示「x 3.0」的文字大小（80%~150%）。
        listChoose(
            context.getString(R.string.player_s_hint_scale_name),
            SettingsKeys.PLAYER_LONGPRESS_HINT_SCALE,
            context.getString(R.string.player_s_hint_scale_desc),
            LongPressSwitchPolicy.HINT_DEFAULT_STORED,
            LongPressSwitchPolicy.hintDisplayNames,
            LongPressSwitchPolicy.hintStoredValues
        ),
        SettingSection("switch", context.getString(R.string.setting_player_swipe_levels),
            SettingsKeys.PLAYER_SWIPE_LEVELS, context.getString(R.string.desc_setting_player_swipe_levels), "false"),
        SettingSection("switch", context.getString(R.string.setting_player_swipe_seek),
            SettingsKeys.PLAYER_SWIPE_SEEK, context.getString(R.string.desc_setting_player_swipe_seek), "false"),
        // #449：只调整上一项的画面横滑手势，不改变底部进度条。
        SettingSection("switch", context.getString(R.string.setting_player_seek_damping),
            SettingsKeys.PLAYER_SEEK_DAMPING, context.getString(R.string.desc_player_seek_damping), "true"),
        // 反馈 #117 / #135 / #139②：播放页退不出去的根治开关。
        // **默认关**（26.11.14 按用户要求从默认开改成默认关；[PlayerActivity.backKeyExitEnabled]
        // 的兜底值必须同步改成 false，两处不一致会表现为「设置页显示关、实际按开走」）。
        // 放在「左右滑动控制进度」下面是有意的：两者互相影响（开着滑动调进度时返回键曾被吞掉），
        // 用户改完上面那项、发现退不出去，一眼就能看到这一项。关掉即回到旧语义（含 noSwipe 主题）。
        SettingSection("switch", context.getString(R.string.setting_player_back_key_exit),
            SettingsKeys.PLAYER_BACK_KEY_EXIT, context.getString(R.string.desc_player_back_key_exit), "false"),
        // 反馈 #94a：手表 dpi 低时横滑一点点就跨过很长一段，倍率交给用户自己调。
        // 档位/默认值/换算都在 PlayerSwipeSeekScalePolicy 里，播放页每次横滑重读存档。
        listChoose(
            context.getString(R.string.setting_player_swipe_seek_scale_name),
            PlayerSwipeSeekScalePolicy.KEY,
            context.getString(R.string.setting_player_swipe_seek_scale_desc),
            PlayerSwipeSeekScalePolicy.DEFAULT_STORED,
            PlayerSwipeSeekScalePolicy.displayNames,
            PlayerSwipeSeekScalePolicy.storedValues
        ),
        SettingSection("switch", context.getString(R.string.setting_player_doubletap_restore_scale),
            SettingsKeys.PLAYER_DOUBLETAP_RESTORE_SCREEN,
            context.getString(R.string.desc_player_doubletap_restore_scale), "false"),
        SettingSection("input_int", context.getString(R.string.setting_player_doubletap_seek_seconds),
            SettingsKeys.PLAYER_DOUBLETAP_SEEK_SECONDS, "", "10"),
        // G02：±N 秒快退/快进按钮的步长（3–120 秒，越界由 PlayerSeekStepPolicy 兜回来）
        SettingSection("input_int", context.getString(R.string.player_port_seek_step_name),
            SettingsKeys.PLAYER_SEEK_STEP_SECONDS,
            context.getString(R.string.player_port_seek_step_desc), "10"),
        // 控制台反馈 #476：打开「后台/熄屏继续播放」时顺手补两件事——通知权限缺了当场申请并说明，
        // 首次打开弹一次电池优化/自启动引导（只弹一次，见 PlaybackKeepAliveGuide.shouldShowBatteryGuide）。
        // 用 SwitchExtra 的 onChange 而不是新开 Activity：落盘在 SettingsAdapter 里已经先做完，
        // 回调只读新值，不回滚用户的选择。
        SettingSection("switch", context.getString(R.string.setting_player_background),
            SettingsKeys.PLAYER_BACKGROUND, context.getString(R.string.desc_setting_player_background), "false",
            SettingsAdapter.SwitchExtra { enabled ->
                if (enabled) PlaybackKeepAliveGuide.onBackgroundPlaybackEnabled(context)
            }),
        SettingSection("switch", context.getString(R.string.setting_player_bg_auto_audio),
            SettingsKeys.PLAYER_BG_AUTO_AUDIO,
            context.getString(R.string.desc_setting_player_bg_auto_audio), "false"),
        // 反馈 #241：小天才这类手表上，后台播放挂出的常驻通知条很容易被误触，一点就把应用关掉了。
        // 默认开（老行为不变）；关掉后通知条与后台保活一起去掉，见 PlaybackNotificationPolicy。
        SettingSection("switch", context.getString(R.string.setting_player_playback_notification),
            SettingsKeys.PLAYBACK_NOTIFICATION,
            context.getString(R.string.desc_setting_player_playback_notification), "true"),
        // 反馈 #191：短视频的音量键默认仍调 App 内增益（1% 一档），想要联动系统音量的人打开这一项。
        SettingSection("switch", context.getString(R.string.player_port_system_volume_name),
            SettingsKeys.SHORTVIDEO_SYSTEM_VOLUME,
            context.getString(R.string.player_port_system_volume_desc), "false"),
        // 调音面板的两条配套开关（26.12.08 曾放在「静音播放」组，26.12.10 挪回来）。
        // 它们改的是**调音**：打开调音面板要不要先暂停、音量键能不能微调，跟「静不静音」无关。
        // 放在这一组末尾，紧挨着上面那条「短视频音量键联动系统音量」——都是「音量怎么调」。
        SettingSection("switch", context.getString(R.string.setting_player_volume_pause),
            SettingsKeys.PLAYER_VOLUME_PAUSE_VIDEO,
            context.getString(R.string.desc_player_volume_pause), "true"),
        SettingSection("switch", context.getString(R.string.setting_player_volume_key_adjust),
            SettingsKeys.PLAYER_VOLUME_KEY_ADJUST,
            context.getString(R.string.desc_player_volume_key_adjust), "true")
    )

    private fun defaults(
        context: Context,
        loopDefault: String,
        audioOnlyDefault: String,
        orientationDefault: String
    ) = listOf(
        listChoose(context.getString(R.string.setting_player_default_danmaku),
            SettingsKeys.PLAYER_DEFAULT_DANMAKU,
            context.getString(R.string.desc_setting_player_default_danmaku),
            SettingsKeys.PLAYER_DEFAULT_MODE_LAST, triStateNames(context), triStateValues),
        listChoose(context.getString(R.string.setting_player_default_audio_only),
            SettingsKeys.PLAYER_DEFAULT_AUDIO_ONLY,
            context.getString(R.string.desc_audio_only),
            audioOnlyDefault, triStateNames(context), triStateValues),
        SettingSection("switch", context.getString(R.string.setting_player_listen_video_keep_screen_on),
            SettingsKeys.PLAYER_LISTEN_VIDEO_KEEP_SCREEN_ON,
            context.getString(R.string.desc_player_listen_video_keep_screen_on), "false"),
        listChoose(context.getString(R.string.setting_player_default_loop),
            SettingsKeys.PLAYER_DEFAULT_LOOP,
            context.getString(R.string.desc_setting_player_default_loop),
            loopDefault, triStateNames(context), triStateValues),
        listChoose(context.getString(R.string.setting_player_default_autonext),
            SettingsKeys.PLAYER_DEFAULT_AUTONEXT,
            context.getString(R.string.desc_setting_player_default_autonext),
            SettingsKeys.PLAYER_DEFAULT_MODE_OFF, triStateNames(context), triStateValues),
        // 反馈 #417：收藏夹 / 缓存文件夹里的虚拟合集，循环与连播可以各自定死，
        // 默认「跟随单视频」——没动过这两项的用户，合集行为与从前完全一致。
        listChoose(context.getString(R.string.setting_player_default_loop_list),
            SettingsKeys.PLAYER_DEFAULT_LOOP_LIST,
            context.getString(R.string.desc_setting_player_default_loop_list),
            SettingsKeys.PLAYER_DEFAULT_MODE_FOLLOW,
            listOf(context.getString(R.string.setting_player_option_follow_single)) + triStateNames(context),
            listOf(SettingsKeys.PLAYER_DEFAULT_MODE_FOLLOW) + triStateValues),
        listChoose(context.getString(R.string.setting_player_default_autonext_list),
            SettingsKeys.PLAYER_DEFAULT_AUTONEXT_LIST,
            context.getString(R.string.desc_setting_player_default_autonext_list),
            SettingsKeys.PLAYER_DEFAULT_MODE_FOLLOW,
            listOf(context.getString(R.string.setting_player_option_follow_single)) + triStateNames(context),
            listOf(SettingsKeys.PLAYER_DEFAULT_MODE_FOLLOW) + triStateValues),
        listChoose(context.getString(R.string.setting_player_default_speed),
            SettingsKeys.PLAYER_DEFAULT_SPEED,
            context.getString(R.string.desc_setting_player_default_speed),
            "1.0",
            listOf(
                "0.5x", "0.75x", "1.0x", "1.25x", "1.5x", "1.75x", "2.0x", "3.0x",
                context.getString(R.string.setting_player_option_last),
                context.getString(R.string.setting_player_speed_option_custom)
            ),
            listOf("0.5", "0.75", "1.0", "1.25", "1.5", "1.75", "2.0", "3.0", SettingsKeys.PLAYER_DEFAULT_MODE_LAST,
                SettingsKeys.PLAYER_DEFAULT_SPEED_CUSTOM_VALUE)),
        // 反馈 #287：选了「自定义…」之后真正生效的数值从这一行读。
        // 单独立一行而不是塞进上面的选择项：设置页的选择项只能显示列表里已有的值（不命中显示
        // 「点击选择」），把 1.37 写成选项既选不了也显示不出来。
        SettingSection("input_float", context.getString(R.string.setting_player_custom_speed),
            SettingsKeys.PLAYER_DEFAULT_SPEED_CUSTOM,
            context.getString(R.string.desc_setting_player_custom_speed), "1.0"),
        listChoose(context.getString(R.string.setting_player_default_subtitle),
            SettingsKeys.PLAYER_DEFAULT_SUBTITLE,
            context.getString(R.string.desc_setting_player_default_subtitle),
            SettingsKeys.PLAYER_DEFAULT_SUBTITLE_MANUAL,
            listOf(
                context.getString(R.string.setting_player_option_subtitle_zh),
                context.getString(R.string.setting_player_option_subtitle_manual),
                context.getString(R.string.setting_player_option_subtitle_off)
            ),
            listOf(
                SettingsKeys.PLAYER_DEFAULT_SUBTITLE_ZH,
                SettingsKeys.PLAYER_DEFAULT_SUBTITLE_MANUAL,
                SettingsKeys.PLAYER_DEFAULT_SUBTITLE_OFF
            )),
        listChoose(context.getString(R.string.setting_player_default_orientation),
            SettingsKeys.PLAYER_DEFAULT_ORIENTATION,
            context.getString(R.string.desc_setting_player_default_orientation),
            orientationDefault,
            listOf(
                context.getString(R.string.setting_player_option_orientation_landscape),
                context.getString(R.string.setting_player_option_orientation_portrait),
                context.getString(R.string.setting_player_option_orientation_auto)
            ),
            listOf(
                SettingsKeys.PLAYER_DEFAULT_ORIENTATION_LANDSCAPE,
                SettingsKeys.PLAYER_DEFAULT_ORIENTATION_PORTRAIT,
                SettingsKeys.PLAYER_DEFAULT_ORIENTATION_AUTO
            )),
        SettingSection("switch", context.getString(R.string.setting_player_from_last),
            SettingsKeys.PLAYER_FROM_LAST, context.getString(R.string.desc_fromlast), "true")
    )

    private fun display(context: Context): List<SettingSection> {
        val out = ArrayList<SettingSection>(8)
        // 顶部标题栏三件套：原来标题栏是常显、没有开关，26.11.06 补上，默认全开与旧行为一致
        out.add(SettingSection("switch", context.getString(R.string.setting_player_ui_show_title),
            SettingsKeys.PLAYER_UI_SHOW_TITLE, "", "true"))
        out.add(SettingSection("switch", context.getString(R.string.setting_player_ui_show_battery),
            SettingsKeys.PLAYER_UI_SHOW_BATTERY, "", "true"))
        // 「电量显示百分比」：打开后顶栏用百分比数字顶替电池图标，默认关（与改造前一致）
        out.add(SettingSection("switch", context.getString(R.string.setting_player_ui_battery_percent),
            SettingsKeys.PLAYER_UI_BATTERY_PERCENT,
            context.getString(R.string.desc_player_ui_battery_percent), "false"))
        out.add(SettingSection("switch", context.getString(R.string.setting_player_ui_show_clock),
            SettingsKeys.PLAYER_UI_SHOW_CLOCK, "", "true"))
        out.add(SettingSection("switch", context.getString(R.string.setting_player_ui_status_when_hidden),
            SettingsKeys.PLAYER_UI_STATUS_WHEN_HIDDEN, context.getString(R.string.desc_player_ui_status_when_hidden), "false"))
        out.add(listChoose(context.getString(R.string.setting_player_ui_status_scale),
            SettingsKeys.PLAYER_UI_STATUS_SCALE, context.getString(R.string.desc_player_ui_status_scale),
            PlayerStatusPolicy.DEFAULT_SCALE, PlayerStatusPolicy.scaleLabels, PlayerStatusPolicy.scaleValues))
        out.add(SettingSection("switch", context.getString(R.string.setting_player_show_online),
            SettingsKeys.PLAYER_SHOW_ONLINE, context.getString(R.string.desc_showonline),
            "false"))
        out.add(SettingSection("switch", context.getString(R.string.setting_round_player_video_fit),
            SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT, context.getString(R.string.desc_round_player_video_fit),
            "false"))
        out.add(SettingSection("switch", context.getString(R.string.setting_player_scale),
            SettingsKeys.PLAYER_SCALE, context.getString(R.string.desc_scale), "true"))
        out.add(SettingSection("switch", context.getString(R.string.player_quick_scale_title),
            SettingsKeys.PLAYER_QUICK_SCALE, context.getString(R.string.player_quick_scale_desc), "true"))
        out.add(listChoose(context.getString(R.string.player_quick_hold_title),
            SettingsKeys.PLAYER_QUICK_SCALE_HOLD_MS, context.getString(R.string.player_quick_hold_desc),
            PlayerQuickScaleHold.DEFAULT, PlayerQuickScaleHold.values.map {
                if (it == PlayerQuickScaleHold.DEFAULT) context.getString(R.string.player_quick_hold_default)
                else context.getString(R.string.player_quick_hold_ms, it)
            }, PlayerQuickScaleHold.values))
        // 紧挨着缩放开关（反馈 #479）：缩放到上下限时轻震一下，提示已经到头了
        // 默认关（26.12.14 由用户拍板从「开」改回「关」）：默认就震会在日常拖动进度/缩放时频繁误触。
        out.add(SettingSection("switch", context.getString(R.string.setting_player_zoom_boundary_hint),
            SettingsKeys.PLAYER_ZOOM_BOUNDARY_HINT,
            context.getString(R.string.desc_player_zoom_boundary_hint), "false"))
        out.add(SettingSection("switch", context.getString(R.string.setting_player_double_move),
            SettingsKeys.PLAYER_DOUBLEMOVE, context.getString(R.string.desc_doublemove),
            "true"))
        out.add(SettingSection("switch", context.getString(R.string.setting_player_high_energy),
            SettingsKeys.PLAYER_HIGH_ENERGY, context.getString(R.string.desc_player_high_energy), "false"))
        // 缩放诊断的「一键取证」入口（反馈 #128 / #102）。只在「互动视频调试」打开时出现：
        // 这是给复现问题后收集现场用的，正常用户不需要，也不该在设置里多出一行看不懂的东西。
        // 复制的内容由 PlayerZoomDiagnostics.report() 拼装，快照是播放页留的最后一次现场。
        if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_INTERACTION_DEBUG, false)) {
            out.add(
                SettingSection(
                    "nav",
                    context.getString(R.string.player_zoom_dump_name),
                    "",
                    context.getString(R.string.desc_player_zoom_dump),
                    "",
                    SettingsAdapter.NavExtra(R.drawable.icon_menu, { view -> copyZoomDump(view.context) })
                )
            )
        }
        return out
    }

    /** 把播放器缩放相关的状态拼成一段文本放进剪贴板，用户直接贴给开发者。 */
    private fun copyZoomDump(context: Context) {
        val saved = PlayerZoomDiagnostics.Saved(
            scaleEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true),
            // 取**原始**存档字符串：播放器读 player_display 用的是布尔，两者对不上时要看得见
            displayValue = SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DISPLAY, ""),
            doubleMoveEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DOUBLEMOVE, true)
        )
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val text = PlayerZoomDiagnostics.report(saved, PlayerZoomLastSnapshot.last, stamp)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(
            ClipData.newPlainText(context.getString(R.string.player_zoom_dump_name), text)
        )
        MsgUtil.showMsg(context.getString(R.string.msg_player_zoom_dump_copied))
    }

    /**
     * 「自动跳过」：片头片尾与广告片段这两个数据源的跳过设置，26.11.14 起整体搬进二级页
     * [com.RobinNotBad.BiliClient.activity.settings.SettingSkipActivity]。
     *
     * 搬走的理由有两层：一是广告片段从「六档 + 自定义勾选」改成**逐类别三档**后，
     * 光类别就有十行，塞在播放器长列表里会淹没其它设置；二是片头片尾与广告片段本来就是
     * 同一种事（到点跳走）的两个数据源，放同一页才看得出「番剧走片头片尾、普通投稿走社区
     * 标注」的区别。入口在「选择播放器」页的「播放器界面」与「清晰度」之间。
     *
     * 这里留一行指向它，免得从「完整设置」进来的人找不到（老用户记得这个分组在这）。
     */
    private fun skip(context: Context): List<SettingSection> = listOf(
        SettingSection(
            "nav",
            context.getString(R.string.player_skip_page_name),
            "",
            context.getString(R.string.player_skip_page_desc),
            "",
            SettingsAdapter.NavExtra(R.drawable.icon_menu, { view ->
                view.context.startActivity(
                    Intent(view.context, SettingSkipActivity::class.java)
                )
            })
        )
    )
    private fun decode(context: Context) = listOf(
        // 显示方式：**必须走 list_choose（按字符串存）**。
        // 这一行以前是 `choose`（两选一 RadioButton，写的是布尔），而播放器按字符串读
        // （PlayerActivity 的 getString(PLAYER_DISPLAY) → PlayerDisplayModePolicy），
        // `SharedPreferencesUtil.getString` 撞类型保险丝就静默回落 sdk 默认值——不管用户选哪项
        // 都不生效，26.11.16「播放器设置失效」的根因之一（模拟器已复现：存档里是 Boolean，
        // 按 string 读抛 ClassCastException）。老存档由 BiliTerminal 启动时一次性迁移。
        listChoose(
            context.getString(R.string.setting_player_display_mode),
            SettingsKeys.PLAYER_DISPLAY,
            context.getString(R.string.desc_display),
            PlayerDisplayModePolicy.defaultFor(Build.VERSION.SDK_INT),
            listOf(
                context.getString(R.string.setting_player_display_option_texture),
                context.getString(R.string.setting_player_display_option_surface)
            ),
            listOf(PlayerDisplayModePolicy.TEXTURE_VIEW, PlayerDisplayModePolicy.SURFACE_VIEW)
        ),
        SettingSection("choose", context.getString(R.string.setting_player_codec),
            SettingsKeys.PLAYER_CODEC, context.getString(R.string.desc_videocodec), "true",
            arrayOf(
                context.getString(R.string.setting_player_option_codec_hw),
                context.getString(R.string.setting_player_option_codec_sw)
            )),
        SettingSection("choose", context.getString(R.string.setting_player_audio_output),
            SettingsKeys.PLAYER_AUDIO, context.getString(R.string.desc_audiocodec), "false",
            arrayOf("OpenSles", "AudioTrack"))
    )

    private fun danmaku(context: Context): List<SettingSection> = listOf(
        SettingSection("switch", context.getString(R.string.setting_player_danmaku_allow_overlap),
            SettingsKeys.PLAYER_DANMAKU_ALLOW_OVERLAP, "", "true"),
        SettingSection("switch", context.getString(R.string.setting_player_danmaku_merge_duplicate),
            SettingsKeys.PLAYER_DANMAKU_MERGE_DUPLICATE, "", "false"),
        // 弹幕数量保护：超过阈值不自动加载（可在播放器里点弹幕按钮强制加载）。
        // 判据/阈值在 player/DanmakuLoadPolicy，这里只落开关。
        SettingSection("switch",
            context.getString(R.string.player_port_danmaku_guard_name),
            DanmakuLoadPolicy.KEY_PROTECT,
            context.getString(R.string.player_port_danmaku_guard_desc, DanmakuLoadPolicy.AUTO_LOAD_LIMIT),
            DanmakuLoadPolicy.DEFAULT_PROTECT.toString()),
        SettingSection("switch", context.getString(R.string.setting_player_danmaku_force_r2l),
            SettingsKeys.PLAYER_DANMAKU_FORCE_R2L,
            context.getString(R.string.desc_danmaku_force_r2l), "false"),
        // G01 弹幕屏蔽词：一段自由文本，命中的弹幕不显示。
        // 解析与判定在 player/DanmakuBlockWordPolicy，生效粒度是「下一次加载弹幕」
        // （与「本人弹幕边框」一致：快照在 configureAndPrepare 里拍一次）。
        SettingSection("input_string",
            context.getString(R.string.player_port_danmaku_block_words_name),
            SettingsKeys.PLAYER_DANMAKU_BLOCK_WORDS,
            context.getString(R.string.player_port_danmaku_block_words_desc), ""),
        SettingSection("switch", context.getString(R.string.setting_player_danmaku_show_sender),
            SettingsKeys.PLAYER_DANMAKU_SHOW_SENDER,
            context.getString(R.string.desc_danmaku_showsender), "true"),
        // 本人弹幕边框（批次 3）：按登录 mid 的 CRC32 比对弹幕发送者，给自己的弹幕描一圈主题色。
        // 判定与染色在 player/DanmakuSelfStylePolicy + DanmakuManager；开关/换肤在下次 prepare 生效。
        SettingSection("switch",
            context.getString(R.string.danmaku_self_border_name),
            SettingsKeys.PLAYER_DANMAKU_SELF_BORDER,
            context.getString(R.string.danmaku_self_border_desc), "true"),
        // 直播滚动弹幕停留时长倍率（与录播的「弹幕速度」相互独立）
        listChoose(
            context.getString(R.string.player_port_live_danmaku_factor_name),
            LiveDanmakuFactorPolicy.KEY,
            context.getString(R.string.player_port_live_danmaku_factor_desc),
            LiveDanmakuFactorPolicy.DEFAULT.toString(),
            LiveDanmakuFactorPolicy.displayNames,
            LiveDanmakuFactorPolicy.storedValues
        ),
        // 行数默认值与 DanmakuManager.init() 里读设置的默认值（15）保持一致：
        // 26.11.08 前这里是 10、引擎是 15，且引擎还会按设备档位再压到 6/10/15，
        // 用户看到的值与实际生效值可以对不上。档位封顶已撤掉，两处统一为 15。
        SettingSection("input_int", context.getString(R.string.setting_player_danmaku_maxline),
            SettingsKeys.PLAYER_DANMAKU_MAXLINE, "", "15"),
        // 短视频弹幕单独配置（26.11.14）：短视频页默认不再沿用上面的「行数 / 允许重叠」。
        // 手表屏只有 400~466px、短视频弹幕又特别密，默认档给 6 行且不重叠；关掉开关就
        // 完全回到长视频那一套。取值与钳制在 player/ShortVideoDanmakuPolicy，这里只落三项存档。
        // **这不是按性能偷偷压行数**——值是用户自己填的，长视频那两项不受影响。
        SettingSection("switch",
            context.getString(R.string.setting_player_danmaku_shortvideo_separate),
            SettingsKeys.SHORTVIDEO_DANMAKU_SEPARATE,
            context.getString(R.string.desc_player_danmaku_shortvideo_separate), "true"),
        SettingSection("input_int",
            context.getString(R.string.setting_player_danmaku_shortvideo_maxline),
            SettingsKeys.SHORTVIDEO_DANMAKU_MAXLINE,
            context.getString(R.string.desc_player_danmaku_shortvideo_items),
            ShortVideoDanmakuPolicy.DEFAULT_MAX_LINES.toString()),
        SettingSection("switch",
            context.getString(R.string.setting_player_danmaku_shortvideo_allow_overlap),
            SettingsKeys.SHORTVIDEO_DANMAKU_ALLOW_OVERLAP,
            "", ShortVideoDanmakuPolicy.DEFAULT_ALLOW_OVERLAP.toString()),
        SettingSection("input_float", context.getString(R.string.setting_player_danmaku_size),
            SettingsKeys.PLAYER_DANMAKU_SIZE, "", "0.7"),
        SettingSection("input_float", context.getString(R.string.setting_player_danmaku_transparency),
            SettingsKeys.PLAYER_DANMAKU_TRANSPARENCY, "", "0.5"),
        // 文案 26.11.08 由「弹幕速度」改成「弹幕停留时长」：这个值直接喂给 DFM 的 Duration 倍率，
        // 越大停留越久（Duration.java: value = initial * factor），叫「速度」会让人越调越反。
        SettingSection("input_float", context.getString(R.string.setting_player_danmaku_speed),
            SettingsKeys.PLAYER_DANMAKU_SPEED, context.getString(R.string.desc_player_danmaku_speed), "1.0"),
        listChoose(
            context.getString(R.string.setting_player_danmaku_fps),
            SettingsKeys.PLAYER_DANMAKU_FPS,
            context.getString(R.string.desc_player_danmaku_fps),
            DanmakuRenderPolicy.MODE_AUTO,
            DanmakuRenderPolicy.displayNameRes.map { context.getString(it) },
            DanmakuRenderPolicy.storedValues
        ),
        // 弹幕磁盘缓存上限（批次 2）：按 cid+360s 分段缓存弹幕，回看/重进视频不再重复请求。
        // LRU 淘汰与原子写在 util/DanmakuDiskCache；这里只落档位（存字符串 MB 数，与
        // LiveDanmakuFactorPolicy 等 list_choose 项同一套落盘格式）。
        listChoose(
            context.getString(R.string.danmaku_cache_limit_name),
            DanmakuDiskCache.KEY_MAX_MB,
            context.getString(R.string.danmaku_cache_limit_desc),
            DanmakuDiskCache.DEFAULT_MAX_MB.toString(),
            DanmakuDiskCache.displayNameRes.map { context.getString(it) },
            DanmakuDiskCache.storedValues
        )
    ) + OptionalFeatures.danmakuExtraSettingsRows(context)

    private fun subtitle(context: Context) = listOf(
        SettingSection("switch", context.getString(R.string.setting_player_subtitle_autoshow),
            SettingsKeys.PLAYER_SUBTITLE_AUTOSHOW,
            context.getString(R.string.desc_subtitle_autoshow), "true"),
        SettingSection("switch", context.getString(R.string.setting_player_subtitle_ai_allowed),
            SettingsKeys.PLAYER_SUBTITLE_AI_ALLOWED,
            context.getString(R.string.desc_subtitle_ai_allowed), "false"),
        SettingSection("input_float", context.getString(R.string.setting_player_subtitle_delta),
            SettingsKeys.PLAYER_SUBTITLE_DELTA, context.getString(R.string.desc_setting_player_subtitle_delta), "0.3"),
        SettingSection("input_int", context.getString(R.string.setting_player_subtitle_size),
            SettingsKeys.PLAYER_SUBTITLE_SIZE, context.getString(R.string.desc_player_subtitle_size),
            SettingsKeys.PLAYER_SUBTITLE_SIZE_DEFAULT.toString())
    )

    /**
     * 界面按钮组。
     *
     * 26.11.06 起原来的 5 个「显示××按钮」开关（旋转/弹幕/清晰度/分P/锁定）全部删除：
     * 按钮显不显示改成由「播放界面布局」决定——放没放进槽位就是开关本身。
     * 旧键 [SettingsKeys.PLAYER_UI_SHOW_ROTATE_BTN] 等保留在存档里（不迁移、不读取），
     * 免得用户升级回来看到旧值被清空而疑惑。
     */
    private fun audioListen(context: Context, includeCacheUsage: Boolean): List<SettingSection> {
        val currentSize = if (includeCacheUsage)
            AudioPrefetchCachePolicy.formatSizeMb(AudioPrefetchManager.totalCacheBytes(context)) else null
        return listOf(
            SettingSection(
                "switch",
                context.getString(R.string.setting_audio_prefetch_enable),
                SettingsKeys.AUDIO_PREFETCH_ENABLE,
                context.getString(R.string.desc_audio_prefetch_enable),
                "true"
            ),
            listChoose(
                context.getString(R.string.setting_audio_prefetch_max_mb),
                SettingsKeys.AUDIO_PREFETCH_MAX_MB,
                context.getString(R.string.desc_audio_prefetch_max_mb),
                AudioPrefetchCachePolicy.DEFAULT_MAX_MB.toString(),
                AudioPrefetchCachePolicy.LIMIT_OPTIONS_MB.map { "${it} MB" },
                AudioPrefetchCachePolicy.LIMIT_OPTIONS_MB.map { it.toString() }
            ),
            SettingSection(
                "nav",
                context.getString(R.string.setting_audio_prefetch_clear),
                "audio_prefetch_clear_btn",
                currentSize?.let { context.getString(R.string.desc_audio_prefetch_clear, it) }.orEmpty(),
                "",
                SettingsAdapter.NavExtra(R.drawable.icon_menu, {
                    val freed = AudioPrefetchManager.clearAllCache(context)
                    MsgUtil.showMsg(
                        context.getString(
                            R.string.msg_audio_prefetch_cleared,
                            AudioPrefetchCachePolicy.formatSizeMb(freed)
                        )
                    )
                })
            ),
            SettingSection(
                "switch",
                context.getString(R.string.setting_audio_resume_enable),
                SettingsKeys.AUDIO_RESUME_ENABLE,
                context.getString(R.string.desc_audio_resume_enable),
                "true"
            ),
            SettingSection(
                "switch",
                context.getString(R.string.setting_audio_notification),
                SettingsKeys.AUDIO_NOTIFICATION,
                context.getString(R.string.desc_audio_notification),
                "true"
            ),
            SettingSection(
                "switch",
                context.getString(R.string.setting_audio_crown_volume),
                SettingsKeys.AUDIO_CROWN_VOLUME,
                context.getString(R.string.desc_audio_crown_volume),
                "true"
            ),
            SettingSection(
                "switch",
                context.getString(R.string.setting_audio_system_volume),
                SettingsKeys.AUDIO_SYSTEM_VOLUME,
                context.getString(R.string.desc_audio_system_volume),
                "false"
            )
        ) + OptionalFeatures.audioLyricSettingsSections(context)
    }

    /**
     * DASH 双流组（26.12.16 用户要求：把 DASH 的调整参数放进设置页）。
     *
     * 存档键与默认值都在 [DashSettings] 里，这里只负责摆行；播放器每次取流 / 代理起播都重读存档，
     * 改完即生效（无需重进播放页）。
     */
    private fun dash(context: Context): List<SettingSection> {
        val cloud = DashSettings.currentConfig()
        val cloudNote = OptionalFeatures.optionalDashCloudNote(context, cloud.forceDisable)
        val header = if (cloudNote.isNullOrEmpty()) {
            emptyList()
        } else {
            listOf(SettingSection("note", "", "", cloudNote, ""))
        }
        return header + listOf(
            dashSwitch(
                context.getString(R.string.setting_player_dash_enable), DashSettings.KEY_ENABLED,
                context.getString(R.string.reorganize_player_dash_desc), "true", {
                    // 开关表示用户选择，临时强制停用单独说明，解除限制后仍沿用原偏好。
                    SharedPreferencesUtil.getBoolean(DashSettings.KEY_ENABLED, cloud.defaults.enabled)
                }),
            SettingSection(
                "list_choose",
                context.getString(R.string.setting_player_dash_threshold),
                DashSettings.KEY_THRESHOLD_QN,
                context.getString(R.string.desc_player_dash_threshold),
                DashRoutingPolicy.DASH_MIN_QN.toString(),
                SettingsAdapter.ListChooseHolder.ListChooseExtra(
                    listOf("1080P", "1080P60", "4K"),
                    listOf("80", "116", "120"),
                    readValue = { DashSettings.thresholdQn().toString() },
                    saveValue = { value ->
                        val qn = value.trim().toIntOrNull()
                        if (qn != null) SharedPreferencesUtil.putInt(DashSettings.KEY_THRESHOLD_QN, qn)
                    }
                )
            ),
            dashSwitch(
                context.getString(R.string.setting_player_dash_prefer_hevc), DashSettings.KEY_PREFER_HEVC,
                context.getString(R.string.desc_player_dash_prefer_hevc), "false", { DashSettings.preferHevc() }),
            dashSwitch(
                context.getString(R.string.setting_player_dash_cdn_race), DashSettings.KEY_CDN_RACE,
                context.getString(R.string.desc_player_dash_cdn_race), "true", { DashSettings.cdnRace() }),
            dashInput(
                context.getString(R.string.setting_player_dash_switch_kbps), DashSettings.KEY_SWITCH_KBPS,
                context.getString(R.string.desc_player_dash_switch_kbps), "200", { DashSettings.switchKbps() }),
            dashInput(
                context.getString(R.string.setting_player_dash_blacklist_sec), DashSettings.KEY_BLACKLIST_SEC,
                context.getString(R.string.desc_player_dash_blacklist_sec), "300", { DashSettings.blacklistSeconds() }),
            dashSwitch(
                context.getString(R.string.setting_player_dash_preload), DashSettings.KEY_PRELOAD,
                context.getString(R.string.desc_player_dash_preload), "true", { DashSettings.preloadEnabled() }),
            dashInput(
                context.getString(R.string.setting_player_dash_preload_delay), DashSettings.KEY_PRELOAD_DELAY_MS,
                context.getString(R.string.desc_player_dash_preload_delay), "300", { DashSettings.preloadDelayMs() }),
            dashInput(
                context.getString(R.string.setting_player_dash_preload_chunk), DashSettings.KEY_PRELOAD_CHUNK_KB,
                context.getString(R.string.desc_player_dash_preload_chunk), "256",
                { DashSettings.preloadChunkBytes() / 1024 })
        )
    }

    /** DASH 开关行：回显走 [read]（合并云端默认与熔断后的生效值）；用户一拨就写本机值，从此本机优先。 */
    private fun dashSwitch(
        name: String, key: String, desc: String, default: String, read: () -> Boolean
    ) = SettingSection(
        "switch", name, key, desc, default,
        SettingsAdapter.SwitchExtra(readValue = read)
    )

    /** DASH 整数输入行：回显走 [read]；用户输入合法整数才写本机值，空串 / 非法输入不落盘。 */
    private fun dashInput(
        name: String, key: String, desc: String, default: String, read: () -> Int
    ) = SettingSection(
        "input_int", name, key, desc, default,
        SettingsAdapter.InputExtra(
            save = { text -> text.trim().toIntOrNull()?.let { SharedPreferencesUtil.putInt(key, it) } },
            readInt = read
        )
    )

    private fun toolbar(context: Context) = listOf(
        SettingSection("input_float", context.getString(R.string.setting_player_interaction_choice_size),
            SettingsKeys.PLAYER_INTERACTION_CHOICE_SIZE, "",
            SettingsKeys.PLAYER_INTERACTION_CHOICE_SIZE_DEFAULT.toString())
    )
}
