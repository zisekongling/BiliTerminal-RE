package com.RobinNotBad.BiliClient.util

import android.app.Activity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.widget.AbsListView
import android.widget.AbsSeekBar
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * 「非线性回弹动画」的执行层（开关 [SettingsKeys.UI_REBOUND_MOTION]，默认关闭）。
 *
 * 三处效果共用一条有阻尼弹簧曲线（[ReboundCurve.spring]）：
 * 1. **按压回弹**：手指按在可点击控件上时轻微缩小，松手（或滑走/取消）时带过冲弹回。
 * 2. **页面与弹窗入场**：内容根视图从略小（约 0.9）的尺寸弹到 1.0，中途冲过头再回落。
 * 3. **滚动越界回弹**：列表滚到顶/底还继续拖时跟手位移并逐渐吃力，松手后弹簧式回到原位。
 *
 * 实现上刻意不接管、不消费任何触摸事件：页面的按压与越界靠 [observe] 只读地旁听
 * Activity 收到的触摸事件（由 BaseActivity.dispatchTouchEvent 调用），命中判断只做坐标/类型检查；
 * 弹窗的条目与按钮则在 TerminalDialog 里挂 [directTouchListener]（返回 false，不抢点击）。
 * 开关关闭时什么都不做，不改变原有行为。
 */
object ReboundMotion {

    private const val TAG = "ReboundMotion"

    /** 按下时缩到原尺寸的多少。 */
    private const val PRESS_SCALE = 0.90f
    private const val PRESS_DOWN_MS = 70L
    private const val RELEASE_MS = 380L
    private const val ENTER_MS = 440L
    private const val DIALOG_ENTER_MS = 400L
    private const val ENTER_START_SCALE = 0.92f
    private const val DIALOG_START_SCALE = 0.90f
    private const val SCROLL_MAX_DP = 28f

    /** 按下的收缩用减速曲线，干脆利落，不弹。 */
    private val pressDownEasing = DecelerateInterpolator()
    /** 松开：阻尼比 0.35，过冲约 31% 的行程；频率 9，整个动画里来回一次多一点。 */
    private val pressReleaseEasing = SpringEasing(0.35f, 9f)
    private val enterEasing = SpringEasing(0.35f, 8.5f)
    /** 越界归位：阻尼比 0.45，过冲约 20%，不会弹得太夸张。 */
    private val scrollReleaseEasing = SpringEasing(0.45f, 9f)

    // ---------------- 按压（Activity 窗口） ----------------
    private var hostRef: WeakReference<Activity>? = null
    private var pressedRef: WeakReference<View>? = null
    private var pressStartX = 0f
    private var pressStartY = 0f
    private var pressSlop = 0
    private var pressAborted = false

    // ---------------- 滚动越界 ----------------
    /** 当前这次手势命中的滚动容器；松手后清空。 */
    private var scrollRef: WeakReference<View>? = null
    /** 松手后正在播放归位弹簧的容器（只用来在新手势按下时取消自己的动画）。 */
    private var bounceRef: WeakReference<View>? = null
    /** 目前累计的「超出边界」的原始手指位移（px，正 = 顶边往下拉，负 = 底边往上推）。 */
    private var scrollRaw = 0f
    private var scrollLastY = 0f
    private var scrollDownX = 0f
    private var scrollDownY = 0f
    private var scrollSlop = 0
    private var scrollTracking = false
    private var scrollMaxPx = 0f
    private var scrollSavedOverScroll = -1

    // ---------------- 入场 ----------------
    private var lastPageRoot: WeakReference<View>? = null

    /** 弹窗条目/按钮自己挂的按压观察（返回 false，事件照常走原点击流程）。 */
    private val directPressed: MutableSet<View> =
        Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    /** 开关当前是否打开（默认关闭）。 */
    @JvmStatic
    fun isEnabled(): Boolean = try {
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_REBOUND_MOTION, false)
    } catch (e: Exception) {
        false
    }

    // =====================================================================
    // Activity 窗口的统一入口
    // =====================================================================

    /**
     * 由 BaseActivity.dispatchTouchEvent 在把事件交给 super 之前调用。
     * 只读地观察，不修改事件、不改变返回值、不消费事件。
     */
    @JvmStatic
    fun observe(activity: Activity, ev: MotionEvent) {
        try {
            if (!isEnabled()) {
                resetIfActive(immediate = true)
                return
            }
            val action = ev.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                val host = hostRef?.get()
                if (host != null && host !== activity) resetAll(immediate = true)
                hostRef = WeakReference(activity)
                handlePressDown(activity, ev)
                handleScrollDown(activity, ev)
            } else {
                if (hostRef?.get() !== activity) return
                handlePress(ev)
                handleScroll(ev)
            }
        } catch (e: Exception) {
            Logu.w(TAG, "回弹动画异常，已复原：" + e.message)
            resetAll(immediate = true)
        }
    }

    /** 页面销毁时调用：取消本页还没走完的动画并清除引用，避免静态状态拖住旧视图。 */
    @JvmStatic
    fun cancel(activity: Activity) {
        if (hostRef?.get() === activity) {
            resetAll(immediate = true)
            hostRef = null
        }
    }

    // =====================================================================
    // 1. 按压回弹
    // =====================================================================

    private fun handlePressDown(activity: Activity, ev: MotionEvent) {
        val stale = pressedRef?.get()
        if (stale != null) {
            pressedRef = null
            stale.animate().cancel()
            stale.scaleX = 1f
            stale.scaleY = 1f
        }
        val decor = activity.window?.decorView as? ViewGroup ?: return
        if (decor.width <= 0 || decor.height <= 0) return
        val loc = IntArray(2)
        decor.getLocationOnScreen(loc)
        val target = findPressTarget(decor, ev.rawX - loc[0], ev.rawY - loc[1]) ?: return
        pressedRef = WeakReference(target)
        pressStartX = ev.rawX
        pressStartY = ev.rawY
        pressSlop = ViewConfiguration.get(activity).scaledTouchSlop
        pressAborted = false
        target.animate().cancel()
        target.animate()
            .scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
            .setDuration(PRESS_DOWN_MS)
            .setInterpolator(pressDownEasing)
            .start()
    }

    private fun handlePress(ev: MotionEvent) {
        val target = pressedRef?.get() ?: return
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (pressAborted) return
                val dx = ev.rawX - pressStartX
                val dy = ev.rawY - pressStartY
                if (dx * dx + dy * dy > pressSlop.toFloat() * pressSlop) {
                    pressAborted = true
                    releasePress(target)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releasePress(target)
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!pressAborted) {
                    pressAborted = true
                    releasePress(target)
                }
            }
        }
    }

    /** 松手：从当前比例弹回 1，途中略微超过 1 再落回。 */
    private fun releasePress(target: View) {
        if (pressedRef?.get() !== target) return
        pressedRef = null
        animateScaleBack(target)
    }

    private fun animateScaleBack(target: View) {
        // 已经离开窗口（弹窗关闭、页面销毁）就不必再动画，直接复位。
        if (target.windowToken == null) {
            target.animate().cancel()
            target.scaleX = 1f
            target.scaleY = 1f
            return
        }
        target.animate().cancel()
        target.animate()
            .scaleX(1f).scaleY(1f)
            .setDuration(RELEASE_MS)
            .setInterpolator(pressReleaseEasing)
            .withEndAction {
                target.scaleX = 1f
                target.scaleY = 1f
            }
            .start()
    }

    /**
     * 弹窗条目 / 按钮用的触摸监听。必须返回 false：只观察，不替控件处理按压与点击。
     * （Activity 的 [observe] 收不到 Dialog 自己窗口里的触摸，所以弹窗要单独挂这一层。）
     */
    @JvmField
    val directTouchListener: View.OnTouchListener = View.OnTouchListener { view, event ->
        try {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isEnabled() && view.isEnabled && view.isClickable) {
                        directPressed.add(view)
                        view.animate().cancel()
                        view.animate()
                            .scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                            .setDuration(PRESS_DOWN_MS)
                            .setInterpolator(pressDownEasing)
                            .start()
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (directPressed.contains(view) &&
                        (event.x < 0f || event.y < 0f || event.x > view.width || event.y > view.height)
                    ) {
                        directPressed.remove(view)
                        animateScaleBack(view)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    if (directPressed.remove(view)) animateScaleBack(view)
                }
            }
        } catch (e: Exception) {
            Logu.w(TAG, "弹窗按压回弹异常：" + e.message)
            directPressed.remove(view)
            view.animate().cancel()
            view.scaleX = 1f
            view.scaleY = 1f
        }
        false
    }

    // =====================================================================
    // 2. 页面 / 弹窗入场
    // =====================================================================

    /**
     * 页面内容入场。在 BaseActivity.onContentChanged 里调用：每次内容被 setContentView
     * （含 asyncInflate 的二次替换）都会换成一个新的根视图，每个根视图只播一次。
     */
    @JvmStatic
    fun animatePageEntrance(activity: Activity) {
        if (!isEnabled()) return
        try {
            val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
            if (content.childCount == 0) return
            val root = content.getChildAt(0) ?: return
            if (lastPageRoot?.get() === root) return
            lastPageRoot = WeakReference(root)
            root.scaleX = ENTER_START_SCALE
            root.scaleY = ENTER_START_SCALE
            // onCreate 里 setContentView 时视图还没 attach，post 到首次 attach 后、第一帧绘制前再启动。
            root.post {
                if (root.scaleX != ENTER_START_SCALE || root.scaleY != ENTER_START_SCALE) return@post
                root.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(ENTER_MS)
                    .setInterpolator(enterEasing)
                    .withEndAction {
                        root.scaleX = 1f
                        root.scaleY = 1f
                    }
                    .start()
            }
        } catch (e: Exception) {
            Logu.w(TAG, "页面入场回弹异常：" + e.message)
        }
    }

    /** 弹窗面板入场：由 TerminalDialog 在 onShow 里调用。 */
    @JvmStatic
    fun animateDialogEntrance(panel: View) {
        if (!isEnabled()) return
        try {
            panel.animate().cancel()
            panel.scaleX = DIALOG_START_SCALE
            panel.scaleY = DIALOG_START_SCALE
            panel.animate()
                .scaleX(1f).scaleY(1f)
                .setDuration(DIALOG_ENTER_MS)
                .setInterpolator(enterEasing)
                .withEndAction {
                    panel.scaleX = 1f
                    panel.scaleY = 1f
                }
                .start()
        } catch (e: Exception) {
            Logu.w(TAG, "弹窗入场回弹异常：" + e.message)
        }
    }

    // =====================================================================
    // 3. 滚动越界回弹
    // =====================================================================

    private fun handleScrollDown(activity: Activity, ev: MotionEvent) {
        val stale = scrollRef?.get()
        if (stale != null) endActiveScroll(stale, animate = false)

        val decor = activity.window?.decorView as? ViewGroup ?: return
        if (decor.width <= 0 || decor.height <= 0) return
        val loc = IntArray(2)
        decor.getLocationOnScreen(loc)
        val target = findScrollTarget(decor, ev.rawX - loc[0], ev.rawY - loc[1]) ?: return

        // 上一次松手的弹簧还没结束：先收掉，避免它跟这次的新拖动打架。
        val bouncing = bounceRef?.get()
        if (bouncing === target) {
            target.animate().cancel()
            target.translationY = 0f
        }
        bounceRef = null

        scrollRef = WeakReference(target)
        scrollRaw = 0f
        scrollDownX = ev.rawX
        scrollDownY = ev.rawY
        scrollLastY = ev.rawY
        scrollSlop = ViewConfiguration.get(activity).scaledTouchSlop
        scrollTracking = false
        scrollMaxPx = SCROLL_MAX_DP * activity.resources.displayMetrics.density
        if (target.translationY != 0f) {
            target.animate().cancel()
            target.translationY = 0f
        }
        // 关掉系统自带的 EdgeEffect 拉伸/光晕，只保留我们自己的跟随位移；松手后还原原值。
        scrollSavedOverScroll = target.overScrollMode
        target.overScrollMode = View.OVER_SCROLL_NEVER
    }

    private fun handleScroll(ev: MotionEvent) {
        val target = scrollRef?.get() ?: return
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!scrollTracking) {
                    val dx = abs(ev.rawX - scrollDownX)
                    val dy = abs(ev.rawY - scrollDownY)
                    if (dy > scrollSlop && dy > dx) scrollTracking = true
                    scrollLastY = ev.rawY
                    return
                }
                val dy = ev.rawY - scrollLastY
                scrollLastY = ev.rawY
                if (dy == 0f) return

                if (scrollRaw > 0f) {
                    scrollRaw = (scrollRaw + dy).coerceAtLeast(0f)
                } else if (scrollRaw < 0f) {
                    scrollRaw = (scrollRaw + dy).coerceAtMost(0f)
                } else if (dy > 0f && !canContinueScroll(target, -1)) {
                    scrollRaw = dy
                } else if (dy < 0f && !canContinueScroll(target, 1)) {
                    scrollRaw = dy
                }

                val raw = scrollRaw
                val damped = ReboundCurve.dampedDrag(abs(raw), scrollMaxPx)
                target.translationY = if (raw < 0f) -damped else damped
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN ->
                endActiveScroll(target, animate = true)
        }
    }

    private fun canContinueScroll(target: View, direction: Int): Boolean {
        if (target !is ScrollView) return target.canScrollVertically(direction)
        val child = target.getChildAt(0) ?: return false
        // ScrollView 的滚动条估算未计入底部 padding，满圆列表的留白处仍可正常滚动；
        // 只有到实际 scrollTo 的 clamp 端点才应开始回弹。
        return scrollViewHasRoom(direction, target.scrollY, child.height, target.height,
            target.paddingTop, target.paddingBottom)
    }

    /** 手势结束：还原原生越界模式；有位移就播归位弹簧，否则什么都不做。 */
    private fun endActiveScroll(target: View, animate: Boolean) {
        if (scrollRef?.get() !== target) return
        scrollRef = null
        restoreOverScroll(target)
        val hadOffset = scrollRaw != 0f || target.translationY != 0f
        scrollRaw = 0f
        if (!hadOffset) return
        if (!animate || target.windowToken == null) {
            target.animate().cancel()
            target.translationY = 0f
            return
        }
        bounceRef = WeakReference(target)
        target.animate()
            .translationY(0f)
            .setDuration(RELEASE_MS)
            .setInterpolator(scrollReleaseEasing)
            .withEndAction {
                target.translationY = 0f
                if (bounceRef?.get() === target) bounceRef = null
            }
            .start()
    }

    private fun restoreOverScroll(target: View) {
        if (scrollSavedOverScroll != -1) {
            target.overScrollMode = scrollSavedOverScroll
            scrollSavedOverScroll = -1
        }
    }

    // =====================================================================
    // 命中判断
    // =====================================================================

    /** 找到坐标下最深的可见子视图（坐标是 root 的本地坐标）。 */
    private fun findDeepest(group: ViewGroup, x: Float, y: Float): View? {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i) ?: continue
            if (child.visibility != View.VISIBLE) continue
            val cx = x + group.scrollX - child.x
            val cy = y + group.scrollY - child.y
            if (cx < 0f || cy < 0f || cx >= child.width || cy >= child.height) continue
            if (child is ViewGroup && child.childCount > 0) {
                val deeper = findDeepest(child, cx, cy)
                if (deeper != null) return deeper
            }
            return child
        }
        return null
    }

    /**
     * 从手指下的最深视图往上找「可点击且会让人想按一下」的祖先。
     * 跳过开关/滑块/输入框这类自己处理拖动的控件（继续往上找整行）；整屏大的可点击层不动画，免得整页抖。
     */
    private fun findPressTarget(root: ViewGroup, x: Float, y: Float): View? {
        var v: View? = findDeepest(root, x, y)
        while (v != null && v !== root) {
            if (v.isClickable && v.isEnabled && v.visibility == View.VISIBLE) {
                if (isExcludedPressTarget(v)) {
                    v = v.parent as? View
                    continue
                }
                if (isTooLargeForPress(v, root)) return null
                return v
            }
            v = v.parent as? View
        }
        return null
    }

    private fun isExcludedPressTarget(v: View): Boolean =
        v is CompoundButton || v is AbsSeekBar || v is EditText ||
            v is RecyclerView || v is AbsListView || v is ScrollView ||
            v is NestedScrollView || v is HorizontalScrollView

    private fun isTooLargeForPress(v: View, root: ViewGroup): Boolean {
        if (root.width <= 0 || root.height <= 0) return false
        return v.width >= root.width * 0.9f && v.height >= root.height * 0.8f
    }

    /** 从手指下的最深视图往上找最近的竖向滚动容器。 */
    private fun findScrollTarget(root: ViewGroup, x: Float, y: Float): View? {
        var v: View? = findDeepest(root, x, y)
        while (v != null && v !== root) {
            if (v.isEnabled && v.visibility == View.VISIBLE && isVerticalScrollContainer(v)) return v
            v = v.parent as? View
        }
        return null
    }

    private fun isVerticalScrollContainer(v: View): Boolean = when (v) {
        is RecyclerView -> v.layoutManager?.canScrollVertically() == true
        is NestedScrollView -> true
        is ScrollView -> true
        is AbsListView -> true
        else -> false
    }

    // =====================================================================
    // 复位
    // =====================================================================

    private fun resetIfActive(immediate: Boolean) {
        if (pressedRef?.get() != null || scrollRef?.get() != null ||
            bounceRef?.get() != null || scrollSavedOverScroll != -1
        ) {
            resetAll(immediate)
        }
    }

    private fun resetAll(immediate: Boolean) {
        pressedRef?.get()?.let { v ->
            v.animate().cancel()
            v.scaleX = 1f
            v.scaleY = 1f
        }
        pressedRef = null
        pressAborted = false

        val sc = scrollRef?.get()
        if (sc != null) {
            restoreOverScroll(sc)
            sc.animate().cancel()
            sc.translationY = 0f
        } else {
            scrollSavedOverScroll = -1
        }
        scrollRef = null
        scrollRaw = 0f

        val bounce = bounceRef?.get()
        if (bounce != null) {
            bounce.animate().cancel()
            bounce.translationY = 0f
        }
        bounceRef = null

        // 弹窗里正在按住的视图（若有）也一并复位。
        if (directPressed.isNotEmpty()) {
            val snapshot = ArrayList(directPressed)
            directPressed.clear()
            snapshot.forEach { v ->
                v.animate().cancel()
                v.scaleX = 1f
                v.scaleY = 1f
            }
        }
    }

    /** 有阻尼弹簧插值器：把线性时间映射成带过冲的进度。 */
    private class SpringEasing(
        private val damping: Float,
        private val frequency: Float
    ) : Interpolator {
        override fun getInterpolation(input: Float): Float =
            ReboundCurve.spring(input, damping, frequency)
    }
}


/** 与原生 ScrollView.scrollTo 的实际滚动范围一致，便于 JVM 验证。 */
internal fun scrollViewHasRoom(direction: Int, scrollY: Int, childHeight: Int, height: Int,
                               paddingTop: Int, paddingBottom: Int): Boolean {
    if (height <= 0 || childHeight <= 0) return false
    if (direction < 0) return scrollY > 0
    if (direction == 0) return false
    val maxScroll = (childHeight.toLong() - height + paddingTop + paddingBottom).coerceAtLeast(0L)
    return scrollY < maxScroll
}
