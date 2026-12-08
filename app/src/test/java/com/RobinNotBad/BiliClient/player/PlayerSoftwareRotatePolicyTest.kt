package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerSoftwareRotatePolicy] 的单测：只验三种组合，逻辑就这三行。
 */
class PlayerSoftwareRotatePolicyTest {

    /** 开关没开：不去改用户的显示方式设置。 */
    @Test
    fun switchOffNeverTouchesDisplayMode() {
        assertFalse(PlayerSoftwareRotatePolicy.needsTextureViewSwitch(false, false))
        assertFalse(PlayerSoftwareRotatePolicy.needsTextureViewSwitch(false, true))
    }

    /** 已经是纹理视图：软件旋屏能转，什么都不用改。 */
    @Test
    fun alreadyTextureViewNeedsNoSwitch() {
        assertFalse(PlayerSoftwareRotatePolicy.needsTextureViewSwitch(true, true))
    }

    /** 开关开着但用的是表面视图：需要把显示方式改成纹理视图。 */
    @Test
    fun surfaceViewWithSwitchOnNeedsSwitch() {
        assertTrue(PlayerSoftwareRotatePolicy.needsTextureViewSwitch(true, false))
    }
}
