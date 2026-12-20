package com.RobinNotBad.BiliClient.activity.player

/** 明确的弹幕开关只在同一互动流程中跨节点使用；不要把一次数量保护/面板遮挡当成用户选择。 */
internal class PlayerDanmakuChoice {
    private var chosen: Boolean? = null
    var panelOpen: Boolean = false

    // 互动元数据异步到达，首次点击时未必已认出互动视频；等 prepare 时再判是否沿用。
    fun choose(visible: Boolean) { chosen = visible }

    fun resetForNewVideo() { chosen = null }

    fun forPrepare(default: Boolean, interactive: Boolean, suppressed: Boolean): Boolean =
        !suppressed && (if (interactive) chosen ?: default else default)

    fun shouldDraw(enabled: Boolean): Boolean = enabled && !panelOpen
}
