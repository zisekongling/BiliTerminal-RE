package com.RobinNotBad.BiliClient.activity.settings.login

/**
 * 登录页点「但是我拒绝」时该往哪走的纯判据。
 *
 * 反馈 #519：「退出登录后，在二维码那个页面点『但是我拒绝』会直接返回手机桌面，而不是回到软件内的推荐页面。」
 *
 * 真正会退回桌面的只有一种来路：**登录页是栈里唯一一层**（「我的 → 退出登录」时
 * [com.RobinNotBad.BiliClient.activity.user.MySpaceActivity] 的 handleLogout() 先 jumpToLogin() 再 finish() 自己，
 * 而菜单切「我的」时 MenuActivity 已经把下层收掉了）。这种来路只 finish() 就等于退出应用，
 * 必须清掉任务栈再进闪屏页，由闪屏页按用户设置的启动页分发（默认推荐页）。
 *
 * 其余来路登录页下面都还有页面——菜单「登录」入口（只 finish 菜单页自己）、账号切换的
 * 「添加新账号 / 导入账号数据」、设置页、番剧页 openLogin()——点拒绝回到下层页面本来就在软件内，
 * 不该被清栈重跑闪屏（闪屏会重放动画、重跑 Cookie/Token 刷新、公告、匿名统计与版本检查）。
 *
 * 这里只放判据，不碰 Intent / Activity，所以「哪条来路起闪屏、哪条只 finish」能在 JVM 单测里钉死。
 */
object LoginRefusePolicy {

    /** 点「但是我拒绝」后的动作。 */
    enum class Action {
        /** 首启向导（from_setup）：只起闪屏页、不带任何 flag，由闪屏页自己接着把向导走完。 */
        START_SPLASH_KEEP_TASK,

        /** 登录页是栈底唯一一层：清掉任务栈再起闪屏页，否则只 finish() 会退回手机桌面。 */
        START_SPLASH_CLEAR_TASK,

        /** 登录页下面还有页面：什么都不起，只 finish() 回到下层页面（旧行为，本来就在软件内）。 */
        FINISH_ONLY
    }

    /**
     * 判据。
     *
     * @param isTaskRoot 登录页所在 Activity 是不是任务栈底（下面没有别的页面）。
     * @param fromSetup 是不是首启向导那条路。
     */
    fun decide(isTaskRoot: Boolean, fromSetup: Boolean): Action = when {
        // 首启向导那条路保持原样：不管栈底不栈底，都只起闪屏页
        fromSetup -> Action.START_SPLASH_KEEP_TASK
        // 只有「我的 → 退出登录」会让登录页成为栈底唯一一层
        isTaskRoot -> Action.START_SPLASH_CLEAR_TASK
        // 其余来路下面还有页面，回下层即可
        else -> Action.FINISH_ONLY
    }
}
