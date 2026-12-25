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

    internal var fisheye: com.RobinNotBad.BiliClient.util.view.CalibratedFisheye? = null
        private set

    override fun onAttachedToWindow(view: RecyclerView) {
        super.onAttachedToWindow(view)
        if (orientation == VERTICAL && !reverseLayout && !stackFromEnd) {
            fisheye = com.RobinNotBad.BiliClient.util.view.CalibratedFisheye.install(view)
        }
    }

    override fun onDetachedFromWindow(view: RecyclerView, recycler: RecyclerView.Recycler) {
        fisheye?.detach()
        fisheye = null
        super.onDetachedFromWindow(view, recycler)
    }

    override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
        super.calculateExtraLayoutSpace(state, extraLayoutSpace)
        if (fisheye == null) return
        // 最小比例八成，最多额外需要四分之一视口，避免边缘卡片提前回收。
        val extra = (height + 3) / 4
        for (i in 0..1) extraLayoutSpace[i] = maxOf(extraLayoutSpace[i], extra)
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        try {
            super.onLayoutChildren(recycler, state)
        } catch (e: Throwable) {
            MsgUtil.err(UiText.of("列表报错："), e)
        }
    }
}
