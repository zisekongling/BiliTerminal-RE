package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点播起播准备超时判据的单测（反馈 #511）。
 *
 * 这些判据决定「自动重试之后界面是继续转圈，还是给用户一条出路（重试 / 换清晰度 / 退出）」。
 * 写反了的后果：已经出错的播放再弹一次引导、切后台时凭空弹窗、或者超时后仍然无限等待。
 */
class VodPrepareTimeoutPolicyTest {

    /** 现场是「点播、前台、还在准备、没出错、没在拖动」，其余按参数改。 */
    private fun decide(
        destroyed: Boolean = false,
        finishing: Boolean = false,
        isLiveMode: Boolean = false,
        isPrepared: Boolean = false,
        playerError: Boolean = false,
        isInForeground: Boolean = true,
        isSeeking: Boolean = false,
        waitingThirdPartySource: Boolean = false,
        rechecksUsed: Int = 0,
        hintShown: Boolean = true
    ) = VodPrepareTimeoutPolicy.decide(
        destroyed = destroyed,
        finishing = finishing,
        isLiveMode = isLiveMode,
        isPrepared = isPrepared,
        playerError = playerError,
        isInForeground = isInForeground,
        isSeeking = isSeeking,
        waitingThirdPartySource = waitingThirdPartySource,
        rechecksUsed = rechecksUsed,
        hintShown = hintShown
    )

    // ---- 挂不挂 ----

    @Test
    fun `点播有地址时挂看门狗`() {
        assertTrue(
            VodPrepareTimeoutPolicy.shouldArm(
                isLiveMode = false,
                hasUrl = true,
                waitingThirdPartySource = false
            )
        )
    }

    @Test
    fun `直播不挂因为直播有自己的准备看门狗`() {
        assertFalse(
            VodPrepareTimeoutPolicy.shouldArm(
                isLiveMode = true,
                hasUrl = true,
                waitingThirdPartySource = false
            )
        )
    }

    @Test
    fun `没有地址或还在等第三方片源解析时不挂`() {
        assertFalse(
            VodPrepareTimeoutPolicy.shouldArm(
                isLiveMode = false,
                hasUrl = false,
                waitingThirdPartySource = false
            )
        )
        assertFalse(
            VodPrepareTimeoutPolicy.shouldArm(
                isLiveMode = false,
                hasUrl = true,
                waitingThirdPartySource = true
            )
        )
    }

    // ---- 超时那一刻的判定 ----

    @Test
    fun `前台仍在准备且没有别的结论时给错误引导`() {
        // 反馈 #511 的现场：自动重试之后既不回调 onPrepared 也不回调 onError，界面一直转圈
        assertEquals(VodPrepareTimeoutPolicy.Action.SHOW_ERROR_GUIDE, decide())
    }

    @Test
    fun `页面已销毁或正在退出时什么都不做`() {
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(destroyed = true))
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(finishing = true))
    }

    @Test
    fun `已经准备好或已经出错时什么都不做`() {
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(isPrepared = true))
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(playerError = true))
    }

    @Test
    fun `切后台时不弹引导`() {
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(isInForeground = false))
    }

    @Test
    fun `直播与等待第三方片源时什么都不做`() {
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(isLiveMode = true))
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(waitingThirdPartySource = true))
    }

    @Test
    fun `出错优先于拖动`() {
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(playerError = true, isSeeking = true))
    }

    @Test
    fun `用户正在拖动进度条时先延后再查`() {
        assertEquals(VodPrepareTimeoutPolicy.Action.RECHECK, decide(isSeeking = true))
        assertEquals(
            VodPrepareTimeoutPolicy.Action.RECHECK,
            decide(isSeeking = true, rechecksUsed = VodPrepareTimeoutPolicy.MAX_RECHECKS - 1)
        )
    }

    @Test
    fun `再查次数用完后即使还在拖动也要给引导`() {
        assertEquals(
            VodPrepareTimeoutPolicy.Action.SHOW_ERROR_GUIDE,
            decide(isSeeking = true, rechecksUsed = VodPrepareTimeoutPolicy.MAX_RECHECKS)
        )
        assertEquals(
            VodPrepareTimeoutPolicy.Action.SHOW_ERROR_GUIDE,
            decide(isSeeking = true, rechecksUsed = VodPrepareTimeoutPolicy.MAX_RECHECKS + 1)
        )
    }

    @Test
    fun `首次到点只更新加载提示且成功后不再提示`() {
        assertEquals(VodPrepareTimeoutPolicy.Action.SHOW_LOADING_HINT, decide(hintShown = false))
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(isPrepared = true, hintShown = false))
        assertEquals(VodPrepareTimeoutPolicy.Action.NONE, decide(isPrepared = true, hintShown = true))
        assertEquals(VodPrepareTimeoutPolicy.Action.SHOW_ERROR_GUIDE, decide(hintShown = true))
    }

    // ---- 阈值 ----

    @Test
    fun `总等待有上限`() {
        assertEquals(20_000L, VodPrepareTimeoutPolicy.LOADING_HINT_MS)
        assertEquals(60_000L, VodPrepareTimeoutPolicy.VOD_PREPARE_TIMEOUT_MS)
        assertEquals(5_000L, VodPrepareTimeoutPolicy.RECHECK_DELAY_MS)
        assertTrue(VodPrepareTimeoutPolicy.MAX_RECHECKS == 2)
        val total = VodPrepareTimeoutPolicy.VOD_PREPARE_TIMEOUT_MS +
            VodPrepareTimeoutPolicy.RECHECK_DELAY_MS * VodPrepareTimeoutPolicy.MAX_RECHECKS
        assertEquals(70_000L, total)
    }
}
