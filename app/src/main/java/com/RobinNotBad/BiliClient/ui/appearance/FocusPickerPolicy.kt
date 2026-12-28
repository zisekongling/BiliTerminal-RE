package com.RobinNotBad.BiliClient.ui.appearance

/**
 * 菜单「聚焦」样式（一格一档）的纯计算：下标步进与居中滚动位置。
 *
 * <p>用户拍板（反馈 #651 二轮）：聚焦框一直留在视口中央，表冠每滚一格只切换一个按钮。
 * 页面只负责把当前可见行取出来、把算出的滚动位置交给 `ScrollView`；夹取与取整在这里，
 * 由 [FocusPickerPolicyTest] 钉住。
 */
object FocusPickerPolicy {

    /**
     * 从 [index] 往 [direction]（+1 下一项 / -1 上一项）走一格，夹在 `[0, count)` 内。
     *
     * @param index 当前选中项的下标（越界会被夹回边界）
     * @param count 可见项总数；≤ 0 时返回 -1（没有可选项）
     */
    fun step(index: Int, direction: Int, count: Int): Int {
        if (count <= 0) return -1
        val base = index.coerceIn(0, count - 1)
        return (base + direction.coerceIn(-1, 1)).coerceIn(0, count - 1)
    }

    /**
     * 表冠「一格一档」的最小步进间隔（毫秒）。
     * 部分手表一格物理刻度会连续发出多条 `ACTION_SCROLL`（含小数拆分事件），
     * 不节流会导致焦点一次连跳两格（A→B→C）并连续播两段动画。
     */
    const val ROTARY_STEP_MIN_INTERVAL_MS = 180L

    /** 首次步进、反转方向、时钟回拨或距上次生效达到间隔时允许切换一格。 */
    fun shouldAcceptStep(
        lastStepMs: Long,
        nowMs: Long,
        minIntervalMs: Long = ROTARY_STEP_MIN_INTERVAL_MS,
        lastDirection: Int = 0,
        direction: Int = 0
    ): Boolean {
        val dir = direction.coerceIn(-1, 1)
        val prev = lastDirection.coerceIn(-1, 1)
        if (dir != 0 && prev != 0 && dir != prev) return true
        return lastStepMs < 0L || nowMs < lastStepMs || nowMs - lastStepMs >= minIntervalMs
    }

    /**
     * 让内容坐标为 [rowCenterY] 的那一行落在视口正中所需要的 `scrollY`。
     *
     * <p>屏幕 y = paddingTop + 内容 y − scrollY，令其等于 viewportHeight / 2 即得。
     * 首个可选项算出来是 0（配合页面的对称留白），不会滚成负值。
     */
    fun centeredScrollY(rowCenterY: Int, viewportHeight: Int, paddingTop: Int): Int =
        maxOf(0, paddingTop + rowCenterY - viewportHeight / 2)
}
