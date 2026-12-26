package com.RobinNotBad.BiliClient.ui.widget

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.RelativeLayout
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.RoundChoiceListMath
import java.util.WeakHashMap

/**
 * Wear OS 风格圆屏选择列表（26.12.26 用户确认预览定稿）。
 *
 * 只在「圆屏适配」开启时生效，方屏直接 return、零开销：
 * 1. 让 `RecyclerView` 铺满整圆（去掉 `layout_below="@id/top"`，`clipToPadding = false`），
 *    消除顶部/底部硬切边横线与底部露带；
 * 2. 固定高位时钟 + `< 标题` 在顶部，背后垫柔和渐变遮罩，卡片滚动到时钟下方柔和隐去；
 * 3. 条目按 [RoundChoiceListMath] 平滑缩放（100% → 72%）与淡出（100% → 45%），
 *    并用 [RoundChoiceListMath.RowSpacing] 闭合缩放产生的行距空隙；
 * 4. 右侧边缘绘制弧形滚动条（`-25°..+25°`），内容不足一屏时自动隐藏。
 */
object RoundChoiceListOverlay {

    private val owned = WeakHashMap<View, Boolean>()

    /** 该容器是否已由本叠加层接管（供 `RoundListEffect` 跳过，避免双重缩放）。 */
    fun owns(view: View): Boolean = owned.containsKey(view)

    /**
     * 在包含 `@id/top` 与目标 `recyclerView` 的 `RelativeLayout` 页面上挂载效果。
     */
    fun install(activity: Activity, recyclerView: RecyclerView) {
        if (!RoundScreenCompat.isRoundModeEnabled(activity)) return
        if (owned.containsKey(recyclerView)) return

        val parent = recyclerView.parent as? RelativeLayout ?: return
        val top = parent.findViewById<View>(R.id.top) ?: return
        owned[recyclerView] = true

        // 1. 移除 layout_below，让列表直通圆盘顶底边缘，避免出现水平硬切线
        val listLp = recyclerView.layoutParams as? RelativeLayout.LayoutParams
        if (listLp != null) {
            listLp.removeRule(RelativeLayout.BELOW)
            listLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            listLp.height = ViewGroup.LayoutParams.MATCH_PARENT
            recyclerView.layoutParams = listLp
        }
        recyclerView.clipToPadding = false
        recyclerView.clipChildren = false
        recyclerView.isVerticalScrollBarEnabled = false
        recyclerView.overScrollMode = View.OVER_SCROLL_ALWAYS

        // 预布局相邻屏外行，防止缩小时边缘卡片突然闪出
        (recyclerView.layoutManager as? CustomLinearManager)?.roundListSpacing = true

        // 2. 插入柔和渐变遮罩（位于 RecyclerView 之上、top 之下）
        val scrimOverlay = ScrimOverlayView(activity)
        val scrimLp = RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        val topIndex = parent.indexOfChild(top)
        parent.addView(scrimOverlay, topIndex.coerceAtLeast(0), scrimLp)
        top.bringToFront()

        // 3. 插入右侧弧形滚动条叠加层（非交互，绘制在最上层右侧 3 点钟弧边）
        val scrollbarOverlay = ArcScrollbarOverlayView(activity, recyclerView)
        val sbLp = RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        parent.addView(scrollbarOverlay, sbLp)

        // 4. 复用状态（滚动回调全程零对象分配）
        val state = State(recyclerView, top, scrimOverlay, scrollbarOverlay)
        val recycleListener = object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) = Unit
            override fun onChildViewDetachedFromWindow(view: View) = resetRow(view)
        }
        val scrollListener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                applyTransforms(state)
                state.scrollbarOverlay.invalidate()
            }
        }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            syncPaddingAndScrim(state)
            applyTransforms(state)
            state.scrollbarOverlay.invalidate()
        }

        recyclerView.addOnChildAttachStateChangeListener(recycleListener)
        recyclerView.addOnScrollListener(scrollListener)
        recyclerView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
                syncPaddingAndScrim(state)
                applyTransforms(state)
                state.scrollbarOverlay.invalidate()
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (parent.viewTreeObserver.isAlive) {
                    parent.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
                owned.remove(recyclerView)
            }
        })

        if (recyclerView.isAttachedToWindow) {
            parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            syncPaddingAndScrim(state)
            applyTransforms(state)
            state.scrollbarOverlay.invalidate()
        }
    }

    private class State(
        val recyclerView: RecyclerView,
        val top: View,
        val scrimOverlay: ScrimOverlayView,
        val scrollbarOverlay: ArcScrollbarOverlayView
    ) {
        val spacing = RoundChoiceListMath.RowSpacing()
        val loc = IntArray(2)
        var lastTopPad = -1
        var lastBottomPad = -1
    }

    /** 仅在高度真正变化时更新 padding，避免触发无限 layout 循环。 */
    private fun syncPaddingAndScrim(state: State) {
        val rv = state.recyclerView
        val winH = rv.height
        if (winH <= 0) return

        val topBottom = if (state.top.bottom > 0) state.top.bottom else ToolsUtil.dp2px(46f)
        val topPad = topBottom + ToolsUtil.dp2px(4f)
        val bottomPad = (winH * 0.24f).toInt()

        if (topPad != state.lastTopPad || bottomPad != state.lastBottomPad) {
            state.lastTopPad = topPad
            state.lastBottomPad = bottomPad
            rv.setPadding(rv.paddingLeft, topPad, rv.paddingRight, bottomPad)
            state.scrimOverlay.updateHeights(
                topHeightPx = topBottom + ToolsUtil.dp2px(12f),
                bottomHeightPx = ToolsUtil.dp2px(30f)
            )
        }
    }

    /** 按条目离圆心距离做等比缩放与淡出，并用 RowSpacing 闭合行距。 */
    private fun applyTransforms(state: State) {
        val rv = state.recyclerView
        val winH = rv.height
        val winW = rv.width
        if (winH <= 0 || winW <= 0) return

        rv.getLocationInWindow(state.loc)
        val centerY = winH * 0.5f
        val radius = minOf(winW, winH) * 0.5f
        val count = rv.childCount
        if (count == 0) return

        for (i in 0 until count) {
            val row = rv.getChildAt(i)
            if (row.visibility != View.VISIBLE || row.height <= 0) {
                resetRow(row)
                continue
            }
            val rowCenterY = row.top + row.height * 0.5f
            val transform = RoundChoiceListMath.transformFor(rowCenterY, centerY, radius)
            row.scaleX = transform.scale
            row.scaleY = transform.scale
            row.alpha = transform.alpha
        }

        // 从最接近圆心的分界点向两侧闭合因缩放产生的垂直空隙
        var split = 0
        while (split < count) {
            val row = rv.getChildAt(split)
            if (row.top + row.height * 0.5f >= centerY) break
            split++
        }
        state.spacing.reset()
        for (i in split - 1 downTo 0) {
            val row = rv.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = state.spacing.offset(row.height, row.scaleY)
            }
        }
        state.spacing.reset()
        for (i in split until count) {
            val row = rv.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = -state.spacing.offset(row.height, row.scaleY)
            }
        }
    }

    private fun resetRow(row: View) {
        if (row.translationY != 0f) row.translationY = 0f
        if (row.scaleX != 1f) row.scaleX = 1f
        if (row.scaleY != 1f) row.scaleY = 1f
        if (row.alpha != 1f) row.alpha = 1f
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    /** 顶部与底部柔和渐变遮罩，位于列表之上、固定顶栏之下。 */
    private class ScrimOverlayView(context: Context) : View(context) {
        private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var topHeightPx = 0
        private var bottomHeightPx = 0
        private var lastBg = 0
        private var lastW = 0
        private var lastH = 0

        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun updateHeights(topHeightPx: Int, bottomHeightPx: Int) {
            if (this.topHeightPx == topHeightPx && this.bottomHeightPx == bottomHeightPx) return
            this.topHeightPx = topHeightPx
            this.bottomHeightPx = bottomHeightPx
            rebuildShaders()
            invalidate()
        }

        private fun rebuildShaders() {
            if (height <= 0 || width <= 0) return
            val bg = ColorScheme.BACKGROUND
            lastBg = bg
            lastW = width
            lastH = height
            if (topHeightPx > 0) {
                topPaint.shader = LinearGradient(
                    0f, 0f, 0f, topHeightPx.toFloat(),
                    intArrayOf(
                        withAlpha(bg, 0xC0),
                        withAlpha(bg, 0x52),
                        withAlpha(bg, 0x00)
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            if (bottomHeightPx > 0) {
                bottomPaint.shader = LinearGradient(
                    0f, (height - bottomHeightPx).toFloat(), 0f, height.toFloat(),
                    intArrayOf(
                        withAlpha(bg, 0x00),
                        withAlpha(bg, 0x5C)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            rebuildShaders()
        }

        override fun onDraw(canvas: Canvas) {
            if (width <= 0 || height <= 0) return
            if (lastBg != ColorScheme.BACKGROUND || lastW != width || lastH != height) {
                rebuildShaders()
            }
            if (topHeightPx > 0) {
                canvas.drawRect(0f, 0f, width.toFloat(), topHeightPx.toFloat(), topPaint)
            }
            if (bottomHeightPx > 0) {
                canvas.drawRect(
                    0f, (height - bottomHeightPx).toFloat(),
                    width.toFloat(), height.toFloat(), bottomPaint
                )
            }
        }
    }

    /** 右侧边缘弧形滚动条（Wear OS 风格），无需滚动时自动隐藏。 */
    private class ArcScrollbarOverlayView(
        context: Context,
        private val recyclerView: RecyclerView
    ) : View(context) {
        private val arcRect = RectF()
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = ToolsUtil.dp2px(3.5f).toFloat()
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = ToolsUtil.dp2px(3.5f).toFloat()
        }
        private val insetPx = ToolsUtil.dp2px(7f).toFloat()

        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val diameter = minOf(w, h).toFloat()
            val left = (w - diameter) * 0.5f + insetPx
            val top = (h - diameter) * 0.5f + insetPx
            arcRect.set(left, top, left + diameter - insetPx * 2f, top + diameter - insetPx * 2f)
        }

        override fun onDraw(canvas: Canvas) {
            if (arcRect.isEmpty) return
            val offset = recyclerView.computeVerticalScrollOffset()
            val extent = recyclerView.computeVerticalScrollExtent()
            val range = recyclerView.computeVerticalScrollRange()
            val thumb = RoundChoiceListMath.arcThumb(offset, extent, range) ?: return

            val isLight = ColorUtils.calculateLuminance(ColorScheme.BACKGROUND) >= 0.5
            trackPaint.color = withAlpha(ColorScheme.TEXT_PRIMARY, 0x36)
            thumbPaint.color = withAlpha(
                if (isLight) ColorScheme.CARD else ColorScheme.TEXT_PRIMARY,
                0xEE
            )

            canvas.drawArc(
                arcRect,
                RoundChoiceListMath.SCROLLBAR_START_DEG,
                RoundChoiceListMath.SCROLLBAR_END_DEG - RoundChoiceListMath.SCROLLBAR_START_DEG,
                false,
                trackPaint
            )
            canvas.drawArc(
                arcRect,
                thumb.startDeg,
                thumb.sweepDeg,
                false,
                thumbPaint
            )
        }
    }
}
