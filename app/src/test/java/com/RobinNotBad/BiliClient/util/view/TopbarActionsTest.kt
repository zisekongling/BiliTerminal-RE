package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * [TopbarActions] 的纯函数单测：只验「摆哪儿 / 标题让给谁」，不碰 Android 视图。
 *
 * <p>这两条规则直接决定动作位里的控件会不会压住标题、会不会和灵动岛抢时钟位置，所以值得单独钉住。
 */
class TopbarActionsTest {

    @Test
    fun placementOf_方屏贴时钟左边() {
        assertEquals(TopbarActions.Placement.BESIDE_CLOCK, TopbarActions.placementOf(false))
    }

    @Test
    fun placementOf_圆屏落到标题下方() {
        assertEquals(TopbarActions.Placement.BELOW_TITLE, TopbarActions.placementOf(true))
    }

    /** 两档落点必须互斥：圆屏不许再回到时钟那一条线上，方屏也不许到标题下面去。 */
    @Test
    fun placementOf_两档互不重叠() {
        assertNotEquals(TopbarActions.placementOf(true), TopbarActions.placementOf(false))
    }

    @Test
    fun titleAnchorOf_两个按钮都可见时依次为标题分享动作位() {
        assertEquals(R.id.btn_share, TopbarActions.titleAnchorOf(actionSlotVisible = true, shareVisible = true))
        assertEquals(R.id.topbarAction, TopbarActions.shareAnchorOf(roundMode = false, actionSlotVisible = true))
    }

    @Test
    fun titleAnchorOf_只有动作位时让给动作位() {
        assertEquals(R.id.topbarAction, TopbarActions.titleAnchorOf(actionSlotVisible = true, shareVisible = false))
    }

    @Test
    fun titleAnchorOf_没有动作位时让给分享() {
        assertEquals(R.id.btn_share, TopbarActions.titleAnchorOf(actionSlotVisible = false, shareVisible = true))
    }

    @Test
    fun titleAnchorOf_都没显示时还给时钟() {
        assertEquals(R.id.timeText, TopbarActions.titleAnchorOf(actionSlotVisible = false, shareVisible = false))
    }

    /** 方屏下两颗按钮排在同一条线上，分享就在动作位左边，维持原本的排队顺序。 */
    @Test
    fun shareAnchorOf_方屏且动作位在显示时排在它左边() {
        assertEquals(R.id.topbarAction, TopbarActions.shareAnchorOf(roundMode = false, actionSlotVisible = true))
    }

    /** 圆屏下动作位已经另起一行居中，分享必须留在时钟那一行，不跟着下移。 */
    @Test
    fun shareAnchorOf_圆屏一律钉在时钟上() {
        assertEquals(R.id.timeText, TopbarActions.shareAnchorOf(roundMode = true, actionSlotVisible = true))
        assertEquals(R.id.timeText, TopbarActions.shareAnchorOf(roundMode = true, actionSlotVisible = false))
    }

    /** 动作位隐藏时，方屏的分享也要退到时钟左侧，不能锚在一个 GONE 的控件上。 */
    @Test
    fun shareAnchorOf_方屏动作位隐藏时退到时钟() {
        assertEquals(R.id.timeText, TopbarActions.shareAnchorOf(roundMode = false, actionSlotVisible = false))
    }
}
