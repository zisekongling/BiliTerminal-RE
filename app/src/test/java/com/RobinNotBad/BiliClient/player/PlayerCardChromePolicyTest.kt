package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** 反馈 #261：卡片打开期间控制层按钮必须收起，锁定态则整段不插手。 */
class PlayerCardChromePolicyTest {

    @Test
    fun `卡片打开时收起控制层`() {
        assertEquals(
            PlayerCardChromePolicy.Action.HIDE_CONTROLS,
            PlayerCardChromePolicy.actionFor(cardOpen = true, locked = false),
        )
    }

    @Test
    fun `卡片关掉时把控制层放回来`() {
        assertEquals(
            PlayerCardChromePolicy.Action.RESTORE_CONTROLS,
            PlayerCardChromePolicy.actionFor(cardOpen = false, locked = false),
        )
    }

    @Test
    fun `锁定态一律不插手`() {
        // 锁定时 overlay 是 GONE、lockLayer 顶在前面；setControlsVisible 会把 overlay 置回 VISIBLE,
        // 顺手「收起控制层」等于把锁定层又盖回去，所以两种开合都得是 NONE。
        assertEquals(
            PlayerCardChromePolicy.Action.NONE,
            PlayerCardChromePolicy.actionFor(cardOpen = true, locked = true),
        )
        assertEquals(
            PlayerCardChromePolicy.Action.NONE,
            PlayerCardChromePolicy.actionFor(cardOpen = false, locked = true),
        )
    }
}