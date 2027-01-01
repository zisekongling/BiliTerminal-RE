package com.RobinNotBad.BiliClient.ui.appearance

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.RobinNotBad.BiliClient.ui.widget.RotaryScrollView
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.ui.widget.RoundEdgeHost
import com.RobinNotBad.BiliClient.ui.widget.RoundEdges
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.view.RoundChoiceListMath

/**
 * 圆屏列表效果与圆屏布局结构（两个独立开关）。
 *
 * 「圆屏列表」开启时，页面里所有竖向滚动列表的可见条目会按其在屏幕上的
 * 纵向位置做等比缩放与边缘淡出：越靠近屏幕上下边缘越小、越透明，模拟圆屏弧面对内容的
 * 避让（曲率避让），列表条目不再顶着圆形屏面的边界滚动。横向容器（横向 RecyclerView，
 * 含 ViewPager2 内部的翻页 RV）不参与效果；ViewPager2 页内的竖向列表（搜索结果、教程
 * 翻页这类）照常参与。只有接近整屏高的内容（文章整页块、图片查看器这类）不参与效果——
 * 手表上比屏幕半径高的普通卡片（视频卡、合集卡）仍参与，否则效果会在最常见的界面上
 * 整段消失。
 *
 * <h3>实现约束（性能红线，改这里之前先读）</h3>
 * - 逐行效果只写 View 的变换属性（scaleX/scaleY/alpha/translationY），不 requestLayout、不加层，
 *   属性 setter 内部有等值短路，连续写同一个值几乎没有开销；
 * - 滚动回调里只做数学变换，全程零对象分配（坐标数组、扫描栈都在 State 里复用）；
 * - 容器扫描（全树走一遍）只挂在 OnGlobalLayoutListener 上，布局变化本来就不频繁；
 * - 圆屏适配和圆屏列表都关闭时 [install] 直接 return，一个监听都不挂，零开销。
 *
 * <p>设置在 [com.RobinNotBad.BiliClient.activity.base.BaseActivity.onCreate] 末尾读取，
 * 开关后重新进入页面生效（与外观模块的"重建或重进生效"一致）。
 */
object RoundListEffect {

    /** 逐行曲率效果只读自己的偏好，省电模式与当前圆屏布局都不参与判定。 */
    fun isEnabled(activity: Activity): Boolean = RoundListPreferences.isEnabled(activity)

    /**
     * 在 Activity 的窗口上挂效果。在 BaseActivity.onCreate 末尾调用（此时 decor 已就绪，
     * 子类稍后的 setContentView / 异步填充都会触发 onGlobalLayout 重扫）。
     */
    fun install(activity: Activity) {
        val listEffect = isEnabled(activity)
        val roundMode = RoundScreenCompat.isRoundModeEnabled(activity)
        if (!listEffect && !roundMode) return
        val decor = activity.window?.decorView ?: return
        val state = State(activity, decor, roundMode, listEffect)
        val observer = decor.viewTreeObserver
        observer.addOnScrollChangedListener { apply(state) }
        observer.addOnGlobalLayoutListener {
            scan(state)
            apply(state)
        }
        // onCreate 时可能已有部分内容就绪（非异步页），先扫一轮；其余交给 onGlobalLayout
        scan(state)
        apply(state)
    }

    // ---------------- 内部状态与扫描 ----------------

    private const val KIND_RECYCLER = 0
    private const val KIND_LIST = 1
    private const val KIND_SCROLL = 2

    // 回收池可能被其他列表共用，离开当前列表就归还原始变换。
    private val recycle = object : RecyclerView.OnChildAttachStateChangeListener {
        override fun onChildViewAttachedToWindow(view: View) = Unit
        override fun onChildViewDetachedFromWindow(view: View) = reset(view)
    }

    /** 一个竖向滚动容器：view + 分类。Recycler/List 的条目直接是孩子；ScrollView 还要剥一层内容容器。 */
    private class Container(val view: View, val kind: Int, var lastOffset: Int = Int.MIN_VALUE)

    /**
     * 每个窗口一份的可复用状态。坐标数组与扫描栈全程复用，
     * 保证滚动回调路径上没有任何对象分配。
     */
    private class State(
        val activity: Activity,
        val decor: View,
        val roundMode: Boolean,
        val listEffect: Boolean
    ) {
        val spacing = RoundChoiceListMath.RowSpacing()
        val loc = IntArray(2)
        val stack = ArrayList<View>(48)
        val containers = ArrayList<Container>(4)
    }

    /** 全树扫描竖向滚动容器。只在布局变化时调用（布局本身昂贵，这里多花一点无所谓）。 */
    private fun scan(state: State) {
        state.containers.clear()
        state.stack.clear()
        state.stack.add(state.decor)
        while (state.stack.isNotEmpty()) {
            val view = state.stack.removeAt(state.stack.size - 1)
            if (view.visibility != View.VISIBLE) continue
            if (RoundChoiceListOverlay.owns(view)) continue
            val kind = classify(view, state.listEffect)
            if (kind >= 0) {
                if (view is RoundEdgeHost && view is ViewGroup) {
                    // 仅开列表时就在原视口渐隐，不改页面内边距，也不安装弧形条。
                    val edges = view.roundEdges ?: RoundEdges(view, state.listEffect).also { view.roundEdges = it }
                    if (state.roundMode) edges.sync(state.activity, view)
                }
                state.containers.add(Container(view, kind))
                // 命中容器就不再下钻：列表嵌列表（如卡片里的横向封面轮播）不该被外层效果带动
                continue
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) state.stack.add(view.getChildAt(i))
            }
        }
    }

    /** 返回容器分类；不是可处理的竖向滚动容器返回 -1。 */
    private fun classify(view: View, listEffect: Boolean): Int {
        when (view) {
            is RecyclerView -> {
                val lm = view.layoutManager ?: return -1 // 尚未布局，等下一轮 onGlobalLayout
                if (!lm.canScrollVertically()) return -1 // 横向列表（含 ViewPager2 的内部翻页 RV）不参与
                // 逐行缩放/淡出与行距补偿默认「一个位置只有一行 view」：RecyclerView 处理
                // notifyItemChanged 时若还开着 change 动画（supportsChangeAnimations=true），
                // 会额外挂一个旧 holder 做交叉淡入，同一位置同时存在两行。本效果随后会把两行
                // 都写成同一个 alpha/scale、closeGaps 还会把幽灵行算进行距，表现为点赞等
                // 单条刷新时画面抽搐、两条相同评论闪现（反馈 #928）。关掉 change 动画即可让
                // 刷新复用原 holder 就地重绑；增删/移动动画不受影响。
                if (listEffect) {
                    (view.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
                }
                if (lm is CustomLinearManager) lm.roundListSpacing = listEffect && !lm.reverseLayout
                view.removeOnChildAttachStateChangeListener(recycle)
                if (listEffect && lm is LinearLayoutManager && lm !is GridLayoutManager && !lm.reverseLayout) {
                    view.addOnChildAttachStateChangeListener(recycle)
                }
                return KIND_RECYCLER // ViewPager2 页内的竖向列表照常参与（搜索结果、教程翻页等）
            }
            is ListView -> return KIND_LIST
            is ScrollView -> return KIND_SCROLL // android.widget.ScrollView 只能竖向
            is NestedScrollView -> return KIND_SCROLL
        }
        return -1
    }

    // ---------------- 变换 ----------------

    /**
     * 对所有已登记容器的可见条目施加缩放与淡出。
     * 在滚动与布局回调里调用；条目窗口位置 = 容器窗口位置 + 条目在容器内的位置
     * （Recycler/List 的 child.top 已含滚动量，ScrollView 家族要再减 scrollY）。
     */
    private fun apply(state: State) {
        val decor = state.decor
        val loc = state.loc
        decor.getLocationInWindow(loc)
        val winH = if (decor.height > 0) decor.height else return
        val winW = if (decor.width > 0) decor.width else return
        val centerY = loc[1] + winH * 0.5f
        val radius = (if (winW < winH) winW else winH) * 0.5f

        for (i in state.containers.indices) {
            val container = state.containers[i]
            if (container.view.parent == null || container.view.windowVisibility != View.VISIBLE) continue
            container.view.getLocationInWindow(loc)
            val containerTop = loc[1]
            val group = container.view as ViewGroup
            if (state.roundMode && group is RoundEdgeHost) {
                val currentOffset = if (group is RecyclerView) group.computeVerticalScrollOffset() else group.scrollY
                if (currentOffset != container.lastOffset) {
                    container.lastOffset = currentOffset
                    RoundChoiceListOverlay.invalidateRoundEdgeScrollbar(state.activity, group)
                }
            }
            // 仅通用适配开启时仍维护弧形条，但不修改条目的缩放、透明度、行距。
            if (!state.listEffect) continue
            when (container.kind) {
                KIND_RECYCLER, KIND_LIST -> {
                    for (j in 0 until group.childCount) {
                        val row = group.getChildAt(j)
                        transform(row, containerTop + row.top, centerY, radius, winH)
                    }
                    val lm = (group as? RecyclerView)?.layoutManager
                    if (group is ListView || lm is LinearLayoutManager && lm !is GridLayoutManager && !lm.reverseLayout) {
                        closeGaps(group, centerY - containerTop, state.spacing)
                    }
                }
                else -> { // KIND_SCROLL：内容是唯一子 View，条目是它的孩子
                    // 聚焦菜单自己维护选中行缩放/透明度动画，避免每帧覆盖导致抖动
                    if (group is RotaryScrollView && group.centeredRows) continue
                    if (group.childCount == 0) continue
                    val content = group.getChildAt(0)
                    if (content !is ViewGroup) continue
                    val contentTop = containerTop + content.top - group.scrollY
                    for (j in 0 until content.childCount) {
                        val row = content.getChildAt(j)
                        transform(row, contentTop + row.top, centerY, radius, winH)
                    }
                    if (content is LinearLayout && content.orientation == LinearLayout.VERTICAL) {
                        closeGaps(content, centerY - contentTop, state.spacing)
                    }
                }
            }
        }
    }

    /** 以原始布局坐标确定圆心两侧。跨圆心行按最近边算法始终为原大，不产生偏移。 */
    private fun closeGaps(group: ViewGroup, center: Float, spacing: RoundChoiceListMath.RowSpacing) {
        var split = 0
        while (split < group.childCount) {
            val row = group.getChildAt(split)
            if (row.top + row.height * 0.5f >= center) break
            split++
        }
        spacing.reset()
        for (i in split - 1 downTo 0) {
            val row = group.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = spacing.offset(row.height, row.scaleY)
            }
        }
        spacing.reset()
        for (i in split until group.childCount) {
            val row = group.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = -spacing.offset(row.height, row.scaleY)
            }
        }
    }

    /**
     * 单条目的变换：统一采用 [RoundChoiceListMath.transformForNearest]（中心 ±22% 平台区，
     * 边缘平滑收敛到 72% 缩放 / 45% 透明度），与设置页观感一致且避免边缘卡片发虚看不清。
     * 接近整屏高的内容仍复位不参与（避免正文/长图发糊）。
     */
    private fun transform(row: View, topInWindow: Int, centerY: Float, radius: Float, winH: Int) {
        // 不参与效果的行必须复位成原样（见 reset 的注释）
        if (row.visibility != View.VISIBLE || row.height <= 0 || radius <= 0f || winH <= 0 || row.height >= winH) {
            reset(row)
            return
        }
        val t = RoundChoiceListMath.transformForNearest(topInWindow.toFloat(), row.height, centerY, radius)
        row.scaleX = t.scale
        row.scaleY = t.scale
        row.alpha = t.alpha
    }

    /**
     * 把一行复位成「没有效果」的样子。
     *
     * 为什么必须有：`RoundListEffectMath.tFor` 有两种正当的 null —— 条目还没量出高度
     * （`rowHeight == 0`）、以及条目高到接近整屏（`rowHeight >= winH`，长评论带大图就是）。
     * 原来这两条都是裸 return，于是那行会**保留上一次算出来的变换**；而它上一次被算时
     * 往往正贴着屏缘，也就是 0.5 倍 + 0.15 透明度。表现出来就是评论区里某一张卡片
     * 字体变小又发虚、怎么滑都不恢复（反馈 #310 / #206 / #288 / #284）。
     *
     * 先比值再写：三个 setter 内部本来就有等值短路，多几次浮点比较可以忽略，
     * 但没有它就无法保证「不参与效果的行不残留变换」。
     */
    private fun reset(row: View) {
        if (row.translationY != 0f) row.translationY = 0f
        if (row.scaleX != 1f) row.scaleX = 1f
        if (row.scaleY != 1f) row.scaleY = 1f
        if (row.alpha != 1f) row.alpha = 1f
    }
}
