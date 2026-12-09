package com.RobinNotBad.BiliClient.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SponsorBlockRouter] 的纯 JVM 单测：只喂假时钟与固定随机数，不发任何请求。
 *
 * 钉住四件事——多台都挂时功能不能停摆、退避要逐级拉长、恢复要连续两次成功才算数、
 * 状态能跨进程存下来（否则每次冷启动都先撞一次死节点）。
 */
class SponsorBlockRouterTest {

    /** 假时钟；[SponsorBlockRouter] 全靠它判"退避到期没"。 */
    private var clock = 1_000_000L

    /** random 固定 0.5 → jitter = 0.9 + 0.5 * 0.2 = 1.0，退避时长正好是指数档位本身。 */
    private val router = SponsorBlockRouter(now = { clock }, random = { 0.5 })

    private val a = "https://a.example"
    private val b = "https://b.example"
    private val c = "https://c.example"
    private val all = listOf(a, b, c)

    // ---------- 候选顺序 ----------

    @Test
    fun `初始状态按清单顺序试满三台`() {
        assertEquals(all, router.candidates(all))
        assertEquals(all.take(2), router.candidates(all, limit = 2))
        assertTrue(router.candidates(emptyList()).isEmpty())
        assertTrue(router.candidates(all, limit = 0).isEmpty())
    }

    @Test
    fun `失败的节点进退避并让出首选`() {
        router.recordFailure(a, all)

        assertTrue(router.isOpen(a))
        assertFalse(router.isHealthy(a))
        assertEquals(
            "退避第一档是 15 分钟（jitter 固定成 1.0）",
            SponsorBlockRouter.BACKOFF_MS[0],
            router.healthOf(a)!!.openUntil - clock
        )
        assertEquals(listOf(b, c), router.candidates(all, limit = 3))
    }

    @Test
    fun `退避到期后回到候选并优先做恢复探测`() {
        router.recordSuccess(b)
        assertEquals(b, router.activeAddress)
        router.recordFailure(a, all)

        clock = router.healthOf(a)!!.openUntil
        assertFalse("到期就不该再被排除", router.isOpen(a))
        assertTrue(router.isHealthy(a))

        val order = router.candidates(all, limit = 3)
        assertEquals("首选还是上次成功那台", b, order[0])
        assertEquals("恢复期的节点排在前面先探一次", a, order[1])
    }

    // ---------- 退避档位 ----------

    @Test
    fun `连续失败逐级拉长退避直到 24 小时封顶`() {
        router.recordFailure(a, all)
        assertEquals(1, router.healthOf(a)!!.backoffLevel)
        assertEquals(SponsorBlockRouter.BACKOFF_MS[0], router.healthOf(a)!!.openUntil - clock)

        clock = router.healthOf(a)!!.openUntil
        router.recordFailure(a, all)
        assertEquals(2, router.healthOf(a)!!.backoffLevel)
        assertEquals(SponsorBlockRouter.BACKOFF_MS[1], router.healthOf(a)!!.openUntil - clock)

        clock = router.healthOf(a)!!.openUntil
        router.recordFailure(a, all)
        assertEquals(3, router.healthOf(a)!!.backoffLevel)
        assertEquals(SponsorBlockRouter.BACKOFF_MS[2], router.healthOf(a)!!.openUntil - clock)

        clock = router.healthOf(a)!!.openUntil
        router.recordFailure(a, all)
        assertEquals("到顶了就不再涨", 3, router.healthOf(a)!!.backoffLevel)
        assertEquals(SponsorBlockRouter.BACKOFF_MS[3], router.healthOf(a)!!.openUntil - clock)
    }

    @Test
    fun `退避窗口内重复失败不再叠加`() {
        router.recordFailure(a, all)
        val firstOpenUntil = router.healthOf(a)!!.openUntil
        clock += 60_000L
        router.recordFailure(a, all)
        assertEquals("窗口没到期就只记一次，别把节点越推越远", firstOpenUntil, router.healthOf(a)!!.openUntil)
        assertEquals(1, router.healthOf(a)!!.backoffLevel)
    }

    // ---------- 恢复 ----------

    @Test
    fun `连续两次成功才算真正恢复`() {
        router.recordFailure(a, all)
        clock = router.healthOf(a)!!.openUntil

        router.recordSuccess(a)
        assertNotNull("成功一次只是恢复进度，还不能清掉退避记录", router.healthOf(a))
        assertEquals(1, router.healthOf(a)!!.recoverySuccesses)
        assertEquals("一次成功不该直接把它扶成首选", "", router.activeAddress)

        router.recordSuccess(a)
        assertNull("两次成功后记录清空", router.healthOf(a))
        assertEquals(a, router.activeAddress)
    }

    @Test
    fun `再次失败会把恢复进度清零`() {
        router.recordFailure(a, all)
        clock = router.healthOf(a)!!.openUntil
        router.recordSuccess(a)
        assertEquals(1, router.healthOf(a)!!.recoverySuccesses)

        val probeAt = clock + SponsorBlockRouter.RECOVERY_PROBE_INTERVAL_MS
        clock = probeAt
        router.recordFailure(a, all)
        assertEquals("恢复途中又挂了，进度清零重新计时", 0, router.healthOf(a)!!.recoverySuccesses)
        assertEquals(2, router.healthOf(a)!!.backoffLevel)
    }

    // ---------- 全挂 ----------

    @Test
    fun `全都退避时仍会轮转出候选而不是停摆`() {
        all.forEach { router.recordFailure(it, all) }

        val order = router.candidates(all, limit = 3)
        assertEquals(3, order.size)
        assertEquals(all.toSet(), order.toSet())
        // 从"上次试过的那台"之后开始轮转：上次是 c，所以从 a 开始
        assertEquals(a, order[0])
    }

    // ---------- 状态持久化 ----------

    @Test
    fun `状态能跨进程存回来`() {
        router.recordSuccess(b)
        router.recordFailure(a, all)
        val state = router.exportState()

        val restored = SponsorBlockRouter(now = { clock }, random = { 0.5 })
        restored.importState(state)

        assertEquals(b, restored.activeAddress)
        assertTrue(restored.isOpen(a))
        assertEquals(router.healthOf(a)!!.openUntil, restored.healthOf(a)!!.openUntil)
        assertEquals("冷启动第一个试的仍应是不在退避里的那台", b, restored.candidates(all)[0])
    }

    @Test
    fun `坏状态一律当没有状态`() {
        val bad = listOf(null, "", "   ", "not json", "{}}", "{\"health\":\"oops\"}", "{\"health\":{\"x\":5}}")
        for (state in bad) {
            val fresh = SponsorBlockRouter(now = { clock }, random = { 0.5 })
            fresh.importState(state)
            assertEquals("坏状态不能影响正常取源: " + state, all, fresh.candidates(all))
            assertEquals("", fresh.activeAddress)
        }
    }
}
