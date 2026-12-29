package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.annotation.Keep
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper

/**
 * 支持表冠滚动的 `RecyclerView`。
 *
 * 滚动逻辑、即时 `scrollBy(0, dy)` 手感、`android:maxHeight` 支持与右侧 2dp 圆角滚动位置
 * 指示器对齐 cyq114514/Re-BiliTerminal；保留 [RoundRecyclerView] 基类及本仓独有的
 * [preserveReadingPositionOnRotary] / [requestPageReadingFocus] / [canLoadNext] /
 * [onRotaryEnd] / [requestNextPage] 属性与方法。
 */
class RotaryRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RoundRecyclerView(context, attrs, defStyleAttr) {
    private var scrollMultiple = 0f
    private var rotaryEnabled = false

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
        indicatorPaint.color = 0x66EBE0E2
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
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
        val offset = computeVerticalScrollOffset()
        val travel = height - thumbHeight
        val top = paddingTop + travel * offset / Math.max(1, range - extent)
        val right = width - paddingRight - indicatorMarginPx
        val left = right - indicatorWidthPx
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
        onRotaryEnd != null && canLoadNext() && isShown && hasWindowFocus() && isLaidOut &&
            !isComputingLayout && !hasPendingAdapterUpdates() && !canScrollVertically(1) &&
            (adapter?.itemCount ?: 0) > 0 && layoutManager?.canScrollVertically() == true &&
            getGlobalVisibleRect(Rect())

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

    internal fun requestNextPage(dy: Int): Boolean = requestRotaryPage(dy)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (OptionalFeatures.dispatchOptionalMotion(rootView, event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        initRotaryScroll()
    }

    private fun initRotaryScroll() {
        rotaryEnabled = RotaryScrollHelper.isRotaryEnabled(context)
        scrollMultiple = RotaryScrollHelper.scrollMultiplierForContext(context)

        if (rotaryEnabled) {
            setOnGenericMotionListener { _, ev ->
                if (RotaryScrollHelper.isRotaryScroll(ev)) {
                    val dy = Math.round(
                        RotaryScrollHelper.rotaryDeltaPx(ev, context, scrollMultiple)
                    )
                    if (dy != 0) scrollBy(0, dy)
                    ensureRotaryFocus()
                    return@setOnGenericMotionListener true
                }
                false
            }
        }
    }

    /**
     * 表冠事件路由到持有焦点的视图，所以滚动时焦点要落在本容器上。但正在输入（EditText 持焦）
     * 或评论阅读保持位置时不能抢。
     */
    private fun ensureRotaryFocus() {
        if (preserveReadingPositionOnRotary) return
        val focused: View? = rootView?.findFocus()
        if (focused === this || focused is EditText) return
        requestFocus()
    }
}
