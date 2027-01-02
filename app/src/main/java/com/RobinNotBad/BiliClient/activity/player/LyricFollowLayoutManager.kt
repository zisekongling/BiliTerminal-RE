package com.RobinNotBad.BiliClient.activity.player

import android.content.Context
import android.graphics.Rect
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** 等高亮字号和译文一起排好版后，再判断整句能否看全，不预估文字行数。 */
internal class LyricFollowLayoutManager(
    context: Context,
    private val stillFollowing: (Int) -> Boolean
) : LinearLayoutManager(context) {
    private val bounds = Rect()
    private var target = RecyclerView.NO_POSITION
    private var anchorRequested = false
    private var lastViewport = -1
    private var lastRowHeight = -1

    fun follow(position: Int) {
        target = position
        lastRowHeight = -1
        anchorRequested = true
        requestLayout()
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        val viewport = height - paddingTop - paddingBottom
        val finalPass = !state.isPreLayout && !state.isMeasuring && viewport > 0
        val active = target != RecyclerView.NO_POSITION && stillFollowing(target)
        if (finalPass && anchorRequested) {
            anchorRequested = false
            if (active) {
                // 到布局时再确认用户仍在跟随，避免刚按住或切页时被挂起的定位拉回。
                scrollToPositionWithOffset(target, (viewport * 0.36f).toInt().coerceAtLeast(16))
            }
        }
        super.onLayoutChildren(recycler, state)
        if (!finalPass || !active) return
        val row = findViewByPosition(target) ?: return
        val end = height - paddingBottom
        getDecoratedBoundsWithMargins(row, bounds)
        if (viewport == lastViewport && bounds.height() == lastRowHeight) return
        lastViewport = viewport
        lastRowHeight = bounds.height()
        // 短句保持原锚点；较长则只上移溢出部分。整句超过一屏时保住原文起点。
        val topSpace = bounds.top - paddingTop
        val shift = if (topSpace < 0) topSpace else minOf((bounds.bottom - end).coerceAtLeast(0), topSpace)
        if (shift != 0) super.scrollVerticallyBy(shift, recycler, state)
    }
}
