package com.RobinNotBad.BiliClient.util.view

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 只挂在竖向单列上；网格、横滑分页、公告长文和播放器不安装。 */
internal class CalibratedFisheye private constructor(
    private val list: RecyclerView, private val p: ScreenProfile
) : RecyclerView.ItemDecoration(), RecyclerView.OnChildAttachStateChangeListener {
    companion object {
        // 不用全局表持有窗口。LayoutManager 持有且仅在宿主已挂载时生效。
        fun owns(v: View) = v is RecyclerView &&
            (v.layoutManager as? com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager)?.fisheye != null

        fun defaultOn(ctx: Context) = contour(ctx) != null

        private fun contour(ctx: Context, requireBand: Boolean = false): ScreenProfile? {
            val p = ScreenCalibration.current(ctx)
            if (p != null) return p.takeIf {
                FisheyeGeometry.round(it) && SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, true) &&
                    (!requireBand || ScreenBand.enabled(ctx, it))
            }
            // 清校准后仍尊重显式开关；系统漏报时复用顶栏的设备判断。
            if (!RoundScreenCompat.isRoundModeEnabled(ctx)) return null
            val display = ScreenCalibration.screen(ctx)
            val shape = FisheyeGeometry.fallbackShape(display.width, display.height, RoundScreenCompat.reportedRound(ctx))
                ?: return null
            return display.copy(shape = shape)
        }

        private fun profile(ctx: Context): ScreenProfile? {
            if (PowerSaveManager.isEnabled() ||
                !SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND_LIST_EFFECT, true)) return null
            return contour(ctx, requireBand = true)
        }

        fun eligible(ctx: Context) = profile(ctx) != null

        fun bounded(list: RecyclerView): Boolean {
            // 详情页的 UP 主清单等是 wrap_content，首尾装饰不能反过来撑大自身 viewport。
            // ViewPager2 的内部 RecyclerView 为横向时不受这条限制，其子页的主列表仍独立滚动。
            val lp = list.layoutParams ?: return false
            var nested = false
            var ancestor = list.parent
            while (ancestor is View) {
                if (ancestor is ScrollView || ancestor is NestedScrollView || ancestor is AbsListView ||
                    ancestor is RecyclerView && ancestor.layoutManager?.canScrollVertically() != false) {
                    nested = true
                    break
                }
                ancestor = ancestor.parent
            }
            return FisheyeGeometry.boundedViewport(lp.height == ViewGroup.LayoutParams.WRAP_CONTENT, nested)
        }

        fun install(list: RecyclerView): CalibratedFisheye? =
            if (!bounded(list)) null else
                profile(list.context)?.let { CalibratedFisheye(list, it).also { fx -> fx.attach() } }
    }

    private val user = PaddingSettings.readPercents()
    private val floor = p.horizontalFloor(user)
    private val safe = p.safe(user)
    private val xy = IntArray(2)
    private val scratch = Rect()
    // 以附着周期为界。真实脱离时清除，避免旧内容的高度分类随着 ViewHolder 回收污染新行。
    private class RowState {
        var lostHeight = 0f
        var stable = false
        var measured = false
        val offsets = Rect()
    }
    private val rows = java.util.WeakHashMap<View, RowState>()
    private var dirty = false
    private var attached = false
    private val refresh = Runnable {
        dirty = false
        if (attached && !list.isComputingLayout) list.invalidateItemDecorations()
    }
    private val scroll = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = apply()
    }
    private val layout = android.view.ViewTreeObserver.OnGlobalLayoutListener { apply() }

    private fun attach() {
        attached = true
        list.addItemDecoration(this)
        list.addOnScrollListener(scroll)
        list.addOnChildAttachStateChangeListener(this)
        list.viewTreeObserver.addOnGlobalLayoutListener(layout)
    }

    fun detach() {
        attached = false
        list.removeCallbacks(refresh)
        if (list.viewTreeObserver.isAlive) list.viewTreeObserver.removeOnGlobalLayoutListener(layout)
        list.removeOnScrollListener(scroll)
        list.removeOnChildAttachStateChangeListener(this)
        list.removeItemDecoration(this)
        for (i in 0 until list.childCount) reset(list.getChildAt(i))
        rows.clear()
    }

    /** 装饰只管不随滚动变化的测量宽度和首尾余量；窄窗口或父级已有边距时不重复添加。 */
    private fun offsets(out: Rect, row: View, pos: Int, count: Int, big: Boolean) {
        val left = if (big) safe.left else floor.left
        val right = if (big) safe.right else floor.right
        val start = xy[0] + list.paddingLeft
        val end = xy[0] + list.width - list.paddingRight
        val l = (left - start).coerceAtLeast(0)
        val r = (end - (p.width - right)).coerceAtLeast(0)
        val h = row.measuredHeight
        val localCenter = (p.top + p.h/2 - xy[1]).coerceIn(list.paddingTop, maxOf(list.paddingTop, list.height-list.paddingBottom))
        out.set(if (l + r < end - start) l else 0,
            if (pos == 0) FisheyeGeometry.firstInset(p, xy[1] + list.paddingTop) else 0,
            if (l + r < end - start) r else 0,
            if (pos >= 0 && pos == count-1) FisheyeGeometry.runway(list.height-list.paddingBottom-localCenter,h) else 0)
    }

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        list.getLocationOnScreen(xy)
        val info = rows.getOrPut(view) { RowState() }
        // getItemOffsets 发生在 measure 之前，不用 view.measuredHeight 作为类型判据。
        if (list.resources.configuration.fontScale >= 1.3f) info.stable = true
        offsets(outRect, view, parent.getChildLayoutPosition(view), state.itemCount, info.stable)
        info.offsets.set(outRect)
        info.measured = !state.isPreLayout
    }

    private fun reset(row: View) {
        row.translationY = 0f
        row.alpha = 1f
        row.scaleX = 1f
        row.scaleY = 1f
    }
    override fun onChildViewAttachedToWindow(view: View) = Unit
    override fun onChildViewDetachedFromWindow(view: View) {
        rows.remove(view)
        reset(view)
    }

    private fun apply() {
        if (!attached || list.width <= 0 || list.height <= 0) return
        list.getLocationOnScreen(xy)
        val n = list.adapter?.itemCount ?: return
        val center = (p.top + p.h * .5f - xy[1]).coerceIn(0f, list.height.toFloat())
        var shift = 0f
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(row)
            if (pos == RecyclerView.NO_POSITION) continue
            val info = rows.getOrPut(row) { RowState() }
            info.stable = FisheyeGeometry.stableReading(
                row.measuredHeight, p.h, list.resources.configuration.fontScale, info.stable, info.measured
            )
            offsets(scratch, row, pos, n, info.stable)
            if ((!info.measured || scratch != info.offsets) && !dirty) {
                dirty = true
                list.postOnAnimation(refresh)
            }
            // 不插值平移、不重绘位图、不接管触摸；Android 原生 View 矩阵统一绘制、命中和读屏范围。
            val distance = FisheyeGeometry.distance(row.top, row.height, center, p.h)
            val s = if (info.stable) 1f else FisheyeGeometry.scale(distance)
            info.lostHeight = row.height * (1f - s)
            shift += FisheyeGeometry.lossAboveCenter(row.top, row.height, center, s)
            row.alpha = if (info.stable) 1f else FisheyeGeometry.opacity(distance)
            if (s != row.scaleX) row.scaleX = s
            if (s != row.scaleY) row.scaleY = s
        }
        // 以圆心为锚，按变换后的高度连续摆放。保留原行距，不在滑动中触发重新测量。
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            if (list.getChildAdapterPosition(row) == RecyclerView.NO_POSITION) continue
            val loss = rows[row]?.lostHeight ?: continue
            row.translationY = shift - loss * .5f
            shift -= loss
        }
    }
}
