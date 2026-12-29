package com.RobinNotBad.BiliClient.util

/**
 * 主界面和菜单共用的返回策略。子页仍逐级返回。
 *
 * [SettingsKeys.BACK_DISABLE] 优先。默认仅在栈底主页处理退出。
 * 开启 [SettingsKeys.BACK_TO_MENU] 后，双击确认和退后台改在菜单生效，
 * 从主页打开菜单的那次返回不计入双击。
 */
object BackExitPolicy {

    /** 两次返回键之间的有效确认窗口（毫秒）。 */
    const val DOUBLE_EXIT_WINDOW_MS: Long = 2000L

    /** 表示尚未记录过上一次按返回的时间戳。 */
    const val NONE_PRESS_TIME: Long = -1L

    /** 系统桌面启动 Intent 的 action 字面量，避免在纯 JVM 单测里依赖 android.content.Intent。 */
    const val ACTION_MAIN: String = "android.intent.action.MAIN"

    enum class Page { MAIN, CHILD, MENU }

    enum class Action {
        /** 「禁用返回键」已启用，直接吞掉返回事件。 */
        IGNORE,
        /** 按默认流程返回/出栈（调用 `super.onBackPressed()`）。 */
        SUPER_BACK,
        /** 按一级页原有的菜单入口跳转。 */
        OPEN_MENU,
        /** 从菜单退出时一并关闭下层页面。 */
        FINISH_TASK,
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
        backToMenuEnabled: Boolean = false,
        page: Page = if (isTaskRoot) Page.MAIN else Page.CHILD,
    ): Decision {
        if (backDisabled) {
            return Decision(Action.IGNORE, lastPressMs)
        }
        if (backToMenuEnabled && page == Page.MAIN) {
            return Decision(Action.OPEN_MENU, NONE_PRESS_TIME)
        }
        val exitFromMenu = backToMenuEnabled && page == Page.MENU
        if (!exitFromMenu && (page != Page.MAIN || !isTaskRoot)) {
            return Decision(Action.SUPER_BACK, lastPressMs)
        }
        if (doubleExitEnabled) {
            val withinWindow = lastPressMs != NONE_PRESS_TIME &&
                nowMs >= lastPressMs &&
                (nowMs - lastPressMs) <= DOUBLE_EXIT_WINDOW_MS
            if (!withinWindow) {
                return Decision(Action.PROMPT_DOUBLE_EXIT, nowMs)
            }
        }
        val exitAction = when {
            exitToBackgroundEnabled -> Action.MOVE_TO_BACK
            exitFromMenu -> Action.FINISH_TASK
            else -> Action.SUPER_BACK
        }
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
