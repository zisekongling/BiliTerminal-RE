package com.RobinNotBad.BiliClient.ui.widget

import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.round

/**
 * 表冠输入的**纯状态机层**：与 Android 视图无关，全部可直接进纯 JVM 单测。
 *
 * 分层沿用 docs 里的「输入归一化 → 语义路由 → 执行器 → 配置/生命周期」四层：
 * 1. [CrownInputPolicy]：识别来源、选轴、离散整格判定、像素换算的判据；
 * 2. [CrownAccumulator]：亚像素累积，小数像素跨事件凑成整数像素再滚；
 * 3. [CrownSmoother]：离散整格输入的逐帧平滑（首帧走一半，之后每帧追剩余的一半）；
 * 4. [CrownSteps] / [CrownTarget]：音量、槽位、菜单这类离散语义的整步消费与鼠标式限速。
 *
 * 为什么单独成文件而不是塞进 [RotaryEncoderSupport]：这些状态机不碰 View、不读设置，
 * 语义（方向、归属、上限、守恒）能先用单测钉死。既有实现里的 `SOURCE_ROTARY_ENCODER`
 * 位判断、滚轮来源放宽（[CrownSourcePolicy]）与兼容档都保留，这一层只补文档要求的新算法。
 *
 * 注：[isCrownDeviceName]、[isRotaryEventSource]、[isMouseStyleRotaryEvent] 目前只是
 * 参考策略与单测用例，实际来源分类仍由 [CrownSourcePolicy] 的位判断负责；后续若接线路由层，
 * 需要同步评估 OPPO 鼠标式表冠的兼容档行为。
 */
object CrownInputPolicy {

    /** `InputDevice.SOURCE_ROTARY_ENCODER`（0x00400000 | SOURCE_CLASS_NONE）。 */
    const val SOURCE_ROTARY_ENCODER = 0x00400000

    /** `InputDevice.SOURCE_CLASS_POINTER`：老式/指针类来源的 class 位。 */
    const val SOURCE_CLASS_POINTER = 0x00000002

    /** `InputDevice.SOURCE_MOUSE`（pointer 类 | bit 13）。 */
    const val SOURCE_MOUSE = 0x00002002

    /** `InputDevice.SOURCE_TOUCHSCREEN`（pointer 类 | bit 12）。 */
    const val SOURCE_TOUCHSCREEN = 0x00001002

    /**
     * 设备名是否明确标着表冠/表圈。
     *
     * 只用于「放宽」分支：真实蓝牙鼠标名（`Bluetooth mouse`）不含这些关键词，
     * 因此不会被当成表冠；OPPO 的 `oplus_crown`、三星的 `bezel` 能命中。
     */
    fun isCrownDeviceName(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        return n.contains("crown") || n.contains("rotary") ||
                n.contains("bezel") || n.contains("表冠")
    }

    /**
     * 按优先级取第一个非零且有限的轴值：`AXIS_SCROLL` → `AXIS_VSCROLL` →
     * `AXIS_HSCROLL` → `AXIS_WHEEL`。
     *
     * 只读 `AXIS_SCROLL` 时，把量放在 `AXIS_VSCROLL` / `AXIS_HSCROLL` 的 ROM 会恒算出 0；
     * 这里把回退顺序收敛成一个纯函数，所有入口共用同一口径。
     */
    fun axisValue(
        axisScroll: Float,
        axisVScroll: Float,
        axisHScroll: Float = 0f,
        axisWheel: Float = 0f
    ): Float {
        if (isUsable(axisScroll)) return axisScroll
        if (isUsable(axisVScroll)) return axisVScroll
        if (isUsable(axisHScroll)) return axisHScroll
        if (isUsable(axisWheel)) return axisWheel
        return 0f
    }

    private fun isUsable(v: Float): Boolean = v != 0f && !v.isNaN() && !v.isInfinite()

    /**
     * 指针类/未知来源的兜底：非鼠标、非触屏、轴值非零，且属于 pointer class 或 source == 0。
     *
     * 真正的鼠标（`fromMouse`）与触屏（`fromTouch`）必须排除，否则普通蓝牙鼠标会被抢成表冠。
     */
    fun isRotaryEventSource(
        source: Int,
        axis: Float,
        fromMouse: Boolean,
        fromTouch: Boolean
    ): Boolean {
        if ((source and SOURCE_ROTARY_ENCODER) != 0) return true
        return !fromMouse && !fromTouch && isUsable(axis) &&
                ((source and SOURCE_CLASS_POINTER) != 0 || source == 0)
    }

    /**
     * OPPO ColorOS Watch 等把表冠报成鼠标滚轮的形态：
     * 非触屏、同时带 `SOURCE_MOUSE` 两位、没有 `ROTARY` 位、单指、轴值非零且有限。
     *
     * 它只应在设备名命中 [isCrownDeviceName] 时使用——仅凭 `SOURCE_MOUSE` 无法区分
     * 真正的蓝牙鼠标与上报成鼠标的表冠。
     */
    fun isMouseStyleRotaryEvent(
        source: Int,
        axis: Float,
        pointerCount: Int,
        fromTouch: Boolean
    ): Boolean {
        if (fromTouch) return false
        if ((source and SOURCE_MOUSE) != SOURCE_MOUSE) return false
        if ((source and SOURCE_ROTARY_ENCODER) != 0) return false
        if (pointerCount != 1) return false
        return isUsable(axis)
    }

    /**
     * 是否是值得逐帧平滑的**离散整格**轴值。
     *
     * 判据：`abs >= 0.5` 且与最近整数的差 `<= 0.05`。
     * - `±1 / ±2` → true（物理分度表圈每格一个整数事件）；
     * - `0.125 / -0.25 / 0.5` → false（连续小数流 / 半格不算整格）；
     * - `0 / NaN / ∞` → false。
     */
    fun isDiscreteDetentAxis(axis: Float): Boolean {
        if (axis.isNaN() || axis.isInfinite()) return false
        val a = abs(axis)
        return a >= 0.5f && abs(a - round(a)) <= 0.05f
    }

    /**
     * 逐帧平滑的三重门槛（缺一不可）：
     * 真实输入设备（非合成事件）+ 标准 `SOURCE_ROTARY_ENCODER` 来源 + 离散整格轴值。
     *
     * 小数连续流本身已经跟手，再摊帧只会加拖尾；OPPO 鼠标式与测试合成事件
     * （`getDevice() == null`）必须保持即时，保证手感与断言确定性。
     */
    fun shouldFrameSmooth(hasDevice: Boolean, fromRotaryEncoder: Boolean, axis: Float): Boolean =
        hasDevice && fromRotaryEncoder && isDiscreteDetentAxis(axis)

    /**
     * 像素换算，**返回 float 不取整**：`-axis × factor × scale × sensitivity`。
     *
     * 这里不直接 `roundToInt`——小数像素要交给 [CrownAccumulator] 跨事件累积，
     * 否则轻转或低灵敏度时每格都被四舍五入吞成 0。
     */
    fun deltaPx(axis: Float, scrollFactor: Float, scale: Float, sensitivity: Float): Float {
        if (!isUsable(axis) || !isUsable(scrollFactor) || !isUsable(sensitivity)) return 0f
        val s = if (isUsable(scale)) scale else 1f
        return -axis * scrollFactor * s * sensitivity
    }
}

/**
 * 亚像素累积器：把多事件的 float 像素余量累积成整数像素，避免小轴值被每事件取整吞掉。
 *
 * 归属四元组 `(scope, target, direction, percent)`：任一变化立即丢弃旧余量，
 * 防止上一页/上一个目标/反向旋转留下的零点几像素「补」到下一次滚动里。
 */
class CrownAccumulator {
    private var scope: WeakReference<Any>? = null
    private var target: WeakReference<Any>? = null
    private var direction = 0
    private var percent = 0
    private var remainder = 0f

    fun reset() {
        scope = null
        target = null
        direction = 0
        percent = 0
        remainder = 0f
    }

    /**
     * 吃进本次小数像素 [deltaPx]，返回这次该真正滚动的整数像素。
     *
     * @return 可为 0；调用方在 0 时仍应吞掉事件（不滚动，但别让同一格再落到别的消费者）
     */
    fun take(scope: Any?, target: Any?, percent: Int, deltaPx: Float): Int {
        if (scope == null || target == null || deltaPx == 0f ||
            deltaPx.isNaN() || deltaPx.isInfinite()
        ) {
            reset()
            return 0
        }
        val dir = if (deltaPx > 0f) 1 else -1
        if (this.scope?.get() !== scope || this.target?.get() !== target ||
            this.direction != dir || this.percent != percent
        ) {
            remainder = 0f
            this.scope = WeakReference(scope)
            this.target = WeakReference(target)
            this.direction = dir
            this.percent = percent
        }
        val total = deltaPx + remainder
        // 对称取整：Java 的 Math.round 对负数是向正无穷舍入，正负必须手动对称处理
        var rounded = if (total >= 0f) Math.round(total) else -Math.round(-total)
        // 绝不应用与本次脉冲方向相反的像素；把余量留着等下一次同向脉冲再凑整
        if (signOf(rounded) != dir) rounded = 0
        remainder = total - rounded
        return rounded
    }

    internal fun remainder(): Float = remainder
}

/**
 * 离散整格表圈的逐帧平滑器。
 *
 * 物理分度表圈（如 24 格/圈）每格只发一个整数事件，直接整格 `scrollBy` 观感是「一格一跳」。
 * 这里把一格像素量存成 `pending`：事件当帧先走约 50%（首帧零延迟），之后每帧追剩余量的 50%，
 * 19px 约 5 帧走完，总位移精确守恒。
 *
 * 连续同向事件只累加 `pending`，**不重置进度、不重启动画**；方向/目标/灵敏度/作用域变化才丢弃余量。
 */
class CrownSmoother(
    private val follow: Float = FOLLOW,
    private val maxPendingPx: Float = MAX_PENDING_PX
) {
    private var scope: WeakReference<Any>? = null
    private var target: WeakReference<Any>? = null
    private var percent = 0
    private var direction = 0
    private var pending = 0f

    fun reset() {
        scope = null
        target = null
        percent = 0
        direction = 0
        pending = 0f
    }

    fun scope(): Any? = scope?.get()
    fun target(): Any? = target?.get()
    fun direction(): Int = direction
    fun pending(): Float = pending
    fun hasPending(): Boolean = abs(pending) >= 1f

    /** 新事件是否归属同一平滑上下文（同作用域、同目标、同灵敏度档位、同方向）。 */
    fun matches(scope: Any?, target: Any?, percent: Int, deltaPx: Int): Boolean {
        if (scope == null || target == null || deltaPx == 0) return false
        val dir = if (deltaPx > 0) 1 else -1
        return this.scope?.get() === scope &&
            this.target?.get() === target &&
            this.percent == percent &&
            direction == dir
    }

    /** 累加本次事件的整数像素量；返回是否仍有待滚量。 */
    fun add(scope: Any?, target: Any?, percent: Int, deltaPx: Int): Boolean {
        if (scope == null || target == null || deltaPx == 0) {
            reset()
            return false
        }
        val dir = if (deltaPx > 0) 1 else -1
        if (this.scope?.get() !== scope || this.target?.get() !== target ||
            this.percent != percent || direction != dir
        ) {
            pending = 0f
            this.scope = WeakReference(scope)
            this.target = WeakReference(target)
            this.percent = percent
            direction = dir
        }
        pending = (pending + deltaPx).coerceIn(-maxPendingPx, maxPendingPx)
        return hasPending()
    }

    /** 本帧应滚动的像素（带方向）；返回 0 表示没有待滚量。 */
    fun nextStep(): Int {
        if (!hasPending() || direction == 0) return 0
        var magnitude = Math.round(abs(pending) * follow)
        if (magnitude < 1) magnitude = 1
        val maxMagnitude = abs(pending).toInt()
        if (magnitude > maxMagnitude) magnitude = maxMagnitude
        return direction * magnitude
    }

    /** 扣减本帧已滚动量；余量不足 1 像素时归零。方向不符视为异常并清空。 */
    fun consume(applied: Int) {
        if (applied == 0 || signOf(applied) != direction) {
            pending = 0f
            return
        }
        pending -= applied
        if (abs(pending) < 1f) pending = 0f
    }

    companion object {
        /** 每帧追赶剩余量的比例（0.5 = 每帧走一半，约 5 帧收尾）。 */
        const val FOLLOW = 0.5f

        /** 待滚像素上限，防止异常爆发事件堆积出很长的收尾动画。 */
        const val MAX_PENDING_PX = 480f
    }
}

/** 离散语义的鼠标式限速档位。 */
enum class CrownTarget(val mouseStepIntervalMs: Long) {
    /** 列表、菜单、面板、歌词、更多页。 */
    LIST(45L),

    /** 系统音量、增益输入框。 */
    VOLUME(120L)
}

/**
 * 离散步进器：把连续小数轴值（或灵敏度缩放后的值）累积成整数步。
 *
 * - 向零截断，正负对称；未满一步的余量留在内部跨事件累积；
 * - 鼠标式表冠单次最多一步（`delta` 夹到 `[-1, 1]`），且间隔不足 [CrownTarget.mouseStepIntervalMs]
 *   时返回 0——**多余的步数直接丢弃、不补发**，避免一次爆发连跳好几档；
 * - 真实旋转编码器不限速，只按灵敏度折算累积。
 */
class CrownSteps(private val mouseStepIntervalMs: Long) {
    private var remainder = 0f
    private var lastMouseStepMs = -1L

    fun reset() {
        remainder = 0f
        lastMouseStepMs = -1L
    }

    /**
     * @param axis 原始轴值
     * @param sensitivity 灵敏度倍率（如 1.0、0.7、1.5）
     * @param mouseStyle 是否鼠标式上报表冠（OPPO 等）
     * @param eventTimeMs 事件时间戳（统一用 `event.eventTime`，别混用别的时钟）
     * @return 本次应执行的整数步；0 表示不动作
     */
    fun take(axis: Float, sensitivity: Float, mouseStyle: Boolean, eventTimeMs: Long): Int {
        if (axis.isNaN() || axis.isInfinite() || sensitivity.isNaN() || sensitivity.isInfinite()) return 0
        val scaled = axis * sensitivity
        val delta = if (mouseStyle) scaled.coerceIn(-1f, 1f) else scaled

        remainder += delta
        val steps = (remainder / 1f).toInt() // 向零截断
        remainder -= steps.toFloat()

        if (!mouseStyle || steps == 0) return steps
        if (lastMouseStepMs >= 0L && eventTimeMs - lastMouseStepMs < mouseStepIntervalMs) return 0
        lastMouseStepMs = eventTimeMs
        return steps
    }
}

private fun signOf(v: Int): Int = when {
    v > 0 -> 1
    v < 0 -> -1
    else -> 0
}
