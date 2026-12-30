package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 任务级重连预算的单测（26.12.10）。
 *
 * 锁住用户口径：整条任务最多重连 6 次、断网等待合计最多 60 秒，所有线路 / 引擎档 / 分段 /
 * 音视频流 / 附件共用一份预算；开关关掉、暂停 / 停止 / 写盘失败、服务器明确拒绝的状态码都不重连。
 */
class DownloadReconnectBudgetTest {

    @Test
    fun `默认预算是整条任务 6 次重连与 60 秒等网`() {
        val budget = DownloadReconnectBudget()
        assertEquals(6, budget.maxReconnects)
        assertEquals(60_000L, budget.maxOfflineWaitMs)
        assertEquals(0, budget.usedReconnects)
        assertEquals(60_000L, budget.remainingOfflineWaitMs())
    }

    @Test
    fun `网络失败才重连_暂停与写盘失败不重连`() {
        val budget = DownloadReconnectBudget()
        assertTrue(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 0))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_PAUSED, 0))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_UNKNOWN, 0))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_FILE, 0))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.NORMAL, 0))
        assertEquals(0, budget.usedReconnects)
    }

    @Test
    fun `关掉开关就不再重连`() {
        assertFalse(DownloadReconnectBudget().canReconnect(false, DownloadPathSpec.ERR_NETWORK, 0))
    }

    @Test
    fun `服务器明确拒绝时即使次数没用完也不重连`() {
        val budget = DownloadReconnectBudget()
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 403))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 404))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 416))
    }

    @Test
    fun `整条任务重连次数用尽后不再重连`() {
        val budget = DownloadReconnectBudget()
        for (i in 1..DownloadReconnectBudget.MAX_RECONNECTS) {
            assertTrue(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 0))
            assertEquals(i, budget.consumeReconnect())
        }
        assertEquals(DownloadReconnectBudget.MAX_RECONNECTS, budget.usedReconnects)
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 0))
    }

    @Test
    fun `预算是任务级共享的_多个文件共用一份`() {
        // 一条任务会走过候选线路 × 引擎档 × 分段 × 视频流 / 音频流：谁都不能另开一轮
        val budget = DownloadReconnectBudget()
        repeat(3) { budget.consumeReconnect() } // 视频流
        repeat(3) { budget.consumeReconnect() } // 音频流
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 0))
    }

    @Test
    fun `断网等待按实际时长累计_合计不超过上限`() {
        val budget = DownloadReconnectBudget(maxOfflineWaitMs = 5_000L)
        assertEquals(5_000L, budget.remainingOfflineWaitMs())
        budget.addOfflineWait(2_000L)
        assertEquals(3_000L, budget.remainingOfflineWaitMs())
        budget.addOfflineWait(3_000L)
        assertEquals(0L, budget.remainingOfflineWaitMs())
        // 超额记账不会把剩余时间算成负数
        budget.addOfflineWait(1_000L)
        assertEquals(0L, budget.remainingOfflineWaitMs())
        assertEquals(6_000L, budget.usedOfflineWaitMs)
    }

    @Test
    fun `等待预算用完时调用方应立刻失败`() {
        // 次数还够，但剩余等待为 0：调用方看到它就该直接落失败态，而不是再等一分钟
        val budget = DownloadReconnectBudget(maxOfflineWaitMs = 2_000L)
        budget.addOfflineWait(2_000L)
        assertEquals(0L, budget.remainingOfflineWaitMs())
        assertTrue(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 0))
    }

    @Test
    fun `负数记账不会让预算变多`() {
        val budget = DownloadReconnectBudget(maxOfflineWaitMs = 2_000L)
        budget.addOfflineWait(-5_000L)
        assertEquals(2_000L, budget.remainingOfflineWaitMs())
    }

    @Test
    fun `退避时长与已用次数对应_第 4 次起封顶 8 秒`() {
        val budget = DownloadReconnectBudget()
        assertEquals(1_000L, DownloadReconnectPolicy.delayFor(budget.consumeReconnect()))
        assertEquals(2_000L, DownloadReconnectPolicy.delayFor(budget.consumeReconnect()))
        assertEquals(4_000L, DownloadReconnectPolicy.delayFor(budget.consumeReconnect()))
        assertEquals(8_000L, DownloadReconnectPolicy.delayFor(budget.consumeReconnect()))
        assertEquals(8_000L, DownloadReconnectPolicy.delayFor(budget.consumeReconnect()))
        assertEquals(8_000L, DownloadReconnectPolicy.delayFor(budget.consumeReconnect()))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 0))
    }

    @Test
    fun `有新数据落盘时自动归零重连配额`() {
        val budget = DownloadReconnectBudget()
        repeat(5) { budget.consumeReconnect() }
        assertEquals(5, budget.usedReconnects)
        // 无进展（0 或未超过基准）不会归零
        budget.onProgress(0L)
        assertEquals(5, budget.usedReconnects)
        // 落盘 68MB：视为有新进展，配额归零
        budget.onProgress(68_566_260L, "video")
        assertEquals(0, budget.usedReconnects)
        assertTrue(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 0))
        // 同样大小再报一次不会再次归零
        budget.consumeReconnect()
        budget.onProgress(68_566_260L, "video")
        assertEquals(1, budget.usedReconnects)
        // 视频流基准已记录为 68MB，再切换更小的音频流同样能触发归零
        budget.onProgress(68_566_260L, "video")
        assertEquals(1, budget.usedReconnects)
        budget.consumeReconnect()
        budget.onProgress(2_000_000L, "audio")
        assertEquals(0, budget.usedReconnects)
    }
}
