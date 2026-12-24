package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import com.RobinNotBad.BiliClient.player.PlayerSettingsCardSizing

/**
 * 仅用于播放器界面设置的编辑卡。父 FrameLayout 位于实际顶栏下方，父级提供 AT_MOST 约束；
 * 用约束后的 wrap_content 测量让短卡实际收起、长卡保留 RecyclerView 自己的滚动，不遍历所有成员。
 */
class PlayerSettingsCardPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
            val height = PlayerSettingsCardSizing.maxHeightPx(
                MeasureSpec.getSize(heightMeasureSpec),
                resources.displayMetrics.density,
                resources.configuration.fontScale
            )
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}
