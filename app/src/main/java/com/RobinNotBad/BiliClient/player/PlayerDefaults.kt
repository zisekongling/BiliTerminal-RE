package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.UiText

import com.RobinNotBad.BiliClient.util.SettingsKeys

/**
 * 「播放默认值」的纯解析逻辑（无 Android 依赖，可直接 JVM 单测）。
 *
 * 每个三态项在设置里存两处：
 * - **模式**：`SettingsKeys.PLAYER_DEFAULT_MODE_ON / _OFF / _LAST`；
 * - **上次实际值**：对应的 `PLAYER_LAST_*`（播放中用户切换时写入，跨重启保存）。
 *
 * 播放开始时由 [resolveTriState] 等函数算出本次真正要用的值。
 */
object PlayerDefaults {

    /**
     * 字幕候选项。
     *
     * 刻意不直接用 `model/SubtitleLink`（它实现了 `Parcelable`，会把 Android 依赖带进来），
     * 由调用方做一次映射，纯逻辑这层才能跑 JVM 单测。
     */
    data class SubtitleCandidate(val lang: String?, val isAI: Boolean)

    /** 开播时对字幕该做什么（「播放默认值 → 字幕」三档解析结果）。 */
    enum class SubtitleStartAction {
        /** 不加载字幕、不弹框，并把按钮状态摆成「已关闭」。 */
        OFF,

        /** 自动选中文字幕（优先人工，其次 AI），不弹框。 */
        CHINESE,

        /** 弹出字幕选择框。 */
        PICK,

        /** 什么都不做（「自行选择」但用户关了「自动弹出字幕选择」）。 */
        NONE
    }

    /**
     * 解析「播放默认值 → 字幕」：交给播放器启动流程决定开播时怎么处理字幕。
     *
     * 未知模式值按「自行选择」处理，与改造前的兜底一致；[autoshow] 只在「自行选择」档位起作用。
     */
    fun subtitleStartAction(mode: String?, autoshow: Boolean): SubtitleStartAction = when (mode) {
        SettingsKeys.PLAYER_DEFAULT_SUBTITLE_OFF -> SubtitleStartAction.OFF
        SettingsKeys.PLAYER_DEFAULT_SUBTITLE_ZH -> SubtitleStartAction.CHINESE
        else -> if (autoshow) SubtitleStartAction.PICK else SubtitleStartAction.NONE
    }

    /**
     * 三态解析：把「模式 + 上次值」解析成本次播放实际要用的布尔值。
     *
     * [lastUsed] 由调用方用 `getBoolean(PLAYER_LAST_*, 该功能的原默认值)` 读出，
     * 于是「选了沿用上次但还没有历史」会自然回落到各功能的原默认值（行为与改造前一致）。
     * 未知模式值也按「沿用上次」处理，避免脏数据把功能锁死成开或关。
     */
    fun resolveTriState(mode: String, lastUsed: Boolean): Boolean = when (mode) {
        SettingsKeys.PLAYER_DEFAULT_MODE_ON -> true
        SettingsKeys.PLAYER_DEFAULT_MODE_OFF -> false
        else -> lastUsed
    }

    /**
     * 起播算不算「列表场景」（反馈 #417）：只有收藏夹虚拟合集与缓存文件夹虚拟合集算，
     * 它们的循环 / 连播各记一份「上次值」，与单视频播放分开。
     *
     * - virtualCollection：Intent 里的 virtual_collection 标记（收藏夹入口置 true）；
     * - hasLocalPlaylist：Intent 里带进了缓存文件夹的条目表（LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST）。
     *
     * UP 主投稿与多 P 分集不算：那是同一条视频的不同分P，不是一堆视频连着放。
     */
    fun isListScene(virtualCollection: Boolean, hasLocalPlaylist: Boolean): Boolean =
        virtualCollection || hasLocalPlaylist

    /**
     * 列表场景下「沿用上次」该用哪份值：listLastUsed 为 null 表示列表记录位还没写过，
     * 此时回落到全局那份 —— 保证还没在列表里动过循环的用户，行为与改造前一致。
     */
    fun resolveSceneLastUsed(globalLastUsed: Boolean, listLastUsed: Boolean?): Boolean =
        listLastUsed ?: globalLastUsed

    /**
     * 列表场景「用哪个模式」（反馈 #417）：列表那份没设过、或选了「跟随单视频」，就用全局那份。
     *
     * 于是没动过「合集：循环播放 / 自动连播」的用户，合集行为与只有一个全局默认时完全一致；
     * 单视频、UP 投稿、多 P 分集一律只看全局那份（调用方传 null）。
     */
    fun resolveSceneMode(globalMode: String, listMode: String?): String =
        if (listMode.isNullOrEmpty() || listMode == SettingsKeys.PLAYER_DEFAULT_MODE_FOLLOW) globalMode
        else listMode

    /** 播放中切换后该写哪个「上次值」记录位：列表场景写列表键，其余写全局键。 */
    fun lastUsedKey(listScene: Boolean, globalKey: String, listKey: String): String =
        if (listScene) listKey else globalKey

    /**
     * 倍速解析：存的可能是固定值（"0.75"）、「沿用上次」（"last"）或「自定义…」（"custom"）。
     *
     * 反馈 #287 起自定义数值单独存在 [SettingsKeys.PLAYER_DEFAULT_SPEED_CUSTOM] 里（float），
     * 因为设置页的选择项只能显示「列表里有的值」，把 1.37 直接写进选择项会显示成「点击选择」。
     * 自定义值也过一遍 [PlayerSpeedPolicy.clamp]，脏数据（比如手改存档成 99）不会把播放器设炸。
     * 解析不出数字时一律用 [lastUsed]。
     */
    fun resolveSpeed(value: String, lastUsed: Float, custom: Float = PlayerSpeedPolicy.DEFAULT_SPEED): Float =
        when (value) {
            SettingsKeys.PLAYER_DEFAULT_SPEED_CUSTOM_VALUE -> PlayerSpeedPolicy.clamp(custom)
            else -> value.toFloatOrNull() ?: lastUsed
        }

    /**
     * 屏幕方向解析：只有「按视频分辨率」需要宽高，宽 > 高判为横屏。
     *
     * 宽高未知（<= 0，例如还没 prepare）时按竖屏处理；拿到分辨率后（`changeVideoSize()`）
     * 再调用一次即可切过去。
     */
    fun resolveLandscape(mode: String, videoWidth: Int, videoHeight: Int): Boolean = when (mode) {
        SettingsKeys.PLAYER_DEFAULT_ORIENTATION_LANDSCAPE -> true
        SettingsKeys.PLAYER_DEFAULT_ORIENTATION_AUTO ->
            videoWidth > 0 && videoHeight > 0 && videoWidth > videoHeight
        else -> false
    }

    /** 字幕字号允许的最小值（sp），与设置页说明文案保持一致。 */
    const val SUBTITLE_SIZE_MIN = 6

    /** 字幕字号允许的最大值（sp），与设置页说明文案保持一致。 */
    const val SUBTITLE_SIZE_MAX = 40

    /**
     * 把字幕字号钳到 [SUBTITLE_SIZE_MIN]..[SUBTITLE_SIZE_MAX]。
     *
     * 设置页的 `input_int` 只校验「能解析成整数」，0、负数、999 都会原样落盘
     * （旧版本存档也可能被人手动改脏），所以钳制必须放在读取侧：
     * 直接把越界值交给 `setTextSize` 轻则字幕消失，重则布局被撑爆。
     */
    fun clampSubtitleSize(size: Int): Int = size.coerceIn(SUBTITLE_SIZE_MIN, SUBTITLE_SIZE_MAX)

    /**
     * 语言标签是否为中文。
     *
     * B 站字幕列表给的是 `lan_doc`（形如「中文（中国）」「中文（自动生成）」「英语（美国）」），
     * 不是 BCP-47 标签，所以既要认 "中文" 也要认 "zh"（兼容将来换成标准标签）。
     */
    fun isChineseLang(lang: String?): Boolean {
        if (lang.isNullOrBlank()) return false
        return lang.lowercase().contains("zh") || lang.contains(UiText.of("中文"))
    }

    /**
     * 在字幕候选项里挑中文：**优先人工中文，其次 AI 中文**，都没有则返回 -1。
     *
     * 列表末尾的「不显示字幕」项语言不含中文，会被天然跳过。
     */
    fun pickChineseSubtitleIndex(candidates: List<SubtitleCandidate>): Int {
        var aiIndex = -1
        for ((i, c) in candidates.withIndex()) {
            if (!isChineseLang(c.lang)) continue
            if (!c.isAI) return i
            if (aiIndex < 0) aiIndex = i
        }
        return aiIndex
    }
}
