package com.RobinNotBad.BiliClient.activity.reply

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 覆盖 [WriteReplyActivity.requiresLogin] 的各编辑模式放行规则（反馈 #471 / #729）。 */
class WriteReplyLoginGateTest {

    @Test
    fun commentAndPrivateReplyRequireLogin() {
        assertTrue(WriteReplyActivity.requiresLogin(isSplashText = false, feedbackId = 0))
        assertTrue(WriteReplyActivity.requiresLogin(isSplashText = false, feedbackId = -1))
    }

    @Test
    fun splashTextSkipsLogin() {
        assertFalse(WriteReplyActivity.requiresLogin(isSplashText = true, feedbackId = 0))
    }

    @Test
    fun feedbackNoteSkipsLogin() {
        assertFalse(WriteReplyActivity.requiresLogin(isSplashText = false, feedbackId = 729))
    }
}
