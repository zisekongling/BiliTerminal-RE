package com.RobinNotBad.BiliClient.util

/**
 * 「熄屏后台播放要不要持 wake lock」的判定（反馈 #305）。
 *
 * 抽成纯函数是为了能写单测：真正决定耗电的是这条布尔逻辑，不是 [PlaybackWakeLock] 里那几行
 * PowerManager 调用。判定口径由用户 2026-11-29 拍板：**只在后台播放服务活着、且确实在放** 时持锁。
 *
 * - 服务没进前台（`serviceAlive = false`）：不该锁住 CPU，用户在干别的事。
 * - 服务活着但已暂停：也不该持锁 —— 常驻一把 PARTIAL_WAKE_LOCK 会吞掉待机续航，
 *   而暂停状态下没有任何解码工作要做；等用户从通知栏点播放，下一 tick 会自动重新取锁。
 */
object PlaybackWakeLockPolicy {

    @JvmStatic
    fun shouldHold(serviceAlive: Boolean, playing: Boolean): Boolean = serviceAlive && playing
}
