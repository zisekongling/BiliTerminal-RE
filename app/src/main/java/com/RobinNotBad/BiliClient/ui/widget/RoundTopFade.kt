package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView

/** 只有禁用了底边渐隐的控件才能交给 RoundListEffect 开启系统竖向渐隐。 */
interface RoundTopFade

open class RoundScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.scrollViewStyle
) : ScrollView(context, attrs, defStyleAttr), RoundTopFade {
    override fun getBottomFadingEdgeStrength(): Float = 0f
}

open class RoundRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.recyclerview.R.attr.recyclerViewStyle
) : RecyclerView(context, attrs, defStyleAttr), RoundTopFade {
    override fun getBottomFadingEdgeStrength(): Float = 0f

    // 与 ScrollView 一致，刚开始滚动时按已经移出的距离逐渐展开。
    override fun getTopFadingEdgeStrength(): Float {
        val length = verticalFadingEdgeLength
        if (length <= 0 || !canScrollVertically(-1)) return 0f
        return (computeVerticalScrollOffset().toFloat() / length).coerceIn(0f, 1f)
    }
}
