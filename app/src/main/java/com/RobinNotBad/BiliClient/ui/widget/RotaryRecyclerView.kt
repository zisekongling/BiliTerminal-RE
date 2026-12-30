package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import com.RobinNotBad.BiliClient.util.PerformanceManager

/** 保留圆屏布局，表冠处理见 [RotaryEncoderSupport]。 */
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

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (com.RobinNotBad.BiliClient.util.OptionalFeatures.dispatchOptionalMotion(rootView, event)) return true
        // 自己是 ViewPager 离屏页里的控件时不接这一格（反馈 #228）。焦点会留在切走的那一页上，
        // 编码器事件顺着旧焦点路径先落到这里；拦不住的话下面的 `super`（RecyclerView 本身就认
        // 表冠源）照样会滚，用户看到的是「当前页纹丝不动、看不见的那页在后台滚」。让路之后
        // 事件冒泡到 DecorView 兜底，由它按当前页重新选目标（见 isOffscreenPageWidget 的注释）。
        if (RotaryEncoderSupport.isOffscreenPageWidget(this)) return false
        if (RotaryEncoderSupport.isSystemFirstMode()) {
            return RotaryEncoderSupport.handleSystemFirst(
                this, event,
                RotaryEncoderSupport.sensitivityOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_LIST, this),
                // 横竖两个方向都算「框架动过」：横向列表（直播、播放器分组条等）在框架路径里
                // 走的是 canScrollHorizontally 分支，只看竖直偏移会把「已经滚过」误判成「没动」。
                // 这个带符号差值是框架实际滚了多少像素，26.11.09 起还要拿来抵扣补位距离
                // （框架滚不够时补足差额，修反馈 #132）。
                { computeVerticalScrollOffset() + computeHorizontalScrollOffset() },
                { super.onGenericMotionEvent(event) }
            ) { smoothScrollBy(0, it) }
        }
        if (RotaryEncoderSupport.handle(
                this, event,
                RotaryEncoderSupport.multipleOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_LIST, this),
                requestFocus = true
            ) { smoothScrollBy(0, it) }
        ) return true
        return super.onGenericMotionEvent(event)
    }
}
