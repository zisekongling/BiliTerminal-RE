package com.RobinNotBad.BiliClient.ui.appearance.theme

/** 四个独立的声明式画面。锁定画面只作展示，真正的触摸遮罩和解锁入口始终属于终端。 */
enum class PlayerControlScene(val target: String) {
    NORMAL("player.controls.normal"), MORE("player.controls.more"),
    LOCKED("player.controls.locked"), FULLSCREEN("player.controls.fullscreen");

    companion object {
        const val CAPABILITY = "player.controls_v1"
        const val NODE_LIMIT = 40
        val targets = values().mapTo(linkedSetOf()) { it.target }
        val repeatActions = setOf("@player/seek_back", "@player/seek_forward", "@player/volume_down", "@player/volume_up")
        val extraActions = setOf("@player/fullscreen", "@player/time_display", "@player/subtitles", "@player/rotate")
        fun of(target: String) = values().firstOrNull { it.target == target }
        fun current(locked: Boolean, expanded: Boolean, fullscreen: Boolean) = when {
            locked -> LOCKED
            expanded -> MORE
            fullscreen -> FULLSCREEN
            else -> NORMAL
        }
        fun validTargets(keys: Set<String>) = keys.none { it.startsWith("player.controls.") } ||
            (keys.containsAll(targets) && keys.none { it.startsWith("player.controls.") && it !in targets })
    }
}

/** 单击一次；长按后只由定时脉冲触发；取消或长按后的抬起均不补发。 */
internal class PlayerStepPress {
    private var down = false
    private var repeated = false
    fun down() { down = true; repeated = false }
    fun pulse(): Boolean = down.also { if (it) repeated = true }
    fun up(): Boolean = (down && !repeated).also { cancel() }
    fun cancel() { down = false; repeated = false }
}
