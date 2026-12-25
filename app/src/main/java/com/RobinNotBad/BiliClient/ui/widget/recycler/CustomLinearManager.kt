package com.RobinNotBad.BiliClient.ui.widget.recycler

import com.RobinNotBad.BiliClient.util.UiText

import android.content.Context
import android.util.AttributeSet
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.util.MsgUtil

class CustomLinearManager : LinearLayoutManager {
    constructor(context: Context) : super(context)

    constructor(context: Context, orientation: Int, reverseLayout: Boolean) : super(
        context,
        orientation,
        reverseLayout
    )

    constructor(context: Context, attrs: AttributeSet, defStyleAttr: Int, defStyleRes: Int) : super(
        context,
        attrs,
        defStyleAttr,
        defStyleRes
    )

    internal var roundListSpacing = false

    override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
        super.calculateExtraLayoutSpace(state, extraLayoutSpace)
        if (!roundListSpacing || orientation != VERTICAL) return
        // 缩小后屏外相邻行会向内移动，提前布局，避免在列表边缘突然出现。
        val reserve = height / 4
        for (i in 0..1) extraLayoutSpace[i] = maxOf(extraLayoutSpace[i], reserve)
    }

    override fun onDetachedFromWindow(view: RecyclerView, recycler: RecyclerView.Recycler) {
        roundListSpacing = false
        super.onDetachedFromWindow(view, recycler)
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        try {
            super.onLayoutChildren(recycler, state)
        } catch (e: Throwable) {
            MsgUtil.err(UiText.of("列表报错："), e)
        }
    }
}
