package com.RobinNotBad.BiliClient.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * 后台播放保活用的无障碍服务（控制台反馈 #476）。
 *
 * ── 它是干什么的 ────────────────────────────────────────────────────────────
 * 它**不读屏幕、不点任何东西、不获取窗口内容**，唯一作用是让本应用的进程在系统眼里成为
 * 「无障碍服务提供方」——这类进程的优先级被 ROM 清后台时排得更靠后，是国产 ROM 上
 * 最常见的低成本保活手段之一。
 *
 * 因此本类的 [onAccessibilityEvent] 与 [onInterrupt] 都是空实现，
 * [com.RobinNotBad.BiliClient.R.xml.playback_keep_alive_accessibility] 里
 * 也把 canRetrieveWindowContent 关掉、只订阅窗口状态变化、把 notificationTimeout 拉大，
 * 力求对系统开销与用户隐私影响都最小。**不要**在这里加任何读屏逻辑。
 *
 * ── 边界 ────────────────────────────────────────────────────────────────────
 * 1. 默认关闭：用户不主动去系统设置里开启就完全不生效（见
 *    [com.RobinNotBad.BiliClient.util.PlaybackKeepAliveGuide]）。
 * 2. 从不替用户开启——无障碍权限只能由用户在系统设置里授予，代码侧不做任何跳转技巧。
 * 3. 它只是「提高存活概率」，不是「保证存活」：播放核心仍在 PlayerActivity 里，
 *    进程真被掐掉照样断。
 *
 * ── 为什么声明里带 android:exported="true" ─────────────────────────────────
 * 无障碍服务必须能被系统绑定，框架要求该组件导出（本项目 release 包对外导出组件的
 * 第 4 个例外，理由即此，已记入 docs/agents/security.md）。它由
 * android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE" 保护：
 * 没有该签名级权限的任何应用都无法绑定本服务。
 */
class PlaybackKeepAliveAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 刻意空实现：本服务不消费任何无障碍事件，只借「服务在运行」提升进程优先级
    }

    override fun onInterrupt() {
        // 系统要求实现；本服务没有反馈队列，无需处理
    }
}
