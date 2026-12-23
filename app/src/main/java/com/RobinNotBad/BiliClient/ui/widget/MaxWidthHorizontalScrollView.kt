package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.widget.HorizontalScrollView

/**
 * 带最大宽度上限的 [HorizontalScrollView]。
 *
 * 内容宽度不超过 [maxWidthPx] 时按 `wrap_content` 收缩；超出时停在 [maxWidthPx] 并横向滚动。
 * 使用 [UNLIMITED]（-1）表示不限制，避免 0px 上限被误判为不限宽。
 */
class MaxWidthHorizontalScrollView : HorizontalScrollView {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(
        context, attrs, defStyleAttr
    )

    /** 最大宽度（px）；[UNLIMITED] 表示不限制。 */
    var maxWidthPx: Int = UNLIMITED
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limitedWidthSpec = if (maxWidthPx >= 0) {
            val mode = MeasureSpec.getMode(widthMeasureSpec)
            val size = MeasureSpec.getSize(widthMeasureSpec)
            if (mode == MeasureSpec.UNSPECIFIED || size > maxWidthPx) {
                MeasureSpec.makeMeasureSpec(maxWidthPx, MeasureSpec.AT_MOST)
            } else {
                widthMeasureSpec
            }
        } else {
            widthMeasureSpec
        }
        super.onMeasure(limitedWidthSpec, heightMeasureSpec)
    }

    companion object {
        const val UNLIMITED = -1
    }
}
