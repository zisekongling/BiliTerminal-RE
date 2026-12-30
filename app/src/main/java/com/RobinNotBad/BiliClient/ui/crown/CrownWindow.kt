package com.RobinNotBad.BiliClient.ui.crown

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import androidx.core.view.ViewConfigurationCompat
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.crown.CrownMotion.Action
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryNestedScrollView
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.ui.widget.RotaryScrollView
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage

/** 每个 Activity / 弹窗有且只有一个入口。窗口外没有全局队列，也不操作焦点。 */
@androidx.annotation.Keep
internal class CrownWindow(private val standalone: Boolean = false) {
    private val motion = CrownMotion()
    private var touching = false
    private var detected: CrownProfile? = null

    companion object {
        /** 没有窗口级入口的自定义窗口才允许控件补位。系统优先和编辑框的放行不能在子节点被截回。 */
        fun fallback(view: View, event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_SCROLL) return false
            val root = view.rootView
            val owner = root.getTag(R.id.tag_crown_window) as? CrownWindow
            if (owner != null && !owner.standalone) return false
            return (owner ?: CrownWindow(true)).dispatch(root, event) { it.scroll(view) }
        }
    }

    fun reset() {
        touching = false
        motion.reset()
    }

    fun touch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                motion.reset()
                touching = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touching = false
        }
    }

    fun dispatch(root: View, event: MotionEvent, draft: CrownPlan? = null,
                 handle: (CrownTurn) -> Boolean): Boolean {
        val axis = RotaryScrollHelper.crownAxis(event)
        if (axis == 0f) return false
        if (root.getTag(R.id.tag_crown_window) !== this) root.setTag(R.id.tag_crown_window, this)
        if (touching || !root.hasWindowFocus() || !root.isAttachedToWindow ||
            (root.context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true) {
            motion.reset()
            return true
        }
        if (draft == null && !CrownPreferences.enabled()) {
            motion.reset()
            // 普通列表交还系统。独立页面仍可阻止已关闭的动作穿透成系统调音、翻页等。
            return handle(CrownTurn(event, axis, motion, CrownPlan(mode = CrownMode.SYSTEM), active = false))
        }
        val device = detected ?: CrownPreferences.detected(root.context).also { detected = it }
        val plan = draft ?: CrownPreferences.load(device)
        return handle(CrownTurn(event, axis, motion, plan))
    }
}

/** 只存活于本次分发。调用方明确指定普通滚动、受限面板或一个离散动作。 */
internal class CrownTurn(
    private val event: MotionEvent,
    val axis: Float,
    private val motion: CrownMotion,
    val plan: CrownPlan,
    private val active: Boolean = true
) {
    val time = event.eventTime
    val device = (event.deviceId.toLong() shl 32) or (event.source.toLong() and 0xffffffffL)
    private val wheel = !event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER) &&
        (event.isFromSource(InputDevice.SOURCE_MOUSE) || event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE))

    fun block(): Boolean {
        motion.reset()
        return true
    }

    fun step(view: View, action: Action, enabled: Boolean = true, move: (Int) -> Boolean): Boolean {
        if (!enabled || !CrownTargets.visible(view)) return block()
        if (!active) return false
        val followsList = action == Action.MENU || action == Action.PAGE
        val sensitivity = if (followsList) RotaryScrollHelper.sensitivityPercent() else 100
        motion.select(view.rootView, view, action, plan, device, time, sensitivity)
        val direction = motion.step(if (action == Action.MENU && plan.reverse) -axis else axis)
        if (direction == 0) return true
        val changed = move(direction)
        tick(view, motion.feedback(if (changed) direction else 0, !changed))
        return true
    }

    /** 受限面板即使没有可滚内容也消费事件，不能穿透到播放器、音量或下面一页。 */
    fun scroll(scope: View, page: RotaryPage = RotaryPage.GENERAL, confined: Boolean = false,
               onMoved: ((Int) -> Unit)? = null): Boolean {
        if (!active && !confined) return false
        if (!CrownTargets.visible(scope)) return block()
        val focused = scope.findFocus()
        if (focused is EditText && focused.maxLines == 1 && CrownTargets.visible(focused)) {
            motion.reset()
            return false
        }
        if (plan.mode == CrownMode.SYSTEM && !confined) {
            motion.reset()
            return false
        }
        val direction = if ((axis < 0f) xor (plan.reverse && plan.mode != CrownMode.SYSTEM)) 1 else -1
        val view = CrownTargets.pick(scope, direction) ?: return block()
        if (view is RecyclerView && (view.isComputingLayout || view.scrollState == RecyclerView.SCROLL_STATE_DRAGGING)) {
            return block()
        }
        if (plan.mode == CrownMode.SYSTEM) {
            motion.reset()
            if (view is RotaryNestedScrollView) view.onUserScrollInteraction?.invoke()
            if (view is RecyclerView && onMoved != null) {
                onMoved(CrownTargets.measureScroll(view) { view.onGenericMotionEvent(event) })
            } else {
                val before = view.scrollY
                view.onGenericMotionEvent(event)
                onMoved?.invoke(view.scrollY - before)
            }
            return true
        }
        if (view is RotaryScrollView) {
            view.rotaryStepHandler?.let { handler ->
                return step(view, Action.MENU) {
                    val before = view.scrollY
                    handler(it) && before != view.scrollY
                }
            }
        }
        val tier = if (view is RecyclerView && (view.adapter is com.RobinNotBad.BiliClient.adapter.ReplyAdapter ||
                view is RotaryRecyclerView && view.preserveReadingPositionOnRotary)) RotaryPage.COMMENT else page
        val percent = RotaryScrollHelper.sensitivityPercent(tier)
        if (percent <= 0) return block()
        motion.select((focused as? EditText) ?: scope, view, Action.SCROLL, plan, device, time, percent)
        val context = view.context
        val density = view.resources.displayMetrics.density
        val factor = ViewConfigurationCompat.getScaledVerticalScrollFactor(ViewConfiguration.get(context), context)
        val unit = when {
            !factor.isFinite() || factor <= 0f -> 48f * density
            plan.compat && factor !in 8f * density..128f * density -> 48f * density
            else -> factor
        }
        // 旧通用滑动沿用双倍基准；品牌方案用自身手感。已校准的输入不再二次放大小轴。
        val base = if (plan.mode == CrownMode.AUTO && plan.base == CrownProfile.GENERIC && !wheel) 2f * unit else unit
        val value = if (plan.compat && !wheel && plan.mode != CrownMode.CUSTOM) {
            RotaryEventPolicy.compatScrollRatio(axis, 0f, event.action, event.source, Build.BRAND.orEmpty(),
                plan.base == CrownProfile.HUAWEI, Build.DEVICE.orEmpty())
        } else axis
        val viewport = (view.height - view.paddingTop - view.paddingBottom).takeIf { it > 0 } ?: view.height
        val dy = motion.displacement(value, base, viewport, wheel)
        if (dy == 0) return true
        if (view is RotaryNestedScrollView) view.onUserScrollInteraction?.invoke()
        val moved = if (view is EditText || CrownTargets.canMove(view, direction))
            CrownTargets.move(view, dy) else 0
        onMoved?.invoke(moved)
        // 已滚动时先让 onScrolled 正常加载。若已经到底或首屏过短，再走同一个分页防重入口。
        if (focused !is EditText && view is RotaryRecyclerView && view.requestRotaryPage(dy)) return true
        val edge = !CrownTargets.canMove(view, direction)
        val spacing = unit * plan.base.tickSpacing
        tick(view, motion.feedback(moved, edge, if (plan.base == CrownProfile.OPPO) maxOf(48f, spacing) else spacing))
        return true
    }

    private fun tick(view: View, feedback: CrownMotion.Feedback) {
        if (feedback == CrownMotion.Feedback.NONE || !view.isHapticFeedbackEnabled) return
        val effect = when {
            feedback == CrownMotion.Feedback.EDGE && Build.VERSION.SDK_INT >= 30 -> HapticFeedbackConstants.REJECT
            feedback == CrownMotion.Feedback.EDGE -> HapticFeedbackConstants.VIRTUAL_KEY
            Build.VERSION.SDK_INT >= 34 -> HapticFeedbackConstants.SEGMENT_TICK
            Build.VERSION.SDK_INT >= 21 -> HapticFeedbackConstants.CLOCK_TICK
            else -> HapticFeedbackConstants.VIRTUAL_KEY
        }
        view.performHapticFeedback(effect)
    }
}
