package com.RobinNotBad.BiliClient.activity.settings.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 「但是我拒绝」分流判据的单测。
 *
 * 这里钉的是**行为**：哪条来路会起闪屏页（清栈）、哪条只 finish() 回到下层页、首启向导那条路是不是原样。
 * 不去断言 Intent 的 flag 常量本身——flag 怎么拼是调用点的事，判据只管「该不该起、该不该清栈」。
 *
 * 「哪条来路会让登录页成为栈底」是源码事实，不是这里能验的：
 * 只有「我的 → 退出登录」（MySpaceActivity 先 jumpToLogin() 再 finish() 自己，而菜单切「我的」时
 * MenuActivity 已经把下层收掉）会让登录页成为栈里唯一一层；菜单「登录」入口、账号切换、设置页、
 * 番剧页 openLogin 下面都还有页面。真机上到底落在哪一页见 docs/review/l2-pending.md 的 #519 一节。
 */
class LoginRefusePolicyTest {

    /** 一条来路：登录页是不是栈底、是不是首启向导、点拒绝后应该发生什么。 */
    private data class Route(
        val name: String,
        val isTaskRoot: Boolean,
        val fromSetup: Boolean,
        val expected: LoginRefusePolicy.Action
    )

    private val routes = listOf(
        Route("我的 → 退出登录（登录页是栈底唯一一层）", isTaskRoot = true, fromSetup = false, LoginRefusePolicy.Action.START_SPLASH_CLEAR_TASK),
        Route("菜单「登录」入口（下面还有页面）", isTaskRoot = false, fromSetup = false, LoginRefusePolicy.Action.FINISH_ONLY),
        Route("账号切换 → 添加新账号 / 导入账号数据（下面还有页面）", isTaskRoot = false, fromSetup = false, LoginRefusePolicy.Action.FINISH_ONLY),
        Route("设置页（未登录）登录（下面还有页面）", isTaskRoot = false, fromSetup = false, LoginRefusePolicy.Action.FINISH_ONLY),
        Route("番剧页 openLogin（下面还有页面）", isTaskRoot = false, fromSetup = false, LoginRefusePolicy.Action.FINISH_ONLY),
        Route("首启向导（栈底）", isTaskRoot = true, fromSetup = true, LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK),
        Route("首启向导（非栈底）", isTaskRoot = false, fromSetup = true, LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK)
    )

    @Test
    fun `每条来路的动作都与预期一致`() {
        for (route in routes) {
            assertEquals(
                route.name,
                route.expected,
                LoginRefusePolicy.decide(route.isTaskRoot, route.fromSetup)
            )
        }
    }

    @Test
    fun `退出登录后登录页是栈底时必须清栈回启动页`() {
        // 反馈 #519：这一条只 finish() 就退回手机桌面了
        val action = LoginRefusePolicy.decide(isTaskRoot = true, fromSetup = false)
        assertEquals(LoginRefusePolicy.Action.START_SPLASH_CLEAR_TASK, action)
        assertNotEquals(LoginRefusePolicy.Action.FINISH_ONLY, action)
    }

    @Test
    fun `下面还有页面时只回下层页不起闪屏`() {
        // 菜单「登录」入口 / 账号切换 / 设置页 / 番剧页 openLogin：旧行为本来就在软件内，不该被清栈重跑闪屏
        val action = LoginRefusePolicy.decide(isTaskRoot = false, fromSetup = false)
        assertEquals(LoginRefusePolicy.Action.FINISH_ONLY, action)
        assertNotEquals(LoginRefusePolicy.Action.START_SPLASH_CLEAR_TASK, action)
        assertNotEquals(LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK, action)
    }

    @Test
    fun `首启向导那条路不管栈底不栈底都只起闪屏不清栈`() {
        // from_setup 分支逐字不变：闪屏页自己会接着把向导走完
        assertEquals(
            LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK,
            LoginRefusePolicy.decide(isTaskRoot = true, fromSetup = true)
        )
        assertEquals(
            LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK,
            LoginRefusePolicy.decide(isTaskRoot = false, fromSetup = true)
        )
    }

    @Test
    fun `首启向导优先于栈底判断`() {
        // 即便登录页恰好是栈底，向导这条路也不清栈
        assertNotEquals(
            LoginRefusePolicy.Action.START_SPLASH_CLEAR_TASK,
            LoginRefusePolicy.decide(isTaskRoot = true, fromSetup = true)
        )
    }

    @Test
    fun `四种组合一一对应没有遗漏`() {
        assertEquals(LoginRefusePolicy.Action.START_SPLASH_CLEAR_TASK, LoginRefusePolicy.decide(true, false))
        assertEquals(LoginRefusePolicy.Action.FINISH_ONLY, LoginRefusePolicy.decide(false, false))
        assertEquals(LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK, LoginRefusePolicy.decide(true, true))
        assertEquals(LoginRefusePolicy.Action.START_SPLASH_KEEP_TASK, LoginRefusePolicy.decide(false, true))
    }
}
