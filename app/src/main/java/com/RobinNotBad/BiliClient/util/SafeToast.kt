package com.RobinNotBad.BiliClient.util

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.widget.Toast
import com.RobinNotBad.BiliClient.BiliTerminal
import java.lang.ref.WeakReference

/**
 * 全应用唯一的 Toast 出口（反馈 #511）。
 *
 * 起因：控制台崩溃 #536 / #439（同一台 3gtc G79，Android 7.1.2）在播放页弹出 Toast 时抛
 * `android.view.WindowManager$BadTokenException: Unable to add window -- token ... is not valid;
 * is your activity running?`，栈只有 `ViewRootImpl.setView ← WindowManagerGlobal.addView ←
 * WindowManagerImpl.addView ← Toast$TN.handleShow ← Toast$TN$2.handleMessage ←
 * Handler.dispatchMessage ← Looper.loop`，没有调用点。
 *
 * 根因（按 AOSP 7.1.2 的 Toast.java / NotificationManagerService.java 核对）：Toast 的窗口令牌
 * 由系统服务每条单独发放（`Binder token = new Binder()`），`handleShow` 里先
 * `mParams.token = windowToken` 再 `addView`。主线程如果在 `show()` 之后被占住超过这条
 * Toast 的时长（短 2 秒 / 长 3.5 秒），服务端先超时把令牌撤掉，主线程队列里的「显示」才执行，
 * `addView` 就抛上面的异常。令牌与用什么上下文建 Toast 无关，所以「改成应用上下文」
 * 本身挡不住它；异常的抛出点在 **Toast 自己的主线程 Handler 里**，
 * 「在调用点 try/catch 包住 `show()`」也包不住。
 *
 * 这里做三件事：
 *
 * 1. 恒用应用上下文（[BiliTerminal.context]）建 Toast，不借任何页面的令牌。
 * 2. 没有可见前台（没有任何页面处在 created / started 之后、stopped / destroyed 之前）
 *    就**丢弃**这条提示并记一行日志：后台提示用户看不见，只会留到回前台时突然冒出来
 *    （默认的 Snackbar 路径也是同样的结果）。**故意不判 finishing**：不少提示是
 *    「弹完就 finish()」的（下载失败、登录成功、原生播放库不可用），判了 finishing
 *    会把这些提示吞掉。
 * 3. 把 Toast 内部 `TN.mHandler` 换成带兜底的 [GuardedHandler]：包住 `dispatchMessage`，
 *    才拦得住 `handleShow` 里的 BadTokenException。
 *
 * 反射拿不到字段（系统版本差异、隐藏 API 限制）时静默降级，只记一次日志，绝不因此崩。
 * 兜底只吞 [Exception]；Error / OOM 照旧抛出去。
 */
object SafeToast {

    private const val TAG = "SafeToast"

    /** 主线程 Handler：状态与 Toast 都只在主线程上碰，调用方可以在任意线程调 [show]。 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 是否已由 [install] 装上生命周期回调；没装时按「没有可见前台」处理（宁可丢弃也不冒险）。 */
    private var installed = false

    /**
     * 当前还在用户眼前的页面（created 或 started 之后、stopped / destroyed 之前）。
     *
     * 用列表而不是「最近 resumed 的那一个」：A 跳 B 且 A 立刻 finish 时，B 的 onCreate 里
     * 最近 resumed 的仍是正在收尾的 A，按它判会把 B 自己弹的提示全丢掉。
     * 弱引用，不延长页面生命周期。
     */
    private val visibleActivities = mutableListOf<WeakReference<Activity>>()

    /** 上一次弹出的 Toast；新提示弹出前先把它收掉，避免叠在一起。 */
    private var toast: Toast? = null

    /** 反射加固失败时只记一次日志，之后不再尝试。 */
    private var hardenWarned = false

    /**
     * 装上生命周期回调。必须由 [BiliTerminal.onCreate] 在任何页面创建前调用（错误进程分支也要）——
     * 不能等第一次弹 Toast 时懒注册，那时页面可能早就 started 了，会漏记。幂等。
     */
    @JvmStatic
    fun install(application: Application) {
        if (installed) return
        installed = true
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                track(activity)
            }

            override fun onActivityStarted(activity: Activity) {
                track(activity)
            }

            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}

            override fun onActivityStopped(activity: Activity) {
                untrack(activity)
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

            override fun onActivityDestroyed(activity: Activity) {
                untrack(activity)
            }
        })
    }

    /** 记下这个页面。created 与 started 会各来一次，幂等。 */
    private fun track(activity: Activity) {
        if (visibleActivities.any { it.get() === activity }) return
        visibleActivities.add(WeakReference(activity))
    }

    private fun untrack(activity: Activity) {
        visibleActivities.removeAll {
            val tracked = it.get()
            tracked == null || tracked === activity
        }
    }

    /** 短提示（等同 `Toast.LENGTH_SHORT`）。任意线程可调。 */
    @JvmStatic
    fun show(text: String) {
        show(text, false)
    }

    /** @param long true 时用 `Toast.LENGTH_LONG`。任意线程可调。 */
    @JvmStatic
    fun show(text: String, long: Boolean) {
        mainHandler.post { showOnMain(text, long) }
    }

    private fun showOnMain(text: String, long: Boolean) {
        val context = BiliTerminal.context
        if (context == null || !hasVisibleForeground()) {
            Logu.i(TAG, "丢弃 Toast（没有可见前台）：$text")
            return
        }
        // 这层兜底只接得住「建 Toast / show() 当场抛」的异常；addView 阶段的 BadTokenException
        // 在 Toast 自己的 Handler 里，由下面的 GuardedHandler 拦。
        try {
            toast?.cancel()
            val next = Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT)
            harden(next)
            toast = next
            next.show()
        } catch (e: Exception) {
            Logu.w(TAG, "弹出 Toast 失败：${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 把这条 Toast 内部 `TN` 的 Handler 换成 [GuardedHandler]。
     *
     * `Toast.mTN` / `TN.mHandler` 在各版本（API 19~34）里都存在且都建在主线程 Looper 上，
     * 但它们不是公开 API：拿不到就保持原样（只在第一次记一行日志），不影响弹出。
     */
    private fun harden(toast: Toast) {
        try {
            val tnField = Toast::class.java.getDeclaredField("mTN")
            tnField.isAccessible = true
            val tn = tnField.get(toast) ?: return
            val handlerField = tn.javaClass.getDeclaredField("mHandler")
            handlerField.isAccessible = true
            val original = handlerField.get(tn) as? Handler ?: return
            if (original is GuardedHandler) return
            handlerField.set(tn, GuardedHandler(original))
        } catch (e: Exception) {
            if (!hardenWarned) {
                hardenWarned = true
                Logu.w(TAG, "拿不到 Toast 内部的 Handler，本次及之后不再加固：${e.javaClass.simpleName}")
            }
        }
    }

    /** 有没有「用户正看着的页面」：至少一个页面已创建 / 已 started，且没被销毁。 */
    private fun hasVisibleForeground(): Boolean {
        if (!installed) return false
        // 先清掉已被回收的弱引用，再看剩下的里有没有还在用户眼前的
        visibleActivities.removeAll { it.get() == null }
        return visibleActivities.any {
            val activity = it.get()
            activity != null && !activity.isDestroyed
        }
    }

    /**
     * 包住 Toast 内部 Handler 的 `dispatchMessage`：把 `handleShow` 里的异常拦在
     * `Looper.loop()` 之前（那里没有 try/catch，抛出去就是主线程崩溃）。
     *
     * 行为不变：同一个 Looper、同步消息、原来的 `handleMessage` 照常执行；
     * 只是异常不再冒到主线程。只吞 [Exception]——Error / OOM 不吞。
     */
    private class GuardedHandler(private val delegate: Handler) : Handler(delegate.looper) {
        override fun dispatchMessage(msg: Message) {
            try {
                delegate.dispatchMessage(msg)
            } catch (e: Exception) {
                // 现场是 BadTokenException（令牌已被服务端撤掉），这条提示作废，页面继续用
                Logu.w(TAG, "Toast 内部处理消息（what=${msg.what}）时抛异常，已拦下：${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }
}
