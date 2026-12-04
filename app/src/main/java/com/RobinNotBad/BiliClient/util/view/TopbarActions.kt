package com.RobinNotBad.BiliClient.util.view

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil

/**
 * 顶栏动作按钮（订阅胶囊 / 分享）的显示与摆放。
 *
 * ### 为什么要有统一入口
 * 「合集详情」「收藏夹详情」共用 activity_simple_refresh，而这份布局还被历史、下载、关注、
 * 设置等大量列表页共用，所以顶栏动作按钮一律默认 gone，由需要的页面打开；打开时再把标题的
 * 右边界让给最靠左的那颗按钮。此前这段逻辑只服务分享、散在收藏夹页里，现在订阅要占同一个
 * 位置，两边各改各的必然打架，因此收进这里统一算。
 *
 * ### 与灵动岛的边界（重要，改动前先读）
 * TopbarIsland 会接管顶栏那颗时钟（R.id.timeText）：把它撑成 72dp 宽的实心胶囊，圆屏下还会
 * 改标题的 topMargin。所以这里三条守住，灵动岛开或关都不影响这颗胶囊：
 * 1. 绝不占用时钟本身的位置——方屏贴在时钟左侧，圆屏另起一行落到标题下方；
 * 2. 不改标题的 topMargin（圆屏下只把自己锚在标题底下，跟着标题走）；
 * 3. 不在时钟上加任何监听器。
 *
 * ### 圆屏为什么在标题下面另起一行（26.12.02 第二次调整）
 * 第一版把胶囊放在标题那一行的右端，虽然不漏边，但贴着表盘、又和标题抢同一行的注意力。
 * 用户要求改成「标题下面单独一行居中」：读起来是「‹ 合集详情」下面一行「订阅」，层级清楚，
 * 也不占列表宽度。代价是顶栏多出约 26dp 高（胶囊 18dp + 上下各 4dp 间隙），仍比原来那条
 * 34dp 的通栏订阅条矮。
 */
object TopbarActions {

    /** 圆屏下胶囊与标题、与列表之间的间隙（dp）；2dp 实测与标题贴得太紧，看着像粘在一起，放 4dp。 */
    private const val ROUND_GAP_DP = 4f

    /** 方屏下胶囊与时钟之间的间隙（dp）。 */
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

    /** 胶囊的落点：方屏贴时钟左边，圆屏在标题下方另起一行居中。 */
    enum class Placement { BESIDE_CLOCK, BELOW_TITLE }

    /** 圆屏（时钟被居中挪到上一行）时落到标题下方，否则贴时钟左边。纯函数，便于单测。 */
    fun placementOf(roundMode: Boolean): Placement =
        if (roundMode) Placement.BELOW_TITLE else Placement.BESIDE_CLOCK

    /** 标题的右边界该让给谁：最靠左的可见按钮；都没显示就还给时钟。纯函数，便于单测。 */
    fun titleAnchorOf(subVisible: Boolean, shareVisible: Boolean): Int = when {
        subVisible -> R.id.btn_sub
        shareVisible -> R.id.btn_share
        else -> R.id.timeText
    }

    /**
     * 分享按钮该锚在谁左边。纯函数，便于单测。
     *
     * 布局里分享默认锚在胶囊左边（方屏下两颗按钮在同一条线上排队），但圆屏下胶囊已经另起一行
     * 居中，若还让分享跟着胶囊走，分享会被一起拽到第二行、甚至因为胶囊被隐藏（状态查不到时的
     * 降级）而浮在标题底下。所以：只有「方屏 + 胶囊确实在显示」时才排在胶囊左边，其余一律留在
     * 时钟那一行——时钟是顶栏唯一稳定不动的东西，圆屏下它虽然被居中，但仍在最上面一行。
     */
    fun shareAnchorOf(roundMode: Boolean, subVisible: Boolean): Int =
        if (!roundMode && subVisible) R.id.btn_sub else R.id.timeText

    /**
     * 显示胶囊并接上点击。
     *
     * 长按必须由按钮自己吃掉：顶栏整行挂着顶栏返回的单击与「长按回菜单」，不消费长按的话，
     * 按住订阅会被整条顶栏当成「长按回主页」（与分享按钮同一处坑）。
     */
    fun showPill(activity: Activity, button: TextView, onClick: (View) -> Unit) {
        place(button, placementOf(isRoundMode()))
        button.visibility = View.VISIBLE
        button.setOnClickListener(onClick)
        button.setOnLongClickListener { true }
        layoutTopbar(activity)
    }

    /**
     * 隐藏胶囊。**只用于「确定不该给入口」的场景**（自己的内容、未登录这类已知结论）；
     * 不要拿它表示「状态查不到」——那样入口会随网络抖动时有时无，26.12.03 修掉的
     * 「订阅按钮消失」就是这么来的。查不到状态时应保留胶囊、退回未订阅态，交给服务端二次校验。
     */
    fun hidePill(activity: Activity) {
        activity.findViewById<View>(R.id.btn_sub)?.visibility = View.GONE
        layoutTopbar(activity)
    }

    /** 换订阅状态：文案与配色一起换。 */
    fun setSubscribed(activity: Activity, button: TextView?, subscribed: Boolean) {
        if (button == null) return
        button.setText(
            if (subscribed) R.string.msg_sub_subscribed else R.string.text_sub_toggle_subscribe
        )
        val primary = MaterialColors.getColor(button, MaterialR.attr.colorPrimary)
        val fill = if (subscribed) MaterialColors.getColor(button, MaterialR.attr.colorPrimaryContainer) else Color.TRANSPARENT
        val label = if (subscribed) MaterialColors.getColor(button, MaterialR.attr.colorOnPrimaryContainer) else primary
        // 在代码里解析状态色，API 19 的 shape 也能跟随七套配色。
        button.background = GradientDrawable().apply {
            cornerRadius = ToolsUtil.dp2px(10f).toFloat()
            setColor(fill)
            if (!subscribed) setStroke(ToolsUtil.dp2px(1f), primary)
        }
        button.setTextColor(label)
    }

    private fun isRoundMode(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)

    private fun place(button: TextView, placement: Placement) {
        val params = button.layoutParams as? RelativeLayout.LayoutParams ?: return
        for (rule in PLACEMENT_RULES) params.removeRule(rule)
        when (placement) {
            Placement.BELOW_TITLE -> {
                // 锚在标题底下再水平居中：顶栏是 wrap_content，胶囊一放进去顶栏自己就变高，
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
        button.layoutParams = params
    }

    /**
     * 把标题右边界让给最靠左的可见按钮。
     *
     * 只在按钮真的显示时才改锚点：GONE 的锚点宽度为 0，若在 XML 里就让标题指过去，别的页面
     * 的标题会被拽到右边缘、压在时钟上（分享按钮当初就踩过这个坑）。
     *
     * 圆屏下胶囊已经挪到标题下面另起一行，标题那一行只剩标题自己，不需要让位；而且标题此刻是
     * CENTER_HORIZONTAL 排的，再叠一条 START_OF 会两边打架，因此这一档直接返回。
     */
    /**
     * 顶栏动作按钮的落点总入口：标题让位 + 分享锚点一起算。
     *
     * 页面自己打开分享按钮时（布局里它默认 gone）也要调这个，否则分享还锚在 XML 写的胶囊位置。
     */
    fun layoutTopbar(activity: Activity) {
        anchorTitle(activity)
        anchorShare(activity)
    }

    /**
     * 分享按钮钉在时钟那一行：方屏且胶囊在显示时才排在胶囊左边（与 XML 一致），
     * 圆屏或胶囊已隐藏时留在时钟左侧，免得跟着胶囊下到标题下面一行去。
     */
    private fun anchorShare(activity: Activity) {
        val share = activity.findViewById<View>(R.id.btn_share) ?: return
        val params = share.layoutParams as? RelativeLayout.LayoutParams ?: return
        val subVisible = activity.findViewById<View>(R.id.btn_sub)?.visibility == View.VISIBLE
        val target = shareAnchorOf(isRoundMode(), subVisible)
        params.removeRule(RelativeLayout.START_OF)
        params.removeRule(RelativeLayout.LEFT_OF)
        params.addRule(RelativeLayout.START_OF, target)
        params.addRule(RelativeLayout.LEFT_OF, target)
        params.addRule(RelativeLayout.CENTER_VERTICAL)
        share.layoutParams = params
    }

    fun anchorTitle(activity: Activity) {
        if (placementOf(isRoundMode()) != Placement.BESIDE_CLOCK) return
        val title = activity.findViewById<TextView>(R.id.pageName) ?: return
        val params = title.layoutParams as? RelativeLayout.LayoutParams ?: return
        val subVisible = activity.findViewById<View>(R.id.btn_sub)?.visibility == View.VISIBLE
        val shareVisible = activity.findViewById<View>(R.id.btn_share)?.visibility == View.VISIBLE
        val target = titleAnchorOf(subVisible, shareVisible)
        params.removeRule(RelativeLayout.START_OF)
        params.removeRule(RelativeLayout.LEFT_OF)
        params.addRule(RelativeLayout.START_OF, target)
        params.addRule(RelativeLayout.LEFT_OF, target)
        title.layoutParams = params
    }
}
