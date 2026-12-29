package com.RobinNotBad.BiliClient.util.view

import android.app.Activity
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.ToolsUtil

/**
 * 顶栏动作位的显示与摆放。
 *
 * ### 为什么要有统一入口
 * 「合集详情」「收藏夹详情」共用 activity_simple_refresh，而这份布局还被历史、下载、关注、
 * 设置等大量列表页共用，所以顶栏动作位一律默认 gone，由需要的页面打开；打开时再把标题的
 * 右边界让给最靠左的那颗按钮。
 *
 * `R.id.topbarAction` 是一个**空容器**：公开构建里它永远是 gone、里面什么都没有。会往里面放
 * 按钮的是可选功能（`util/OptionalFeatures` 的挂点），公开侧既不知道也关心它里面是什么，
 * 只负责在它可见时让标题与分享给它让位。
 *
 * ### 与灵动岛的边界（重要，改动前先读）
 * TopbarIsland 会接管顶栏那颗时钟（R.id.timeText）：把它撑成 72dp 宽的实心胶囊，圆屏下还会
 * 改标题的 topMargin。所以这里三条守住，灵动岛开或关都不影响动作位：
 * 1. 绝不占用时钟本身的位置——方屏贴在时钟左侧，圆屏另起一行落到标题下方；
 * 2. 不改标题的 topMargin（圆屏下只把自己锚在标题底下，跟着标题走）；
 * 3. 不在时钟上加任何监听器。
 *
 * ### 圆屏为什么在标题下面另起一行
 * 放在标题那一行的右端不漏边，但贴着表盘、又和标题抢同一行的注意力。改成「标题下面单独一行
 * 居中」后层级清楚，也不占列表宽度；代价是顶栏多出约 26dp 高（动作位 18dp + 上下各 4dp 间隙）。
 */
object TopbarActions {

    /** 圆屏下动作位与标题、与列表之间的间隙（dp）；2dp 实测与标题贴得太紧，看着像粘在一起，放 4dp。 */
    private const val ROUND_GAP_DP = 4f

    /** 方屏下动作位与时钟之间的间隙（dp）。 */
    private const val CLOCK_GAP_DP = 4f

    /**
     * 摆放规则清单：换落点前先全部摘掉，否则上一次的规则会与这次叠加。
     *
     * RelativeLayout 的规则是按位存的，addRule 不做互斥；不清干净的话，从圆屏切回方屏（或反过来）
     * 会同时挂着 BELOW 与 CENTER_VERTICAL 一类的冲突组合，落点全看布局引擎先算哪条。
     */
    private val PLACEMENT_RULES = intArrayOf(
        RelativeLayout.START_OF, RelativeLayout.LEFT_OF,
        RelativeLayout.ALIGN_PARENT_END, RelativeLayout.ALIGN_PARENT_RIGHT,
        RelativeLayout.CENTER_VERTICAL, RelativeLayout.CENTER_HORIZONTAL,
        RelativeLayout.ALIGN_BASELINE, RelativeLayout.ALIGN_END,
        RelativeLayout.BELOW, RelativeLayout.ALIGN_TOP
    )

    /** 动作位的落点：方屏贴时钟左边，圆屏在标题下方另起一行居中。 */
    enum class Placement { BESIDE_CLOCK, BELOW_TITLE }

    /** 圆屏（时钟被居中挪到上一行）时落到标题下方，否则贴时钟左边。纯函数，便于单测。 */
    fun placementOf(roundMode: Boolean): Placement =
        if (roundMode) Placement.BELOW_TITLE else Placement.BESIDE_CLOCK

    /** 标题的右边界该让给谁：最靠左的可见元素；都没显示就还给时钟。纯函数，便于单测。 */
    fun titleAnchorOf(actionSlotVisible: Boolean, shareVisible: Boolean): Int = when {
        shareVisible -> R.id.btn_share
        actionSlotVisible -> R.id.topbarAction
        else -> R.id.timeText
    }

    /**
     * 分享按钮该锚在谁左边。纯函数，便于单测。
     *
     * 布局里分享默认锚在时钟左边（方屏下两颗按钮在同一条线上排队），但圆屏下动作位已经另起一行
     * 居中，若还让分享跟着它走，分享会被一起拽到第二行、甚至因为动作位被隐藏而浮在标题底下。
     * 所以：只有「方屏 + 动作位确实在显示」时才排在它左边，其余一律留在时钟那一行——时钟是
     * 顶栏唯一稳定不动的东西，圆屏下它虽然被居中，但仍在最上面一行。
     */
    fun shareAnchorOf(roundMode: Boolean, actionSlotVisible: Boolean): Int =
        if (!roundMode && actionSlotVisible) R.id.topbarAction else R.id.timeText

    /** 顶栏动作位的容器；布局里没有这个 id 时返回 null。 */
    fun actionSlot(activity: Activity): View? = activity.findViewById(R.id.topbarAction)

    /**
     * 打开顶栏动作位：摆好落点、设为可见，并让标题与分享重新让位。
     *
     * 由可选项自己放进内容后再调——公开构建里没有任何调用方，动作位保持 gone。
     */
    fun showActionSlot(activity: Activity) {
        val slot = actionSlot(activity) ?: return
        place(slot, placementOf(RoundScreenCompat.isTopbarRoundEnabled(activity)))
        slot.visibility = View.VISIBLE
        layoutTopbar(activity)
    }

    private fun place(slot: View, placement: Placement) {
        val params = slot.layoutParams as? RelativeLayout.LayoutParams ?: return
        for (rule in PLACEMENT_RULES) params.removeRule(rule)
        when (placement) {
            Placement.BELOW_TITLE -> {
                // 锚在标题底下再水平居中：顶栏是 wrap_content，动作位一放进去顶栏自己就变高，
                // 下面挂在 layout_below="@id/top" 上的列表自动让位，不用手工算任何高度。
                // 用 BELOW 而不是写死 topMargin：圆屏下标题的 topMargin 由 setRound() 与灵动岛
                // 各自调整，跟着标题走才不会在「时钟被撑成胶囊」时错位。
                params.addRule(RelativeLayout.BELOW, R.id.pageName)
                params.addRule(RelativeLayout.CENTER_HORIZONTAL)
                params.topMargin = ToolsUtil.dp2px(ROUND_GAP_DP)
                params.bottomMargin = ToolsUtil.dp2px(ROUND_GAP_DP)
                params.marginEnd = 0
                params.rightMargin = 0
            }
            Placement.BESIDE_CLOCK -> {
                params.addRule(RelativeLayout.START_OF, R.id.timeText)
                params.addRule(RelativeLayout.LEFT_OF, R.id.timeText)
                params.addRule(RelativeLayout.CENTER_VERTICAL)
                val margin = ToolsUtil.dp2px(CLOCK_GAP_DP)
                params.marginEnd = margin
                params.rightMargin = margin
                params.topMargin = 0
                params.bottomMargin = 0
            }
        }
        slot.layoutParams = params
    }

    /**
     * 顶栏动作位的落点总入口：标题让位 + 分享锚点一起算。
     *
     * 页面自己打开分享按钮时（布局里它默认 gone）也要调这个，否则分享还锚在 XML 写的动作位左边。
     */
    fun layoutTopbar(activity: Activity) {
        anchorTitle(activity)
        anchorShare(activity)
    }

    /**
     * 分享按钮钉在时钟那一行：方屏且动作位在显示时才排在它左边，圆屏或动作位已隐藏时留在时钟
     * 左侧，免得跟着动作位下到标题下面一行去。
     */
    private fun anchorShare(activity: Activity) {
        val share = activity.findViewById<View>(R.id.btn_share) ?: return
        val params = share.layoutParams as? RelativeLayout.LayoutParams ?: return
        val slotVisible = actionSlot(activity)?.visibility == View.VISIBLE
        val round = RoundScreenCompat.isTopbarRoundEnabled(activity)
        val target = shareAnchorOf(round, slotVisible)
        params.removeRule(RelativeLayout.START_OF)
        params.removeRule(RelativeLayout.LEFT_OF)
        params.removeRule(RelativeLayout.BELOW)
        params.removeRule(RelativeLayout.ALIGN_TOP)
        params.removeRule(RelativeLayout.ALIGN_PARENT_END)
        if (round) {
            // 圆屏顶部的弦很窄，时钟左右放不下第二段文字。分享移到时钟下一行、靠圆内右侧；
            // 标题同一行靠左，二者由 BaseActivity.setRound() 一起约束，不再叠在时钟两角。
            params.removeRule(RelativeLayout.CENTER_VERTICAL)
            params.addRule(RelativeLayout.BELOW, target)
            params.addRule(RelativeLayout.ALIGN_PARENT_END)
            val topGapPx = ToolsUtil.dp2px(3f)
            params.topMargin = topGapPx
            // 按物理圆屏在该行实际纵坐标求弦宽内缩，替代原先硬编码的 56dp（低密度圆屏下仍会越出圆弧）。
            val screenSize = physicalScreenSizePx(activity)
            val screenW = screenSize[0]
            val screenH = screenSize[1]
            val bar = activity.findViewById<View>(R.id.top)
            val targetView = activity.findViewById<View>(target)
            val barLoc = IntArray(2)
            bar?.getLocationOnScreen(barLoc)
            val rowTopInBar = when {
                share.top > 0 -> share.top
                targetView != null && targetView.bottom > 0 -> targetView.bottom + topGapPx
                else -> ToolsUtil.dp2px(19f)
            }
            val fallbackPx = ToolsUtil.dp2px(56f)
            params.marginEnd = if (screenW > 0 && screenH > 0) {
                RoundGeometry.relativeSideInsetPx(
                    screenW, screenH, (barLoc[1] + rowTopInBar).toFloat(),
                    barLoc[0], bar?.width ?: 0, isEnd = true
                )
            } else {
                fallbackPx
            }
        } else {
            params.addRule(RelativeLayout.START_OF, target)
            params.addRule(RelativeLayout.LEFT_OF, target)
            params.addRule(RelativeLayout.CENTER_VERTICAL)
            params.topMargin = 0
            params.marginEnd = ToolsUtil.dp2px(4f)
        }
        share.layoutParams = params
    }

    /**
     * 把标题右边界让给最靠左的可见元素。
     *
     * 只在元素真的显示时才改锚点：GONE 的锚点宽度为 0，若在 XML 里就让标题指过去，别的页面
     * 的标题会被拽到右边缘、压在时钟上（分享按钮当初就踩过这个坑）。
     *
     * 圆屏下动作位已经挪到标题下面另起一行，标题那一行只剩标题自己，不需要让位；而且标题此刻是
     * CENTER_HORIZONTAL 排的，再叠一条 START_OF 会两边打架，因此这一档直接返回。
     */
    fun anchorTitle(activity: Activity) {
        if (placementOf(RoundScreenCompat.isTopbarRoundEnabled(activity)) != Placement.BESIDE_CLOCK) return
        val title = activity.findViewById<TextView>(R.id.pageName) ?: return
        val params = title.layoutParams as? RelativeLayout.LayoutParams ?: return
        val slotVisible = actionSlot(activity)?.visibility == View.VISIBLE
        val shareVisible = activity.findViewById<View>(R.id.btn_share)?.visibility == View.VISIBLE
        val target = titleAnchorOf(slotVisible, shareVisible)
        params.removeRule(RelativeLayout.START_OF)
        params.removeRule(RelativeLayout.LEFT_OF)
        params.addRule(RelativeLayout.START_OF, target)
        params.addRule(RelativeLayout.LEFT_OF, target)
        title.layoutParams = params
    }
}
