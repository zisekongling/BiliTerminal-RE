package com.RobinNotBad.BiliClient.util

/**
 * 主页面返回退出行为决策（反馈 #502，纯逻辑、可做 JVM 单测）。
 *
 * 覆盖两项开关的组合与边界：
 * - [SettingsKeys.BACK_DISABLE]：最高优先级，开着时忽略返回；
 * - [SettingsKeys.BACK_DOUBLE_EXIT]：2 秒内连按两次才真正离开；
 * - [SettingsKeys.EXIT_TO_BACKGROUND]：离开时调用 `moveTaskToBack(true)` 退后台保留状态，而不是销毁页面。
 *
 * 仅在当前页面是任务栈根页面（`isTaskRoot == true`）时生效；如果前面还压着别的页面
 * （例如从详情页/菜单深层跳转而来），仍按正常出栈返回，不拦截也不把整个应用退到后台。
 */
object BackExitPolicy {

    /** 两次返回键之间的有效确认窗口（毫秒）。 */
    const val DOUBLE_EXIT_WINDOW_MS: Long = 2000L

    /** 表示尚未记录过上一次按返回的时间戳。 */
    const val NONE_PRESS_TIME: Long = -1L

    /** 系统桌面启动 Intent 的 action 字面量，避免在纯 JVM 单测里依赖 android.content.Intent。 */
    const val ACTION_MAIN: String = "android.intent.action.MAIN"

    enum class Action {
        /** 「禁用返回键」已启用，直接吞掉返回事件。 */
        IGNORE,
        /** 按默认流程返回/出栈（调用 `super.onBackPressed()`）。 */
        SUPER_BACK,
        /** 首次按返回提示再按一次，并记录当前时间戳。 */
        PROMPT_DOUBLE_EXIT,
        /** 将整个任务栈移入后台，保留主页面与列表状态。 */
        MOVE_TO_BACK,
    }

    data class Decision(
        val action: Action,
        val nextLastPressMs: Long,
    )

    /**
     * 计算主页面收到一次返回事件后的动作与下一次时间戳状态。
     */
    @JvmStatic
    fun decide(
        backDisabled: Boolean,
        isTaskRoot: Boolean,
        doubleExitEnabled: Boolean,
        exitToBackgroundEnabled: Boolean,
        nowMs: Long,
        lastPressMs: Long,
    ): Decision {
        if (backDisabled) {
            return Decision(Action.IGNORE, lastPressMs)
        }
        if (!isTaskRoot) {
            return Decision(Action.SUPER_BACK, lastPressMs)
        }
        if (doubleExitEnabled) {
            val withinWindow = lastPressMs != NONE_PRESS_TIME &&
                nowMs >= lastPressMs &&
                (nowMs - lastPressMs) <= DOUBLE_EXIT_WINDOW_MS
            if (!withinWindow) {
                return Decision(Action.PROMPT_DOUBLE_EXIT, nowMs)
            }
            val exitAction = if (exitToBackgroundEnabled) Action.MOVE_TO_BACK else Action.SUPER_BACK
            return Decision(exitAction, NONE_PRESS_TIME)
        }
        val exitAction = if (exitToBackgroundEnabled) Action.MOVE_TO_BACK else Action.SUPER_BACK
        return Decision(exitAction, NONE_PRESS_TIME)
    }

    /**
     * 判断启动页是否为「任务栈已在后台存活时桌面重复拉起的入口页」。
     *
     * 开启「退出到后台不关闭」后，部分手表桌面再次点击图标会重新创建一个 [SplashActivity]
     * 叠在已有任务栈顶部。若直接 finish 它，就能原封不动恢复后台保留的页面。
     */
    @JvmStatic
    fun shouldFinishDuplicateLauncher(
        isTaskRoot: Boolean,
        action: String?,
        isLauncherCategory: Boolean,
    ): Boolean = !isTaskRoot && action == ACTION_MAIN && isLauncherCategory
}
