package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlaybackKeepAliveGuide] 里几个判据的纯逻辑单测（控制台反馈 #476）。
 *
 * 只测不碰 Android 的那几个函数：真机行为（弹窗、跳设置页、服务是否被系统保留）
 * 属于人工验收，不在 JVM 单测范围内。
 */
class PlaybackKeepAliveGuideTest {

    @Test
    fun batteryGuideOnlyOnceAndOnlyWhenOptimized() {
        // 没弹过 + 没在白名单 → 弹
        assertTrue(PlaybackKeepAliveGuide.shouldShowBatteryGuide(false, false))
        // 弹过 → 不再弹
        assertFalse(PlaybackKeepAliveGuide.shouldShowBatteryGuide(true, false))
        // 已在白名单 → 没必要弹
        assertFalse(PlaybackKeepAliveGuide.shouldShowBatteryGuide(false, true))
        assertFalse(PlaybackKeepAliveGuide.shouldShowBatteryGuide(true, true))
    }

    @Test
    fun accessibilityPromptOnlyWhenNotEnabledAndNotYetPrompted() {
        assertTrue(PlaybackKeepAliveGuide.shouldPromptAccessibility(false, false))
        // 本进程已提示过
        assertFalse(PlaybackKeepAliveGuide.shouldPromptAccessibility(true, false))
        // 用户已经在系统设置里开了
        assertFalse(PlaybackKeepAliveGuide.shouldPromptAccessibility(false, true))
    }

    @Test
    fun interruptionOnlyWhenMarkerLeftBehindAndNotPlaying() {
        // 标记残留 + 此刻没在后台播 → 判为被中断
        assertTrue(PlaybackKeepAliveGuide.shouldReportInterruption(true, false))
        // 没有标记：正常的退后台再回来
        assertFalse(PlaybackKeepAliveGuide.shouldReportInterruption(false, false))
        // 有标记但仍在后台播：说明服务没死，不提示
        assertFalse(PlaybackKeepAliveGuide.shouldReportInterruption(true, true))
    }

    @Test
    fun serviceListedMatchesWholeComponentNameOnly() {
        val component = "com.RobinNotBad.BiliClient/com.RobinNotBad.BiliClient.service.PlaybackKeepAliveAccessibilityService"
        // 单条
        assertTrue(PlaybackKeepAliveGuide.isServiceListed(component, component))
        // 冒号分隔的多条，顺序无关
        val multi = "com.other.app/com.other.app.Svc:" + component
        assertTrue(PlaybackKeepAliveGuide.isServiceListed(multi, component))
        // 大小写不敏感（个别 ROM 写回时不保证大小写）
        assertTrue(PlaybackKeepAliveGuide.isServiceListed(component.uppercase(), component))
        // 空串 / null
        assertFalse(PlaybackKeepAliveGuide.isServiceListed(null, component))
        assertFalse(PlaybackKeepAliveGuide.isServiceListed("", component))
        // 同类名带后缀的不能算命中（用 contains 会被蒙到）
        assertFalse(PlaybackKeepAliveGuide.isServiceListed(component + "Extra", component))
        // 只有包名不算命中
        assertFalse(PlaybackKeepAliveGuide.isServiceListed("com.RobinNotBad.BiliClient", component))
    }
}
