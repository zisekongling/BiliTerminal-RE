package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File

/**
 * 从管理页发起，但按进程而非 Activity 生命周期计时。页面离开只停止观察，
 * 不会延长试用；主线程繁忙或手表深睡时，下次恢复页面和点击确认也会检查截止时间。
 * 调度与页面回调都在主线程；构造参数让 JVM 测试用同一入口推进时间。
 */
internal class ThemeTrialController(
    private val now: () -> Long,
    private val schedule: (Runnable, Long) -> Unit,
    private val unschedule: (Runnable) -> Unit
) {
    private val observers = mutableSetOf<(Boolean) -> Unit>()
    private val deadline = Runnable { expireIfNeeded() }

    fun observe(listener: (Boolean) -> Unit) { observers.add(listener) }
    fun stopObserving(listener: (Boolean) -> Unit) { observers.remove(listener) }

    private fun changed(expired: Boolean) {
        observers.toList().forEach { it(expired) }
    }

    fun remainingMs(trial: TrialState): Long = (trial.expiresAtMs - now()).coerceAtLeast(0L)

    fun start(filesDir: File, candidateId: String): Boolean {
        if (!AppThemeStore.startTrial(filesDir, candidateId, now())) return false
        val trial = AppThemeStore.currentTrial() ?: return false
        unschedule(deadline)
        schedule(deadline, remainingMs(trial))
        changed(expired = false)
        return true
    }

    fun confirm(filesDir: File, expected: TrialState): Boolean {
        if (AppThemeStore.currentTrial() !== expected) return false
        val confirmed = AppThemeStore.confirmTrial(filesDir, expected, now())
        unschedule(deadline)
        changed(expired = !confirmed)
        return confirmed
    }

    fun cancel(expected: TrialState): Boolean {
        if (!AppThemeStore.cancelTrial(expected)) return false
        unschedule(deadline)
        changed(expired = false)
        return true
    }

    fun expireIfNeeded() {
        if (AppThemeStore.currentTrial() != null && AppThemeStore.expireTrial(now())) {
            unschedule(deadline)
            changed(expired = true)
        }
    }
}

// 只在第一次实际试用时分配主线程 Handler，不保存 Activity 或 View。
private val deadlineHandler by lazy { Handler(Looper.getMainLooper()) }
internal val themeTrials = ThemeTrialController(
    SystemClock::elapsedRealtime,
    { task, delay -> deadlineHandler.postDelayed(task, delay) },
    { task -> deadlineHandler.removeCallbacks(task) }
)
