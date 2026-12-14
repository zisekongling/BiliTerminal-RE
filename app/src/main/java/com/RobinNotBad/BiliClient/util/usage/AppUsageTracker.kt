package com.RobinNotBad.BiliClient.util.usage

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.RobinNotBad.BiliClient.util.Logu

/**
 * 「使用 App 的时长」计时器（26.12.12 新增）。
 *
 * <h3>口径</h3>
 * **App 在前台**的时间：至少有一个 Activity 处于 started 就计时，全部 stopped 就结算。
 * 所以在播放页看视频、在动态页刷、在设置里调，都算「用 App」；退到桌面 / 锁屏后系统会把
 * Activity stop 掉，计时自然停，不需要额外监听亮灭屏。
 *
 * <h3>为什么不用 ProcessLifecycleOwner</h3>
 * 工程里没有 lifecycle-process 依赖（也刻意不引新库），`Application.ActivityLifecycleCallbacks`
 * 是框架自带、零依赖的等价物：数一下 started 的 Activity 个数即可。
 *
 * <h3>落盘节奏</h3>
 * 前台时每 [TICK_MS] 结算一次并落盘，退到后台时立刻再结算一次。进程被系统杀掉时最多丢
 * 一个 tick（60 秒），这是刻意的取舍——手表是 eMMC，没必要每秒写一次 SharedPreferences。
 *
 * 计时用 [SystemClock.elapsedRealtime] 而不是 `System.currentTimeMillis`：后者会被用户改表、
 * 被网络校时拨动，用它算差值能算出负数或几小时的假时长。
 */
object AppUsageTracker : Application.ActivityLifecycleCallbacks {

    /** 前台结算间隔。 */
    private const val TICK_MS = 60_000L

    private val handler = Handler(Looper.getMainLooper())

    /** 当前处于 started 的 Activity 个数（>0 即前台）。 */
    private var startedCount = 0

    /** 这一场前台计时从哪个 elapsedRealtime 开始算；0 表示没在计时。 */
    private var sessionStartElapsed = 0L

    @Volatile
    private var installed = false

    private val tick = object : Runnable {
        override fun run() {
            accumulate()
            AppUsageStore.flush()
            if (startedCount > 0) handler.postDelayed(this, TICK_MS)
        }
    }

    /**
     * 装上生命周期回调。启动时调一次，幂等。
     *
     * 只在主进程装（`BiliTerminal.onCreate` 的错误进程分支直接 return，不会走到这里）：
     * 崩溃页那几十秒不该算进「使用时长」。
     */
    @Synchronized
    fun install(app: Application) {
        if (installed) return
        installed = true
        try {
            app.registerActivityLifecycleCallbacks(this)
        } catch (e: Exception) {
            // 装上失败只是没有使用时长，绝不能把启动流程带崩
            Logu.w("使用时长", "注册生命周期回调失败：" + e.message)
        }
    }

    override fun onActivityStarted(activity: Activity) {
        startedCount++
        if (startedCount == 1) {
            // 从后台回到前台：从现在重新起算，中间那段后台时间不算使用
            sessionStartElapsed = SystemClock.elapsedRealtime()
            handler.removeCallbacks(tick)
            handler.postDelayed(tick, TICK_MS)
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (startedCount > 0) startedCount--
        if (startedCount == 0) {
            accumulate()
            AppUsageStore.flush()
            handler.removeCallbacks(tick)
        }
    }

    /**
     * 立即结算并落盘（26.12.12 补）。
     *
     * 报告页读数据前必须先调它：前台计时每 60 秒才结算一次，若用户在启动后的第一分钟内
     * 就进「观看报告」，读到的会是还没写入内存缓存的空表——页面上一张使用卡都没有，
     * 看起来就像「这个功能没做」。结算本身是幂等的，多调几次只会把余量往前推。
     */
    @Synchronized
    fun flushNow() {
        accumulate()
        AppUsageStore.flush()
    }

    /**
     * 把「上次结算到现在」的毫秒折算成秒落盘。
     *
     * 只推进「已计入的整秒」而不是直接把起点设成 now：不足 1 秒的余量留到下一拍，
     * 既不丢也不虚增。全程同步，避免 tick 与 onStop 各算一遍同一段时间。
     */
    @Synchronized
    private fun accumulate() {
        if (sessionStartElapsed <= 0L) return
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - sessionStartElapsed
        if (elapsed < 1000L) return
        val seconds = elapsed / 1000L
        sessionStartElapsed += seconds * 1000L
        try {
            AppUsageStore.addSeconds(seconds, System.currentTimeMillis())
        } catch (e: Exception) {
            Logu.w("使用时长", "记录一次使用时长失败：" + e.message)
        }
    }

    // 其余回调不需要，但接口要求全部实现
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
