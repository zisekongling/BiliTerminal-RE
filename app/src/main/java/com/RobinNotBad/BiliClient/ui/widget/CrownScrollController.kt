package com.RobinNotBad.BiliClient.ui.widget

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.viewpager.widget.ViewPager

/**
 * 表冠的**Activity 顶层分发控制器**（路由层）。
 *
 * 旧实现依赖控件级监听 + DecorView 兜底，事件能不能到取决于焦点落在谁身上，搜索框/开关/顶栏
 * 按钮抢到焦点就失灵。这里按文档改成「在 Activity 最外层统一拦截，主动在视图树里找当前可滚
 * 容器」，一个事件只给一个消费者，命中即 `return true`，不再交给 `super` 分发。
 *
 * 优先级：
 * 1. 非表冠事件 / 开关关闭 / 兼容档 → 立刻 `return false`，完全交还旧链路（系统优先 + 补位、
 *    滚轮来源的兼容兜底都保留在 [RotaryEncoderSupport]）；
 * 2. 单行输入框持焦 → 不抢输入法焦点，交还 `super`（设置页数值输入框自己挂的监听器仍能收到）；
 * 3. 多行输入框持焦 → 只滚输入框自身或祖先链上的滚动容器，不滚无关列表；
 * 4. 普通页面 → 焦点所在祖先链优先找可滚容器，找不到再在作用域内深度优先找；
 * 5. 没目标 → 调边界钩子（翻页/加载更多），事件仍吞掉避免系统二次滚动。
 *
 * 只接管标准编码器来源（`SOURCE_ROTARY_ENCODER`）的事件；ROM 报成鼠标滚轮的来源（OPPO 等）
 * 继续走 [RotaryEncoderSupport] 里为它们单独调教过的兼容/补位路径，避免推翻真机结论。
 */
internal class CrownScrollController {

    private var activeScope: View? = null
    private var engaged = false

    /**
     * @param root 扫描起点（通常是 DecorView 或页面作用域根）
     * @param scopeRoot 当前页面允许路由的子树；null 表示用 [root]
     * @param onBoundary 到达边界/无目标时的回调（direction > 0 = 看后续内容）
     * @return true = 已消费（调用方直接 return true，不再 super 分发）
     */
    fun dispatch(
        root: View,
        event: MotionEvent,
        scopeRoot: View?,
        onBoundary: ((View, Int) -> Unit)?
    ): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_SCROLL ||
            CrownSourcePolicy.kindOf(event.action, event.source) != CrownSourcePolicy.ENCODER ||
            !RotaryEncoderSupport.isEnabled() || RotaryEncoderSupport.isCompatMode()
        ) {
            // 非表冠 / 开关关闭 / 兼容档：不碰共享执行器（旧路径可能马上要用它），
            // 只在本控制器之前确实接管过的情况下清掉自己的余量。
            if (engaged) reset()
            return false
        }

        val scope = scopeRoot ?: root
        if (activeScope !== null && activeScope !== scope) {
            // 作用域变化（详情页切 tab 等）：立刻丢弃上一页的平滑余量
            CrownScrollEngine.stopSmoothing()
        }
        activeScope = scope

        val focused = root.findFocus()
        // 单行输入框：不抢焦点，交给系统/输入框自己处理
        if (focused is EditText && focused.maxLines == 1) {
            reset()
            return false
        }

        val axis = CrownInputPolicy.axisValue(
            event.getAxisValue(MotionEvent.AXIS_SCROLL),
            event.getAxisValue(MotionEvent.AXIS_VSCROLL),
            event.getAxisValue(MotionEvent.AXIS_HSCROLL),
            event.getAxisValue(MotionEvent.AXIS_WHEEL)
        )
        if (axis == 0f) {
            reset()
            return true
        }
        // axis > 0 回看前面（dy < 0），axis < 0 看后续内容（dy > 0），与 Android 原生滚轮一致
        val direction = if (axis > 0f) -1 else 1

        val target = if (focused is EditText) {
            findEditorScrollTarget(scope, focused, direction)
        } else {
            findScrollTarget(scope, focused, direction)
        }
        if (target == null) {
            // 到边界：触发页面翻页/加载钩子；不走平滑，不延迟一帧
            if (focused !is EditText) onBoundary?.invoke(scope, direction)
            reset()
            return true
        }
        RotaryOverlay.observe(target)

        val multiple = RotaryEncoderSupport.targetSensitivity(target)
        if (multiple <= 0f) {
            reset()
            return true
        }
        val percent = RotaryEncoderSupport.crownPercentFor(target)
        val factor = RotaryEncoderSupport.verticalScrollFactorOf(target)
        val viewport = target.height - target.paddingTop - target.paddingBottom
        var delta = CrownInputPolicy.deltaPx(
            axis, factor, RotaryEncoderSupport.inputScrollScaleValue(), multiple
        )
        if (delta != 0f && viewport > 0) {
            delta = delta.coerceIn(-viewport.toFloat(), viewport.toFloat())
        }
        val discrete = CrownInputPolicy.shouldFrameSmooth(
            event.device != null,
            event.isFromSource(CrownInputPolicy.SOURCE_ROTARY_ENCODER),
            axis
        )
        // 返回值 0 表示仍在亚像素累积：不滚动，但事件照样吞掉，别让同一格落到别的消费者
        engaged = true
        CrownScrollEngine.scroll(scope, target, percent, delta, discrete)
        return true
    }

    /** 生命周期/触摸/失焦清理：累积与平滑余量一起丢弃，避免残留像素在切页后补滚。 */
    fun reset() {
        CrownScrollEngine.reset()
        activeScope = null
        engaged = false
    }

    // ==================== 目标查找 ====================

    /**
     * 焦点优先：从焦点视图沿祖先链找第一个沿 [direction] 还能滚的容器；
     * 焦点不在滚动容器里时，在 [scope] 内深度优先找第一个可滚容器。
     */
    private fun findScrollTarget(scope: View, focused: View?, direction: Int): View? {
        var v: View? = focused
        while (v != null && v !== scope) {
            if (v is EditText) return null
            if (!RotaryEncoderSupport.isInsideOffscreenPagerPage(v) &&
                RotaryEncoderSupport.canScrollDirection(v, direction)
            ) {
                return v
            }
            v = v.parent as? View
        }
        return findFirstScrollable(scope, direction)
    }

    /**
     * 多行输入框：优先滚输入框自身，其次沿祖先链找滚动容器；不滚无关列表、不触发翻页。
     */
    private fun findEditorScrollTarget(scope: View, editor: EditText, direction: Int): View? {
        if (editor.width > 0 && editor.height > 0 && canEditorScroll(editor, direction)) {
            return editor
        }
        var v: View = editor
        while (v !== scope) {
            v = v.parent as? View ?: return null
            if (RotaryEncoderSupport.canScrollDirection(v, direction)) return v
        }
        return null
    }

    private fun canEditorScroll(editor: EditText, direction: Int): Boolean {
        val layout = editor.layout ?: return false
        val viewport = editor.height - editor.compoundPaddingTop - editor.compoundPaddingBottom
        val max = Math.max(0, layout.height - viewport)
        return if (direction < 0) editor.scrollY > 0 else editor.scrollY < max
    }

    /**
     * 深度优先找第一个可见且沿 [direction] 可滚的容器；ViewPager 只进当前页，
     * 离屏页始终 attached + VISIBLE，不能把事件交给用户看不见的那一页（反馈 #228）。
     */
    private fun findFirstScrollable(view: View, direction: Int): View? {
        if (view.visibility != View.VISIBLE || !view.isShown) return null
        if (view is ViewPager) {
            val currentItem = view.currentItem
            if (currentItem < 0 || currentItem >= view.childCount) return null
            val current = view.getChildAt(currentItem)
            return if (current != null) findFirstScrollable(current, direction) else null
        }
        if (view is EditText) return null
        if (RotaryEncoderSupport.canScrollDirection(view, direction)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i) ?: continue
                findFirstScrollable(child, direction)?.let { return it }
            }
        }
        return null
    }
}
