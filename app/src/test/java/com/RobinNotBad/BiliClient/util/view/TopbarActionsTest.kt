package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.R
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [TopbarActions] 的纯函数单测：只验「摆哪儿 / 标题让给谁」，不碰 Android 视图。
 *
 * <p>这两条规则直接决定胶囊会不会压住标题、会不会和灵动岛抢时钟位置，所以值得单独钉住。
 */
class TopbarActionsTest {

    @Test
    fun placementOf_方屏贴时钟左边() {
        assertEquals(TopbarActions.Placement.BESIDE_CLOCK, TopbarActions.placementOf(false))
    }

    @Test
    fun placementOf_圆屏落到标题行() {
        assertEquals(TopbarActions.Placement.TITLE_ROW, TopbarActions.placementOf(true))
    }

    @Test
    fun titleAnchorOf_订阅优先因为它排在分享左边() {
        assertEquals(R.id.btn_sub, TopbarActions.titleAnchorOf(subVisible = true, shareVisible = true))
        assertEquals(R.id.btn_sub, TopbarActions.titleAnchorOf(subVisible = true, shareVisible = false))
    }

    @Test
    fun titleAnchorOf_没有订阅时让给分享() {
        assertEquals(R.id.btn_share, TopbarActions.titleAnchorOf(subVisible = false, shareVisible = true))
    }

    @Test
    fun titleAnchorOf_都没显示时还给时钟() {
        assertEquals(R.id.timeText, TopbarActions.titleAnchorOf(subVisible = false, shareVisible = false))
    }
}
