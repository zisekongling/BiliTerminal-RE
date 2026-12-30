package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test

class VodRouteQualityTest {
    private val key = SettingsKeys.PLAYER_ACTUAL_QUALITY_NOTIFY_ENABLE

    @Before fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
    }

    @Test fun disablingOnlySuppressesNoticeAndPreservesDeduplication() {
        val state = VodRoutingState()
        state.quality = VodRouteQuality(80, 64)
        assertFalse(SharedPreferencesUtil.contains(key))
        assertTrue("默认保持原提示", state.shouldNotifyFallback(1, 1, 64))
        SharedPreferencesUtil.putBoolean(key, false)
        assertFalse("关闭时新分 P 降档静默", state.shouldNotifyFallback(1, 2, 64))
        assertFalse("不同的降档也静默", state.shouldNotifyFallback(1, 2, 32))
        assertEquals(VodRouteQuality(80, 64), state.quality)
        assertEquals(64, state.quality.muxedDisplay)
        SharedPreferencesUtil.putBoolean(key, true)
        assertFalse("同一档位重连不补弹旧提示", state.shouldNotifyFallback(1, 2, 32))
        assertTrue("开关恢复后下一次新降档正常提示", state.shouldNotifyFallback(1, 3, 64))
        assertFalse(state.shouldNotifyFallback(1, 3, 80))
        assertFalse(state.shouldNotifyFallback(1, 3, 0))
    }

    @Test fun missingActualIsShownOnceWithoutInventingUnknownQuality() {
        val names = mutableListOf("1080P")
        val values = mutableListOf(80)
        for (actual in listOf(0, 64, 64)) includePlayingQuality(names, values, actual, 0)
        assertEquals(listOf(64, 80), values)
        assertEquals(listOf("720P", "1080P"), names)
    }

    @Test fun reconnectDoesNotRepeatNoticeOrChangePreference() {
        val state = VodRoutingState()
        state.quality = VodRouteQuality(80, 64)
        assertTrue(state.shouldNotifyFallback(1, 2, 64))
        assertFalse(state.shouldNotifyFallback(1, 2, 64))
        assertTrue(state.shouldNotifyFallback(1, 3, 64))
        assertFalse(state.shouldNotifyFallback(1, 3, 80))
        assertFalse(state.shouldNotifyFallback(1, 3, 0))
        assertEquals(80, state.quality.requested)
    }
}
