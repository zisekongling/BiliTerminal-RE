package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.HorizontalScrollView

/**
 * 播放器「更多」展开条。宽度受限时，按钮从固定的圆弧边缘滑入滑出。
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

    private val viewport = RectF()
    private val edgeClip = Path()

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

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        edgeClip.rewind()
        val row = getChildAt(0) ?: return
        viewport.set(
            paddingLeft.toFloat(), paddingTop.toFloat(),
            (width - paddingRight).toFloat(), (height - paddingBottom).toFloat()
        )
        if (viewport.isEmpty || row.width <= viewport.width()) return
        val radius = viewport.height() / 2f
        edgeClip.addRoundRect(viewport, minOf(radius, viewport.width() / 2f), radius, Path.Direction.CW)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (edgeClip.isEmpty) return super.dispatchDraw(canvas)
        // 画布已跟随内容平移。只在设置裁剪时回到视口坐标，让两端圆弧固定在内边距以内。
        val checkpoint = canvas.save()
        val x = scrollX.toFloat()
        val y = scrollY.toFloat()
        canvas.translate(x, y)
        canvas.clipPath(edgeClip)
        canvas.translate(-x, -y)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(checkpoint)
    }

    companion object {
        const val UNLIMITED = -1
    }
}
