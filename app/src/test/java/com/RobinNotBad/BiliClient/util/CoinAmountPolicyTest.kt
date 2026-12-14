package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [CoinAmountPolicy.options] 的纯 JVM 单测（反馈 #308：投币改成点选数量后再投）。
 *
 * 只盯「给几个按钮」这一件事 —— 弹窗形态、点空白取消这些属于 L2 人工验收。
 */
class CoinAmountPolicyTest {

    /** 转载稿件：coin_limit 在接口解析时就已经被压成 1，弹窗只该有一个按钮。 */
    @Test
    fun reprintHasOnlyOneCoinOption() {
        assertEquals(listOf(1), CoinAmountPolicy.options(1, 0))
    }

    /** 普通稿件第一次投：左 1 枚、右 2 枚。 */
    @Test
    fun normalVideoHasBothOptions() {
        assertEquals(listOf(1, 2), CoinAmountPolicy.options(2, 0))
    }

    /** 普通稿件已经投过 1 枚：只剩 1 枚可投，不该再给 2 枚的按钮。 */
    @Test
    fun oneCoinLeftGivesSingleOption() {
        assertEquals(listOf(1), CoinAmountPolicy.options(2, 1))
    }

    /** 已达上限：一枚也投不了，调用方据此只提示、不弹窗。 */
    @Test
    fun reachedLimitGivesNothing() {
        assertEquals(emptyList<Int>(), CoinAmountPolicy.options(2, 2))
        assertEquals(emptyList<Int>(), CoinAmountPolicy.options(1, 1))
        assertEquals(emptyList<Int>(), CoinAmountPolicy.options(0, 0))
    }

    /** 接口给出越界值时按 0..2 收敛，不照着弹。 */
    @Test
    fun illegalLimitsAreClamped() {
        assertEquals(listOf(1, 2), CoinAmountPolicy.options(3, 0))
        assertEquals(emptyList<Int>(), CoinAmountPolicy.options(-1, 0))
        assertEquals(emptyList<Int>(), CoinAmountPolicy.options(2, 5))
    }
}
