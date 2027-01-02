package com.RobinNotBad.BiliClient.activity.user.info

import org.junit.Assert.assertEquals
import org.junit.Test

/** 用户主页页签的首次加载闸：隐藏不发、可见只发一次、销毁后可重新登记。 */
class ProfileLoadGateTest {

    @Test
    fun hiddenTabWaitsUntilVisibleAndStartsOnlyOnce() {
        var visible = false
        var loads = 0
        val gate = ProfileLoadGate { visible }

        gate.arm { loads++ }
        gate.tryStart()
        assertEquals("隐藏中的页签不能发首屏请求", 0, loads)

        visible = true
        gate.tryStart()
        gate.tryStart()
        assertEquals("首次可见只放行一次，重复回调不能重复请求", 1, loads)
    }

    @Test
    fun visibleTabStartsImmediately() {
        var loads = 0
        val gate = ProfileLoadGate { true }

        gate.arm { loads++ }

        assertEquals(1, loads)
    }

    @Test
    fun visibilityChangesAfterStartDoNotReload() {
        var visible = true
        var loads = 0
        val gate = ProfileLoadGate { visible }
        gate.arm { loads++ }

        visible = false
        gate.tryStart()
        visible = true
        gate.tryStart()

        assertEquals("划走再划回不应自动重拉，刷新由用户主动触发", 1, loads)
    }

    @Test
    fun cancelDropsPendingTaskSoDestroyedViewDoesNotLoadLater() {
        var visible = false
        var loads = 0
        val gate = ProfileLoadGate { visible }
        gate.arm { loads++ }

        gate.cancel()
        visible = true
        gate.tryStart()

        assertEquals("视图已销毁，旧任务不能再执行", 0, loads)
    }

    @Test
    fun recreatedViewCanArmAgainAndRunsNewPageOnce() {
        var visible = true
        var oldLoads = 0
        var newLoads = 0
        val gate = ProfileLoadGate { visible }
        gate.arm { oldLoads++ }
        gate.cancel()

        gate.arm { newLoads++ }
        gate.tryStart()

        assertEquals(1, oldLoads)
        assertEquals("重建后的新页签可以重新加载一次", 1, newLoads)
    }

    @Test
    fun reentrantVisibilityCallbackDuringLoadDoesNotStartTwice() {
        lateinit var gate: ProfileLoadGate
        var loads = 0
        gate = ProfileLoadGate { true }

        gate.arm {
            loads++
            // 模拟加载回调里同步再收到一次可见性回调。
            gate.tryStart()
        }

        assertEquals(1, loads)
    }
}
