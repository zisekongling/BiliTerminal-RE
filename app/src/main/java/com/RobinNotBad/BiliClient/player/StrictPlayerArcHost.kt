package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.view.ScreenBand

/** 布局与点击共用真实的子控件和原生横滑视口，没有按钮镜像、触摸转发或绘图层。 */
class StrictPlayerArcHost(context: Context, attrs: AttributeSet) : RelativeLayout(context, attrs) {
    private lateinit var rail: StrictPlayerArcScroll
    private lateinit var row: StrictPlayerArcRow
    private val xy = IntArray(2)
    private var arc: StrictPlayerArc? = null

    override fun onFinishInflate() {
        super.onFinishInflate()
        rail = findViewById(R.id.bottom_scroll)
        row = findViewById(R.id.bottom_row)
    }

    internal fun configure(value: StrictPlayerArc?) {
        if (value == arc) return
        arc = value
        if (value != null) {
            // 从旧校准/方形布局切来时，清掉旧几何留在祖先上的 padding。
            resetAncestorBands()
            ScreenBand.reset(this)
            ScreenBand.exempt(this)
        } else ScreenBand.releaseExemption(this)
        row.arc = value
        row.requestLayout()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (arc != null && visibility == VISIBLE) {
            // 自动收起时底栏是 GONE：通用 band 可能临时落到了它的祖先。
            resetAncestorBands()
        }
    }

    private fun resetAncestorBands() {
        val bar = parent as? View ?: return
        ScreenBand.reset(bar)
        (bar.parent as? View)?.let { ScreenBand.reset(it) }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val shape = arc
        if (shape == null || rail.measuredHeight <= 0) {
            super.onLayout(changed, l, t, r, b)
            return
        }
        // 不能先把 rail 布成整屏宽再缩回来：那会在每次重排时强制钳掉已经滚到末端的 scrollX。
        getLocationOnScreen(xy)
        val top = paddingTop
        val bottom = top + rail.measuredHeight
        val span = shape.viewport(row.rise, xy[1] + top, xy[1] + bottom,
            xy[0] + paddingLeft, xy[0] + width - paddingRight)
        if (span.isEmpty()) {
            super.onLayout(changed, l, t, r, b)
            return
        }
        val left = span.first - xy[0]
        val right = span.last + 1 - xy[0]
        // 宽度真的改变，越界内容由 HorizontalScrollView 自己裁切和横滑，
        // 因此大字/自定义七格的尾项仍能滚进来，读屏与键盘也能将焦点项带回视口。
        rail.measure(MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(bottom - top, MeasureSpec.EXACTLY))
        rail.layout(left, top, right, bottom)
        row.placeButtons(rail)
    }
}

class StrictPlayerArcScroll(context: Context, attrs: AttributeSet) : HorizontalScrollView(context, attrs) {
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        (getChildAt(0) as? StrictPlayerArcRow)?.placeButtons(this)
    }
}

class StrictPlayerArcRow(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    internal var arc: StrictPlayerArc? = null
    internal var rise = 0
        private set
    private val xy = IntArray(2)
    private fun group(v: View) = v.id == R.id.bottom_left_slots || v.id == R.id.bottom_right_slots

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // fillViewport 会二次 EXACT 测量。用按钮的自然高度重算，不能在上次扩高的结果上累加。
        val shape = arc
        if (shape == null) {
            rise = 0
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val natural = measuredHeight
        var occupied = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            val lp = v.layoutParams as LayoutParams
            occupied += v.measuredWidth + lp.leftMargin + lp.rightMargin
        }
        val total = resolveSize(natural + shape.rise(natural, occupied), heightMeasureSpec)
        rise = (total - natural).coerceAtLeast(0)
        setMeasuredDimension(measuredWidth, total)
        // 两个槽组的命中边界须包含整道弧，不能只让图标绘制在父组外面。
        for (i in 0 until childCount) {
            val g = getChildAt(i)
            if (group(g)) g.measure(MeasureSpec.makeMeasureSpec(g.measuredWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(total, MeasureSpec.EXACTLY))
        }
    }

    internal fun placeButtons(scroll: HorizontalScrollView) {
        val shape = arc ?: return
        if (height == 0 || scroll.width == 0) return
        scroll.getLocationOnScreen(xy)
        val start = xy[0]
        val end = start + scroll.width
        getLocationOnScreen(xy)
        val rowLeft = xy[0]
        val rowBottom = xy[1] + height
        fun place(v: View, x: Int, parentTop: Int) {
            if (v.visibility == GONE || v.width <= 0) return
            val a = x.coerceIn(start, end)
            val b = (x + v.width).coerceIn(start, end)
            val dy = minOf(rise, shape.lift(a, b, rowBottom))
            val y = height - dy - v.height - parentTop
            v.offsetTopAndBottom(y - v.top)
        }
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (group(v) && v is ViewGroup) {
                for (j in 0 until v.childCount) {
                    val button = v.getChildAt(j)
                    place(button, rowLeft + v.left + button.left, v.top)
                }
            } else place(v, rowLeft + v.left, 0)
        }
    }
}
