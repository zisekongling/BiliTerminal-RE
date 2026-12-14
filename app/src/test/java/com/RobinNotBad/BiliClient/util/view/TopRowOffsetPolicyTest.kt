package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 顶部卡片下标换算的纯逻辑单测（控制台反馈 #349）。
 *
 * 26.12.01 反馈：开着「回到上一批」卡片时，推荐页下拉刷新后新卡片被挤到屏幕**上方**，
 * 要往上滚才看得见。根因是刷新时按「第 0 项插入」发了通知——`RecyclerView` 于是把
 * 新卡片排到顶部卡片之前，视口锚在卡片上。这里钉住 ±1：卡片下标与适配器下标差一行。
 */
class TopRowOffsetPolicyTest {

    // ---- 卡片下标 → 适配器下标 ----

    @Test
    fun adapterPosition_noTopRow_keepsIndex() {
        assertEquals("没有顶部卡片时下标原样", 3, TopRowOffsetPolicy.adapterPosition(3, false))
        assertEquals("第一条也原样", 0, TopRowOffsetPolicy.adapterPosition(0, false))
    }

    @Test
    fun adapterPosition_withTopRow_shiftsByOne() {
        assertEquals("有顶部卡片时整体后移一位", 4, TopRowOffsetPolicy.adapterPosition(3, true))
        assertEquals(
            "刷新时插入的第一张卡片必须落在第 1 项（第 0 项是卡片本身），不是第 0 项",
            1,
            TopRowOffsetPolicy.adapterPosition(0, true)
        )
    }

    // ---- 适配器下标 → 卡片下标 ----

    @Test
    fun cardIndex_noTopRow_keepsIndex() {
        assertEquals("没有顶部卡片时下标原样", 2, TopRowOffsetPolicy.cardIndex(2, false))
    }

    @Test
    fun cardIndex_withTopRow_shiftsBack() {
        assertEquals("有顶部卡片时反向减一", 2, TopRowOffsetPolicy.cardIndex(3, true))
        assertEquals("顶部卡片那一行本身不对应任何卡片", -1, TopRowOffsetPolicy.cardIndex(0, true))
    }

    // ---- 往返一致 ----

    @Test
    fun roundTrip_isIdentityForEveryCardIndex() {
        for (hasTopRow in booleanArrayOf(false, true)) {
            for (cardIndex in 0..20) {
                assertEquals(
                    "往返换算必须回到原值（hasTopRow=" + hasTopRow + ", cardIndex=" + cardIndex + "）",
                    cardIndex,
                    TopRowOffsetPolicy.cardIndex(
                        TopRowOffsetPolicy.adapterPosition(cardIndex, hasTopRow),
                        hasTopRow
                    )
                )
            }
        }
    }
}
