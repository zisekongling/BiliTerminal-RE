package com.RobinNotBad.BiliClient.ui.widget

import android.view.View
import java.lang.ref.WeakReference

/**
 * 表冠滚动的**执行层**：把归一化后的像素量交给 [CrownAccumulator] / [CrownSmoother]，
 * 并按输入形态选择「即时滚动」还是「逐帧平滑」。
 *
 * 为什么从 [RotaryEncoderSupport] 里抽出来：原先三处入口各自 `roundToInt` + `smoothScrollBy`，
 * 小数像素每格被吞、`smoothScrollBy` 又被下一格打断（文档里的「一格一卡」）。抽成共享执行器后：
 * - 连续小数流：亚像素累积 → `scrollBy` 即时滚动，跟手、不重启动画；
 * - 离散整格表圈：首帧先走 50%，剩余按 50% 逐帧追赶，总位移守恒；
 * - 上下文（作用域/目标/方向/灵敏度）任一变化：累积与平滑余量自动清零。
 *
 * 只保留一个活动会话（同一窗口同一时刻只有一个表冠消费者）；生命周期清理统一走 [reset]。
 */
internal object CrownScrollEngine {

    private val accumulator = CrownAccumulator()
    private val smoother = CrownSmoother()
    private var posted = false
    private var postView: WeakReference<View>? = null

    private val frame = Runnable {
        posted = false
        val target = smoother.target() as? View
        if (target == null || !target.isAttachedToWindow) {
            stopSmoothing()
        } else {
            stepSmooth(target)
            if (smoother.hasPending()) scheduleFrame() else stopSmoothing()
        }
    }

    /**
     * 消费一次小数像素量。
     *
     * @param scope 作用域标识（页面根/窗口根），与 target/percent/direction 一起构成归属四元组
     * @param target 实际滚动容器
     * @param percent 当前灵敏度档位（整数百分比）
     * @param deltaPx 未取整的像素量（`-axis × factor × scale × sensitivity`）
     * @param discrete 是否走逐帧平滑（仅真实设备 + ROTARY 源 + 离散整格）
     * @return 本次事件折算出的整数像素；0 表示仍在累积、不该滚动任何东西
     */
    fun scroll(
        scope: Any?,
        target: View,
        percent: Int,
        deltaPx: Float,
        discrete: Boolean
    ): Int {
        val dy = accumulator.take(scope, target, percent, deltaPx)
        if (dy == 0) return 0
        if (discrete) {
            startSmooth(scope, target, percent, dy)
        } else {
            // 新事件不是离散整格：先停掉旧目标的平滑余量，避免与即时滚动叠在一起
            stopSmoothing()
            RotaryEncoderSupport.scrollImmediately(target, dy)
        }
        return dy
    }

    private fun startSmooth(scope: Any?, target: View, percent: Int, dy: Int) {
        if ((smoother.hasPending() && !smoother.matches(scope, target, percent, dy)) ||
            (posted && postView?.get() !== target)
        ) {
            // 切换目标/作用域/方向/灵敏度时先移除旧视图上排队的动画帧，防止提前推进一帧或残留引用
            stopSmoothing()
        }
        smoother.add(scope, target, percent, dy)
        // 事件当帧立即走一步（零延迟跟手），不要等到下一帧才开始
        stepSmooth(target)
        if (smoother.hasPending()) scheduleFrame() else stopSmoothing()
    }

    private fun stepSmooth(target: View) {
        val direction = smoother.direction()
        if (direction == 0 || !RotaryEncoderSupport.canScrollDirection(target, direction)) {
            stopSmoothing()
            return
        }
        val step = smoother.nextStep()
        if (step == 0) {
            stopSmoothing()
            return
        }
        RotaryEncoderSupport.scrollImmediately(target, step)
        smoother.consume(step)
    }

    private fun scheduleFrame() {
        if (posted) return
        val target = smoother.target() as? View ?: return
        if (!target.isAttachedToWindow) return
        posted = true
        postView = WeakReference(target)
        target.postOnAnimation(frame)
    }

    /** 停止逐帧平滑并丢弃余量；不碰累积器。 */
    fun stopSmoothing() {
        smoother.reset()
        posted = false
        postView?.get()?.removeCallbacks(frame)
        postView = null
    }

    /** 上下文变化/生命周期清理：累积与平滑余量一起丢弃。 */
    fun reset() {
        accumulator.reset()
        stopSmoothing()
    }
}
