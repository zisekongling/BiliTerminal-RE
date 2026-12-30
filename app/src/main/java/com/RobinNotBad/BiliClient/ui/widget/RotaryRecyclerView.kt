package com.RobinNotBad.BiliClient.ui.widget

import com.RobinNotBad.BiliClient.ui.crown.CrownTargets
import com.RobinNotBad.BiliClient.ui.crown.CrownWindow
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.annotation.Keep
import com.RobinNotBad.BiliClient.util.PerformanceManager

/** 当前窗口统一分发表冠输入，保留圆屏布局与触摸行为。 */
class RotaryRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RoundRecyclerView(context, attrs, defStyleAttr) {
    // XML 的 android:maxHeight：RecyclerView 默认不解析该属性，构造时手动读取并在 onMeasure 收口
    private var maxHeight = Int.MAX_VALUE

    // 滚动位置指示器：长列表滑动时右侧出现 2dp 短条，900ms 常显、900~1400ms 线性淡出
    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val indicatorRect = RectF()
    private var indicatorTouchedAt = 0L
    private var indicatorWidthPx = 0
    private var indicatorMinHeightPx = 0
    private var indicatorMarginPx = 0

    // 仅评论阅读列表开启；避免普通列表以外的评论阅读位置在自动补焦时被拉回。
    internal var preserveReadingPositionOnRotary = false

    internal var canLoadNext: () -> Boolean = { false }
    internal var onRotaryEnd: (() -> Unit)? = null

    init {
        setItemViewCacheSize(PerformanceManager.getRecyclerViewCacheSize())
        initMaxHeight(attrs)
        initIndicator()
    }

    private fun initIndicator() {
        val density = resources.displayMetrics.density
        indicatorWidthPx = Math.max(1, Math.round(2f * density))
        indicatorMinHeightPx = Math.round(24f * density)
        indicatorMarginPx = Math.round(3f * density)
        indicatorPaint.color = ThemeAttrs.color(context, com.google.android.material.R.attr.colorOnSurface)
        indicatorPaint.style = Paint.Style.FILL
    }

    private fun initMaxHeight(attrs: AttributeSet?) {
        if (attrs == null) return
        // 缺省给 -1：该属性缺省时 getDimensionPixelSize 会拿到 0，直接采用会把列表压成 0 高
        val a = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.maxHeight))
        val xmlMax = a.getDimensionPixelSize(0, -1)
        a.recycle()
        if (xmlMax > 0) maxHeight = xmlMax
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        var resolvedHeightSpec = heightSpec
        if (maxHeight != Int.MAX_VALUE) {
            val hMode = MeasureSpec.getMode(heightSpec)
            val hSize = MeasureSpec.getSize(heightSpec)
            if (hMode == MeasureSpec.UNSPECIFIED) {
                resolvedHeightSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
            } else if (hSize > maxHeight) {
                resolvedHeightSpec = MeasureSpec.makeMeasureSpec(
                    maxHeight,
                    if (hMode == MeasureSpec.EXACTLY) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST
                )
            }
        }
        super.onMeasure(widthSpec, resolvedHeightSpec)
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        if (dy == 0) return
        indicatorTouchedAt = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        if (state == SCROLL_STATE_DRAGGING || state == SCROLL_STATE_SETTLING) {
            indicatorTouchedAt = SystemClock.uptimeMillis()
            invalidate()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        // 仅打开渐隐时仍需位置提示。整页与局部圆屏覆盖层各自负责自己的弧形条。
        if (indicatorTouchedAt == 0L || RoundChoiceListOverlay.owns(this) ||
            roundEdges?.hasArcScrollbar == true || isVerticalScrollBarEnabled) return
        val range = computeVerticalScrollRange()
        val extent = computeVerticalScrollExtent()
        if (range <= extent || extent <= 0) return

        val idle = SystemClock.uptimeMillis() - indicatorTouchedAt
        val alpha = when {
            idle < 900 -> 0x66
            idle < 1400 -> Math.round(0x66 * (1f - (idle - 900) / 500f))
            else -> return
        }
        if (alpha <= 0) return

        val height = height - paddingTop - paddingBottom
        if (height <= 0) return
        val thumbHeight = Math.max(
            indicatorMinHeightPx.toFloat(),
            height * extent.toFloat() / Math.max(1, range)
        )
        val offset = computeVerticalScrollOffset().coerceIn(0, range - extent)
        val travel = height - thumbHeight
        if (travel <= 0) return
        val top = paddingTop + travel * offset / Math.max(1, range - extent)
        val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) paddingLeft + indicatorMarginPx
            else width - paddingRight - indicatorMarginPx - indicatorWidthPx
        val right = left + indicatorWidthPx
        indicatorRect.set(left.toFloat(), top, right.toFloat(), top + thumbHeight)
        indicatorPaint.alpha = alpha
        val radius = indicatorWidthPx / 2f
        canvas.drawRoundRect(indicatorRect, radius, radius, indicatorPaint)
        if (idle < 1400) postInvalidateDelayed(50)
    }

    /** 自动接续页面表冠焦点时只选容器，不让某个列表子控件触发自动滚动。 */
    internal fun requestPageReadingFocus(): Boolean {
        if (hasFocus()) return true
        val previous = descendantFocusability
        return try {
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            requestFocus()
        } finally {
            descendantFocusability = previous
        }
    }

    /** 分页是否可接续；外部输入策略可查询不满一屏、但还有下一页的列表。 */
    @Keep
    fun canRequestRotaryPage(): Boolean =
        onRotaryEnd != null && hasWindowFocus() && isLaidOut && !isLayoutRequested &&
            !isComputingLayout && !hasPendingAdapterUpdates() && !CrownTargets.canMove(this, 1) &&
            (adapter?.itemCount ?: 0) > 0 && layoutManager?.canScrollVertically() == true &&
            CrownTargets.visible(this) && canLoadNext()

    /** 已经到底时再往下转没有 onScrolled 回调。只让当前、稳定、有数据的列表补发请求。
     * 外部输入策略同样走这一入口，复用页面自己的分页防重/结束判断。
     */
    @Keep
    fun requestRotaryPage(dy: Int): Boolean {
        val load = onRotaryEnd ?: return false
        if (dy <= 0 || !canRequestRotaryPage()) return false
        load()
        return true
    }

    // 独立窗口没有 Activity 入口时才补位。系统模式和普通鼠标继续走原生分发。
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        CrownWindow.fallback(this, event) || super.dispatchGenericMotionEvent(event)
}
