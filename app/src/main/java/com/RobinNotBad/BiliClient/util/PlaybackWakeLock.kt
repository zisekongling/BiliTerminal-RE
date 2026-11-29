package com.RobinNotBad.BiliClient.util

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager

/**
 * 后台/熄屏播放期间的「CPU 不休眠」锁（反馈 #305：后台播放不中断，希望给个开关）。
 *
 * ── 为什么需要它 ──────────────────────────────────────────────
 * 后台播放的开关与前台服务（[com.RobinNotBad.BiliClient.service.PlaybackService]）早就有了，
 * 缺的是 CPU 锁：全仓 `setWakeMode` 零命中，`PARTIAL_WAKE_LOCK` 只有下载在用。
 * 屏幕一灭，设备进入休眠、CPU 停转，ijk 的解码线程跟着停摆 —— 表现就是「有时还能放、
 * 有时卡死或断流」，取决于机型与省电策略。
 *
 * ── 与下载锁的区别 ────────────────────────────────────────────
 * 刻意**不复用** [DownloadWakeLock]：那把锁按“下载批次”计数，语义是“谁下载谁持有”；
 * 播放的持有者是服务生命周期，两者混在一个计数里，一边 release 会把另一边一起放掉。
 * 这里用一把独立的锁，tag 也不同（`dumpsys power` 里能分开看）。
 *
 * ── 何时持锁 / 何时释放 ────────────────────────────────────────
 * - 取锁：[com.RobinNotBad.BiliClient.service.PlaybackService] 进前台后与定时器每 tick，
 *   由 [PlaybackWakeLockPolicy.shouldHold] 判定（服务活着且确实在放）。
 * - 放锁：服务 `onDestroy`（播放页没了 / 用户点关闭 / 划掉任务）**必然**走到；
 *   暂停时定时器也会主动放掉，避免暂停挂着锁空耗续航。
 * - 进程被杀时由 PowerManagerService 随进程回收，不会跨进程残留。
 *
 * 权限：清单里已有的 `android.permission.WAKE_LOCK`（下载在用），无需新增。
 */
object PlaybackWakeLock {

    private const val TAG = "PlaybackWakeLock"

    /** 系统 wake lock 的调试 tag（`adb shell dumpsys power` 里能看到这个名字）。 */
    private const val WAKE_LOCK_TAG = "BiliTerminal:playback"

    private var wakeLock: PowerManager.WakeLock? = null

    /** 当前是否真的持有；[acquire] 幂等，重复调用不会重复申请。 */
    @Volatile
    private var held = false

    /**
     * 取一次「播放期间不休眠」。幂等：已经持有就直接返回 true。
     *
     * @return true 表示此刻确实持有（可能是本次调用申请的，也可能是之前就持有）。
     */
    @SuppressLint("WakelockTimeout") // 故意不设超时：持锁时长由服务生命周期决定，见类注释
    @JvmStatic
    @Synchronized
    fun acquire(context: Context?): Boolean {
        if (held) return true
        if (context == null) return false
        val appContext = context.applicationContext ?: context
        val lock = try {
            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
        } catch (e: Exception) {
            Logu.w(TAG, "申请 PARTIAL_WAKE_LOCK 失败：${e.message}")
            null
        }
        if (lock == null) return false
        // 自己维护「是否持有」，关掉系统那层的引用计数，避免 acquire/release 次数对不上
        lock.setReferenceCounted(false)
        try {
            lock.acquire()
        } catch (e: Exception) {
            Logu.w(TAG, "持有 PARTIAL_WAKE_LOCK 失败：${e.message}")
            return false
        }
        wakeLock = lock
        held = true
        return true
    }

    /** 释放（未持有时忽略）。服务销毁、暂停、以及策略判定不该持有时都调它。 */
    @JvmStatic
    @Synchronized
    fun release() {
        if (!held) return
        held = false
        val lock = wakeLock
        wakeLock = null
        try {
            lock?.release()
        } catch (_: Exception) {
            // 已被系统回收（进程被冻结/服务被强杀）时再 release 会抛，忽略即可
        }
    }

    /** 仅供日志与调试页查询，不要用它驱动业务逻辑。 */
    @JvmStatic
    fun isHeld(): Boolean = held
}
