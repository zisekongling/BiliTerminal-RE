package com.RobinNotBad.BiliClient.player

/**
 * 播放器音频焦点的纯判据。
 *
 * 为什么需要音频焦点：手表上不放焦点就会被别的音频应用「踩」——来电、导航播报、系统提示音
 * 都要求播放器主动让路；反过来，主动申请焦点后系统才会把本应用当成「正在出声」的那一个。
 *
 * 这里只放判据，不碰 `AudioManager`（数值常量直接写死在下面，与系统值一一对应），
 * 这样来电/导航这类只能在真机复现的分支也能在 JVM 单测里钉死。
 * 真正的 request/abandon 在 [com.RobinNotBad.BiliClient.activity.player.PlayerActivity]。
 *
 * 与后台播放的关系（重要）：开了「后台/熄屏继续播放」时，`onStop` **不能**放弃焦点——
 * 焦点一放，别的应用就能起播，本应用的播放会退化成「非焦点音频」，真实表现是两个应用
 * 同时出声。判据见 [shouldAbandonOnStop]。
 */
object AudioFocusPolicy {

    /** 与 `AudioManager.AUDIOFOCUS_GAIN` 一致。 */
    const val GAIN = 1

    /** 与 `AudioManager.AUDIOFOCUS_LOSS` 一致。 */
    const val LOSS = -1

    /** 与 `AudioManager.AUDIOFOCUS_LOSS_TRANSIENT` 一致。 */
    const val LOSS_TRANSIENT = -2

    /** 与 `AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` 一致。 */
    const val LOSS_TRANSIENT_CAN_DUCK = -3

    /** 焦点变化后播放器要执行的动作。 */
    enum class Action {
        /** 什么都不做。 */
        NONE,

        /** 暂停播放，且拿回焦点后**不自动续播**（交给用户决定）。 */
        PAUSE,

        /**
         * 暂停播放，但**保留焦点请求**，拿回焦点（`GAIN`）后自动续播。
         *
         * 用于 `LOSS_TRANSIENT`：来电、导航播报、输入法语音识别这类「短暂借用一下」的占用。
         * 这里必须和 [PAUSE] 分开——[PAUSE] 那条路会 `abandonAudioFocus()`，listener 一注销，
         * 对方的 `GAIN` 就再也送不到本应用，「暂停后自动续播」根本无从谈起。
         */
        PAUSE_AND_RESUME_ON_GAIN
    }

    /**
     * 焦点变化 → 播放器动作。
     *
     * - `LOSS`（别的应用长期占用，例如打开音乐 App）：暂停，且不自动续播；
     * - `LOSS_TRANSIENT`（来电、导航播报、输入法语音输入这类短暂占用）：暂停，但保留焦点，
     *   拿回焦点后自动续播。反馈 #411「直播里用语音输入发弹幕，直播就停了」正落在这一支：
     *   旧实现这里也走「暂停 + 放弃焦点」，listener 被注销，语音结束后的 `GAIN` 收不到，
     *   直播就停在暂停态、再也不会自己回来；
     * - `LOSS_TRANSIENT_CAN_DUCK`：**不 duck**。本项目的音量是 ijk 软件增益，
     *   临时压低再恢复需要另存一份用户增益、并在 GAIN 时还原，容易和用户手调增益打架；
     *   手表上提示音很短，保持原音量播完更稳。
     */
    @JvmStatic
    fun actionFor(change: Int): Action = when (change) {
        LOSS -> Action.PAUSE
        LOSS_TRANSIENT -> Action.PAUSE_AND_RESUME_ON_GAIN
        else -> Action.NONE
    }

    /** 是否应当因焦点变化暂停（两种暂停都算）。 */
    @JvmStatic
    fun shouldPause(change: Int): Boolean = actionFor(change) != Action.NONE

    /** 这次暂停是否属于「短暂让路」——拿回焦点后要自动续播。 */
    @JvmStatic
    fun shouldResumeOnGain(change: Int): Boolean =
        actionFor(change) == Action.PAUSE_AND_RESUME_ON_GAIN

    /**
     * `onStop` 时是否要放弃焦点。
     *
     * 只有「开了后台播放 + 确实在播 + 不是正在退出」这一种情况要保留焦点，
     * 其余（未开后台播放 / 已暂停 / 正在 finish）都应放弃，别占着焦点不让别人播。
     */
    @JvmStatic
    fun shouldAbandonOnStop(
        backgroundPlaybackEnabled: Boolean,
        isPlaying: Boolean,
        isFinishing: Boolean
    ): Boolean = !(backgroundPlaybackEnabled && isPlaying && !isFinishing)

    /**
     * 耳机拔出 / 蓝牙音频断开（`ACTION_AUDIO_BECOMING_NOISY`）时是否应当立刻暂停。
     *
     * 听歌模式下耳机断开必须立刻暂停防止公共场合突然外放；未在播放或已暂停时无需重复操作。
     */
    @JvmStatic
    fun shouldPauseOnNoisy(isPlaying: Boolean): Boolean = isPlaying

    /**
     * 回前台自动续播前的音频焦点探测结论（反馈 #524）。
     *
     * `onPause` 走的是「放弃焦点」的路，listener 早被注销，退后台期间别的应用抢焦点时本应用
     * 收不到任何回调；所以「此刻能不能出声」只能在回前台、真正续播之前实测一次：
     * - [otherAudioActive] 别的应用正在出声（`AudioManager.isMusicActive`；此刻本应用是暂停态，
     *   有声音就不是自己的）→ 不续播，也不去申请焦点；
     * - [focusGranted] 这次焦点申请被拒（通话中、别的应用长期占用）→ 不续播，保持暂停。
     *
     * 两者都通过才自动续播，避免回前台就抢焦点 / 通话中出声。
     */
    @JvmStatic
    fun shouldAutoResumeAfterFocusProbe(otherAudioActive: Boolean, focusGranted: Boolean): Boolean =
        !otherAudioActive && focusGranted
}
