package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 断线自动重连判定规则的单测。
 *
 * 这几种判定直接决定「断网后是接着下还是白等一分钟」，也决定「403 会不会被无意义地重发四次」，
 * 所以逐条锁死：能重试的只有网络类失败，服务器明确拒绝的状态码必须立刻交给上层换线路。
 */
class DownloadReconnectPolicyTest {

    @Test
    fun `没拿到响应与流中断都算可重试`() {
        // 0 = 连响应都没拿到（连接被拒 / DNS / 连接超时），-1 = 调用方没填
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(0))
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(-1))
        // 响应本身正常，坏在流上：读到一半断开、长度不符
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(200))
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(206))
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(302))
    }

    @Test
    fun `服务端说稍后再来的状态码可重试`() {
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(408))
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(429))
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(500))
        assertTrue(DownloadReconnectPolicy.isRetryableStatus(503))
    }

    @Test
    fun `地址或 Range 不对的状态码不重试`() {
        // 403：CDN 认为请求不合法（见 DownloadRangeSpec 的类注释）；404：文件没了；416：Range 越界
        assertFalse(DownloadReconnectPolicy.isRetryableStatus(403))
        assertFalse(DownloadReconnectPolicy.isRetryableStatus(404))
        assertFalse(DownloadReconnectPolicy.isRetryableStatus(416))
        assertFalse(DownloadReconnectPolicy.isRetryableStatus(400))
    }

    @Test
    fun `网络失败才重连_暂停与写盘失败不重连`() {
        assertTrue(DownloadReconnectPolicy.shouldReconnect(true, 0, DownloadPathSpec.ERR_NETWORK, 0))
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, 0, DownloadPathSpec.ERR_PAUSED, 0))
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, 0, DownloadPathSpec.ERR_UNKNOWN, 0))
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, 0, DownloadPathSpec.ERR_FILE, 0))
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, 0, DownloadPathSpec.NORMAL, 0))
    }

    @Test
    fun `关掉开关就不再重连`() {
        assertFalse(DownloadReconnectPolicy.shouldReconnect(false, 0, DownloadPathSpec.ERR_NETWORK, 0))
    }

    @Test
    fun `重连次数用尽后不再重连`() {
        assertTrue(DownloadReconnectPolicy.shouldReconnect(true, DownloadReconnectPolicy.MAX_RECONNECTS - 1, DownloadPathSpec.ERR_NETWORK, 0))
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, DownloadReconnectPolicy.MAX_RECONNECTS, DownloadPathSpec.ERR_NETWORK, 0))
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, DownloadReconnectPolicy.MAX_RECONNECTS + 3, DownloadPathSpec.ERR_NETWORK, 0))
    }

    @Test
    fun `服务器明确拒绝时即使次数没用完也不重连`() {
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, 0, DownloadPathSpec.ERR_NETWORK, 403))
        assertFalse(DownloadReconnectPolicy.shouldReconnect(true, 0, DownloadPathSpec.ERR_NETWORK, 404))
    }

    @Test
    fun `退避时长按 1_2_4_8 秒递增`() {
        assertEquals(1_000L, DownloadReconnectPolicy.delayFor(1))
        assertEquals(2_000L, DownloadReconnectPolicy.delayFor(2))
        assertEquals(4_000L, DownloadReconnectPolicy.delayFor(3))
        assertEquals(8_000L, DownloadReconnectPolicy.delayFor(4))
    }

    @Test
    fun `退避入参越界时取首尾_不会算出 0 或负数`() {
        assertEquals(DownloadReconnectPolicy.BASE_DELAY_MS, DownloadReconnectPolicy.delayFor(0))
        assertEquals(DownloadReconnectPolicy.BASE_DELAY_MS, DownloadReconnectPolicy.delayFor(-3))
        assertEquals(8_000L, DownloadReconnectPolicy.delayFor(99))
        // 每次重连的退避都必须是正数，否则等待循环会空转
        for (i in -2..10) assertTrue(DownloadReconnectPolicy.delayFor(i) > 0L)
    }

    @Test
    fun `等网上限是 60 秒且轮询不超过一秒`() {
        assertEquals(60_000L, DownloadReconnectPolicy.OFFLINE_WAIT_MS)
        assertTrue(DownloadReconnectPolicy.POLL_INTERVAL_MS in 1..1_000L)
        // 等网总时长必须是轮询间隔的整数倍，否则最后一轮会白等
        assertEquals(0L, DownloadReconnectPolicy.OFFLINE_WAIT_MS % DownloadReconnectPolicy.POLL_INTERVAL_MS)
    }

    @Test
    fun `总机会是首次尝试加重连次数`() {
        // 文案里写的是「第 n/MAX 次重连」，所以 MAX_RECONNECTS 必须大于 0 且与退避表长度一致
        assertTrue(DownloadReconnectPolicy.MAX_RECONNECTS > 0)
        assertEquals(8_000L, DownloadReconnectPolicy.delayFor(DownloadReconnectPolicy.MAX_RECONNECTS))
    }
}
