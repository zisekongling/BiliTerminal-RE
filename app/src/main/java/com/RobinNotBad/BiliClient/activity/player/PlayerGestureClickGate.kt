package com.RobinNotBad.BiliClient.activity.player

/**
 * 播放页 `layout_control` 单次手势的点击抑制门闸（Issue #186）。
 *
 * 缩放/拖动/横滑/竖滑/双击会抑制本轮抬手的「呼唤菜单」点击；
 * 此前该标记只在 `OnClickListener` 里清零，一旦手势以 `ACTION_CANCEL` 结束、
 * 手指滑出 `layout_control` 边界或被前序分支提前 `return true`（如点弹幕空降），
 * `onClick` 不会执行，标记便会跨手势残留并吞掉下一次点击、甚至阻断长按倍速。
 *
 * 调用约定：
 * - 在 `layout_control.setOnTouchListener` 的两条分支开头、收到 `ACTION_DOWN` 时
 *   先调 [onActionDown] 复位（必须早于 `handlePlayerTouchExtras` 与双击检测器，
 *   确保双击第 2 次 `ACTION_DOWN` 先清旧状态、再由 `onDoubleTap` 重新置位）；
 * - 真正进入非单击手势时调 [suppressClick]；
 * - `OnClickListener` 调 [consumeClick]，返回 true 表示吞掉本次点击；
 * - `OnLongClickListener` 调 [shouldSuppressLongClick]。
 */
internal class PlayerGestureClickGate {
    var clickDisabled: Boolean = false
        private set

    /** 新手势开始（`ACTION_DOWN` 最开头）：清掉上一轮未走 `onClick` 而残留的抑制标记。 */
    fun onActionDown() {
        clickDisabled = false
    }

    /** 当前手势已转为双击 / 缩放 / 拖动 / 横滑 / 竖滑等非单击行为，抑制本轮抬手点击。 */
    fun suppressClick() {
        clickDisabled = true
    }

    /** `onClick` 入口：若当前手势被抑制则消费标记并返回 true，否则返回 false。 */
    fun consumeClick(): Boolean {
        if (!clickDisabled) return false
        clickDisabled = false
        return true
    }

    /** `onLongClick` 守卫：当前手势是否已被抑制为非点击。 */
    fun shouldSuppressLongClick(): Boolean = clickDisabled
}
