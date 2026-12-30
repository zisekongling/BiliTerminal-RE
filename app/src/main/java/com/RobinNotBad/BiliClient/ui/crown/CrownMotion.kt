package com.RobinNotBad.BiliClient.ui.crown

import com.RobinNotBad.BiliClient.ui.appearance.FocusPickerPolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import kotlin.math.abs

/** 一个窗口最多有一段未完成的旋转。没有补帧或延迟吸附，静默后只清余量。 */
internal class CrownMotion {
    enum class Action(val interval: Long) {
        SCROLL(0), MENU(FocusPickerPolicy.ROTARY_STEP_MIN_INTERVAL_MS), PAGE(350), VIDEO(60), IMAGE(60), VOLUME(100)
    }
    enum class Feedback { NONE, TICK, EDGE }

    private val pixels = RotaryScrollHelper.ScrollAccumulator()
    private var scope: Any? = null
    private var target: Any? = null
    private var plan: CrownPlan? = null
    private var device = 0L
    private var action = Action.SCROLL
    private var lastTime = -1L
    private var lastStep = -1L
    private var lastTick = -1L
    private var lastEdge = -1L
    private var edge = false
    private var distance = 0f
    private var direction = 0
    private var pending = 0f
    private var percent = 0

    fun reset() {
        target = null
        scope = null
        lastTime = -1L
        edge = false
        lastStep = -1L
        direction = 0
        clearCarry()
    }

    private fun clearCarry() {
        pixels.reset()
        pending = 0f
        distance = 0f
    }

    fun select(root: Any, view: Any, next: Action, settings: CrownPlan, source: Long, time: Long, sensitivity: Int) {
        if (target !== view || scope !== root || plan != settings || device != source ||
            action != next || percent != sensitivity || time < lastTime) {
            reset()
            target = view
            scope = root
            plan = settings
            device = source
            action = next
            percent = sensitivity
        } else if (time - lastTime > IDLE_MS) {
            clearCarry()
        }
        lastTime = time
    }

    /** 慢转保留不足一像素的输入。粗滚轮先限幅再乘灵敏度，避免大步在所有档都撞到一屏上限。 */
    fun displacement(axis: Float, unit: Float, height: Int, wheel: Boolean): Int {
        val current = plan ?: return 0
        if (!axis.isFinite() || axis == 0f || !unit.isFinite() || unit <= 0f || height <= 0 || percent <= 0 ||
            current.mode == CrownMode.SYSTEM) return 0
        val signed = if (current.reverse) axis else -axis
        val scale = if (current.mode == CrownMode.CUSTOM) CrownPlan.safeFactor(current.calibration) else 1f
        val bounded = if (wheel && current.compat) (signed * scale).coerceIn(-2f, 2f) / scale else signed
        val delta = (bounded * unit * current.scale * (percent / 100f)).coerceIn(-height.toFloat(), height.toFloat())
        return pixels.take(scope, target, percent, delta)
    }

    /** 离散操作按累计幅度触发，单个合并事件至多走一格；反向不受上一次冷却影响。 */
    fun step(axis: Float): Int {
        if (!axis.isFinite() || axis == 0f || percent <= 0) return 0
        val next = if (axis < 0) 1 else -1
        if (direction != next) {
            pending = 0f
            lastStep = -1L
            direction = next
        }
        val interval = if (action == Action.VOLUME && plan?.base == CrownProfile.XIAOMI) 80L else action.interval
        if (lastStep >= 0L && lastTime - lastStep < interval) return 0
        pending += (abs(axis) * percent / 100f).coerceAtMost(1f)
        if (pending < 1f) return 0
        pending -= 1f
        lastStep = lastTime
        return next
    }

    /** 只按实际位移反馈；持续顶住同一边界不补震，真正离开后才重新解锁。 */
    fun feedback(moved: Int, boundary: Boolean, spacing: Float = 1f): Feedback {
        if (plan?.haptics != true || plan?.mode == CrownMode.SYSTEM) return Feedback.NONE
        if (boundary) {
            distance = 0f
            if (edge && moved == 0) return Feedback.NONE
            edge = true
            if (!RotaryEventPolicy.shouldEmitHaptic(lastEdge, lastTime, 500L)) return Feedback.NONE
            lastEdge = lastTime
        } else {
            if (moved == 0) return Feedback.NONE
            edge = false
            distance += abs(moved.toFloat())
            if (distance < spacing) return Feedback.NONE
            distance %= spacing.coerceAtLeast(1f)
        }
        if (!RotaryEventPolicy.shouldEmitHaptic(lastTick, lastTime, 200L)) return Feedback.NONE
        lastTick = lastTime
        return if (boundary) Feedback.EDGE else Feedback.TICK
    }

    companion object {
        const val IDLE_MS = 180L
    }
}
