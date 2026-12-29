package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #186「视频缩放后有时呼唤菜单无反应」的点击抑制门闸回归测试。
 *
 * 这里验证的是 `PlayerGestureClickGate` 的状态机与 `setOnTouchListener` 约定的调用时序；
 * 真实 View 触摸分发（如越界抬手、系统 CANCEL）仍需真机或模拟器人工复核。
 */
class PlayerGestureClickGateTest {

    @Test
    fun initialState_allowsClickAndLongClick() {
        val gate = PlayerGestureClickGate()
        assertFalse(gate.clickDisabled)
        assertFalse(gate.shouldSuppressLongClick())
        assertFalse(gate.consumeClick())
    }

    @Test
    fun normalZoom_suppressesCurrentClickAndAllowsNextTap() {
        val gate = PlayerGestureClickGate()

        // 第 1 轮：缩放触发抑制，抬手触发 onClick 时应吞掉并清零
        gate.onActionDown()
        gate.suppressClick()
        assertTrue(gate.clickDisabled)
        assertTrue(gate.consumeClick())
        assertFalse(gate.clickDisabled)

        // 第 2 轮：普通单击应正常呼唤菜单
        gate.onActionDown()
        assertFalse(gate.consumeClick())
    }

    @Test
    fun afterActionCancel_nextTapIsNotSwallowed() {
        val gate = PlayerGestureClickGate()

        // 第 1 轮：缩放/拖动置位后发生 ACTION_CANCEL，onClick 不会执行
        gate.onActionDown()
        gate.suppressClick()
        assertTrue(gate.clickDisabled)

        // 第 2 轮：ACTION_DOWN 最开头先复位，抬手点击不再被吞
        gate.onActionDown()
        assertFalse(gate.clickDisabled)
        assertFalse(gate.consumeClick())
    }

    @Test
    fun afterOutOfBoundsUp_nextTapIsNotSwallowed() {
        val gate = PlayerGestureClickGate()

        // 第 1 轮：拖动/缩放置位后手指滑出 layout_control 边界抬手，onClick 不执行
        gate.onActionDown()
        gate.suppressClick()
        assertTrue(gate.shouldSuppressLongClick())

        // 第 2 轮：下一次在控件内点击，ACTION_DOWN 复位后正常响应
        gate.onActionDown()
        assertFalse(gate.shouldSuppressLongClick())
        assertFalse(gate.consumeClick())
    }

    @Test
    fun doubleTap_secondTapStillSwallowed_andThirdTapRecoversAfterCancel() {
        val gate = PlayerGestureClickGate()

        // 第 1 击：正常单击
        gate.onActionDown()
        assertFalse(gate.consumeClick())

        // 第 2 击（正常完成）：ACTION_DOWN 先清旧标记，随后 doubleTapGestureDetector 回调 onDoubleTap 再置位
        gate.onActionDown()
        gate.suppressClick()
        assertTrue(gate.consumeClick())

        // 第 2 击（被 ACTION_CANCEL 打断）：onClick 未执行，标记暂留 true
        gate.onActionDown()
        gate.suppressClick()
        assertTrue(gate.clickDisabled)

        // 第 3 击：ACTION_DOWN 立即复位，不再误吞呼唤菜单
        gate.onActionDown()
        assertFalse(gate.consumeClick())
    }

    @Test
    fun danmakuTimeJumpEarlyReturn_doesNotSwallowNextTap() {
        val gate = PlayerGestureClickGate()

        // 弹幕空降分支不再置位 suppressClick，直接 return true 跳过 onClick
        gate.onActionDown()
        assertFalse(gate.clickDisabled)

        // 下一轮点击正常呼唤菜单
        gate.onActionDown()
        assertFalse(gate.consumeClick())
    }

    @Test
    fun longPressGuard_notBlockedByStaleFlagFromPreviousGesture() {
        val gate = PlayerGestureClickGate()

        // 上一轮缩放/横滑异常中断，留下抑制标记
        gate.onActionDown()
        gate.suppressClick()
        assertTrue(gate.shouldSuppressLongClick())

        // 新一轮按住开始：ACTION_DOWN 先复位，长按守卫不应被上一轮残留标记阻断
        gate.onActionDown()
        assertFalse(gate.shouldSuppressLongClick())

        // 若本轮手势自身触发了横滑/竖滑，长按仍应被阻断
        gate.suppressClick()
        assertTrue(gate.shouldSuppressLongClick())
    }
}
