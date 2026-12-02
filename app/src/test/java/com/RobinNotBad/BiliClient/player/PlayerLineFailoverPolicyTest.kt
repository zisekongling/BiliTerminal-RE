package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 换线选路策略的单测（反馈 #381）。
 *
 * 这几条判据决定「出错后到底换没换机器」：写反了的后果就是本次修复要解决的那个现象——
 * 三次重试全落在同一台 akamai 上，用户只看到「重试了还是不能播」。
 */
class PlayerLineFailoverPolicyTest {

    private val akamai = "https://upos-hz-mirrorakam.akamaized.net/upgcxcode/1/2/3.m4s?e=abc&deadline=1"
    private val akamaiBackup = "https://upos-hz-mirrorakam.akamaized.net/backup/1/2/3.m4s?e=abc"
    private val hdslb = "https://upos-sz-mirrorhwb.bilivideo.com/upgcxcode/1/2/3.m4s?e=abc"
    private val mcdn = "http://upos-hz-mirrorakam.akamaized.net:8080/x.m4s"

    // ---- hostOf ----

    @Test
    fun `hostOf 去掉协议端口参数并转小写`() {
        assertEquals("upos-hz-mirrorakam.akamaized.net", PlayerLineFailoverPolicy.hostOf(akamai))
        assertEquals("upos-hz-mirrorakam.akamaized.net", PlayerLineFailoverPolicy.hostOf(mcdn))
        assertEquals("upos-sz-mirrorhwb.bilivideo.com", PlayerLineFailoverPolicy.hostOf(hdslb))
        assertEquals("example.com", PlayerLineFailoverPolicy.hostOf("HTTPS://User:pw@Example.COM/a?b=1"))
    }

    @Test
    fun `hostOf 空值与不成形的地址返回空串`() {
        assertEquals("", PlayerLineFailoverPolicy.hostOf(null))
        assertEquals("", PlayerLineFailoverPolicy.hostOf(""))
        assertEquals("", PlayerLineFailoverPolicy.hostOf("   "))
        assertEquals("", PlayerLineFailoverPolicy.hostOf("https://"))
    }

    @Test
    fun `同一台机器的不同地址判为同 host`() {
        // 主线路与备用线路落在同一台机器上：换过去也没用，这是本次要能识别出来的情形
        assertTrue(PlayerLineFailoverPolicy.isSameHost(akamai, akamaiBackup))
        assertFalse(PlayerLineFailoverPolicy.isSameHost(akamai, hdslb))
        assertFalse(PlayerLineFailoverPolicy.isSameHost(akamai, null))
    }

    // ---- pickNext ----

    @Test
    fun `pickNext 跳过试过的地址`() {
        val candidates = listOf(akamai, hdslb)
        assertEquals(1, PlayerLineFailoverPolicy.pickNext(candidates, listOf(akamai), emptyList()))
    }

    @Test
    fun `pickNext 优先非死 host 而不是死 host 的下一条地址`() {
        // 候选表：同一台死机器的另一条地址在前，另一台机器在后
        val candidates = listOf(akamaiBackup, hdslb)
        val dead = listOf(PlayerLineFailoverPolicy.hostOf(akamai))
        assertEquals(1, PlayerLineFailoverPolicy.pickNext(candidates, emptyList(), dead))
    }

    @Test
    fun `pickNext 全在死 host 上时仍退回第一条未试的`() {
        val candidates = listOf(akamaiBackup, "https://upos-hz-mirrorakam.akamaized.net/x.m4s")
        val dead = listOf(PlayerLineFailoverPolicy.hostOf(akamai))
        assertEquals(0, PlayerLineFailoverPolicy.pickNext(candidates, emptyList(), dead))
    }

    @Test
    fun `pickNext 没有候选或全试过返回 -1`() {
        assertEquals(-1, PlayerLineFailoverPolicy.pickNext(null, emptyList(), emptyList()))
        assertEquals(-1, PlayerLineFailoverPolicy.pickNext(emptyList(), emptyList(), emptyList()))
        assertEquals(
            -1,
            PlayerLineFailoverPolicy.pickNext(listOf(akamai, hdslb), listOf(akamai, hdslb), emptyList())
        )
        // 空地址不算候选（取流失败时列表里可能带空串）
        assertEquals(-1, PlayerLineFailoverPolicy.pickNext(listOf("", "  "), emptyList(), emptyList()))
    }

    // ---- pickAfterRefetch ----

    @Test
    fun `pickAfterRefetch 跳过死 host 取第一条可用`() {
        val candidates = listOf(akamai, hdslb)
        val dead = listOf(PlayerLineFailoverPolicy.hostOf(akamai))
        assertEquals(1, PlayerLineFailoverPolicy.pickAfterRefetch(candidates, dead))
    }

    @Test
    fun `pickAfterRefetch 记下的全是死 host 时退回第一条而不是报没线路`() {
        val candidates = listOf(akamai, akamaiBackup)
        val dead = listOf(PlayerLineFailoverPolicy.hostOf(akamai))
        assertEquals(0, PlayerLineFailoverPolicy.pickAfterRefetch(candidates, dead))
    }

    @Test
    fun `pickAfterRefetch 没有候选返回 -1`() {
        assertEquals(-1, PlayerLineFailoverPolicy.pickAfterRefetch(null, emptyList()))
        assertEquals(-1, PlayerLineFailoverPolicy.pickAfterRefetch(emptyList(), listOf("a.com")))
    }

    // ---- shouldSwitchLine ----

    @Test
    fun `第一次重试有候选就换线`() {
        assertTrue(
            PlayerLineFailoverPolicy.shouldSwitchLine(1, listOf(akamai, hdslb), listOf(akamai), emptyList())
        )
    }

    @Test
    fun `第二次重试改为重新取流`() {
        assertFalse(
            PlayerLineFailoverPolicy.shouldSwitchLine(2, listOf(akamai, hdslb), listOf(akamai), emptyList())
        )
    }

    @Test
    fun `候选已试尽时提前改成重新取流`() {
        assertFalse(
            PlayerLineFailoverPolicy.shouldSwitchLine(1, listOf(akamai), listOf(akamai), emptyList())
        )
        // 没有候选表（旧 Intent / 缓存播放）：与改动前一样直接重新取流
        assertFalse(PlayerLineFailoverPolicy.shouldSwitchLine(1, emptyList(), emptyList(), emptyList()))
    }
}