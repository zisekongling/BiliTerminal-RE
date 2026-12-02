package com.RobinNotBad.BiliClient.util.view

import android.app.Activity
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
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
 * 1. 绝不占用时钟本身的位置——方屏贴在时钟左侧，圆屏落到标题那一行的右端；
 * 2. 不改标题的 topMargin（只动 START_OF / LEFT_OF 两个横向规则）；
 * 3. 不在时钟上加任何监听器。
 */
object TopbarActions {

    /**
     * 圆屏模式下胶囊离表盘边缘让出的比例（屏宽百分比）。
     *
     * 标题那一行在表盘上半部，圆边收得很急（180dp 的表盘上约 15dp、300dp 上约 25dp），
     * 贴死屏幕右端会被表盘切掉一截。让 8% 后胶囊刚好落在圆内，同时与居中的标题
     * 还留得下几 dp 的间隙（标题自己带着 18% 屏宽的内边距）。
     */
    private const val ROUND_EDGE_RATIO = 0.08f

    /** 胶囊的落点：方屏贴时钟左边，圆屏贴标题那一行的右侧。 */
    enum class Placement { BESIDE_CLOCK, TITLE_ROW }

    /** 圆屏（时钟被居中挪到上一行）时落到标题行，否则贴时钟左边。纯函数，便于单测。 */
    fun placementOf(roundMode: Boolean): Placement =
        if (roundMode) Placement.TITLE_ROW else Placement.BESIDE_CLOCK

    /** 标题的右边界该让给谁：最靠左的可见按钮；都没显示就还给时钟。纯函数，便于单测。 */
    fun titleAnchorOf(subVisible: Boolean, shareVisible: Boolean): Int = when {
        subVisible -> R.id.btn_sub
        shareVisible -> R.id.btn_share
        else -> R.id.timeText
    }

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
        anchorTitle(activity)
    }

    /** 隐藏胶囊（自己的内容、未登录、状态取不到时都不显示入口）。 */
    fun hidePill(activity: Activity) {
        activity.findViewById<View>(R.id.btn_sub)?.visibility = View.GONE
        anchorTitle(activity)
    }

    /** 换订阅状态：文案与配色一起换。 */
    fun setSubscribed(activity: Activity, button: TextView?, subscribed: Boolean) {
        if (button == null) return
        button.setText(
            if (subscribed) R.string.msg_sub_subscribed else R.string.text_sub_toggle_subscribe
        )
        button.setBackgroundResource(
            if (subscribed) R.drawable.topbar_pill_on else R.drawable.topbar_pill
        )
        button.setTextColor(ContextCompat.getColor(activity, R.color.colorPrimary))
    }

    private fun isRoundMode(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)

    private fun place(button: TextView, placement: Placement) {
        val params = button.layoutParams as? RelativeLayout.LayoutParams ?: return
        params.removeRule(RelativeLayout.START_OF)
        params.removeRule(RelativeLayout.LEFT_OF)
        params.removeRule(RelativeLayout.ALIGN_PARENT_END)
        params.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT)
        params.removeRule(RelativeLayout.CENTER_VERTICAL)
        params.removeRule(RelativeLayout.ALIGN_BASELINE)
        params.removeRule(RelativeLayout.ALIGN_END)
        if (placement == Placement.TITLE_ROW) {
            // 与标题同一水平线（基线对齐），横向贴圆屏右侧的安全区：
            // 圆屏下标题上下各留了 18% 屏宽的 padding，按 TOP+BOTTOM 对齐会把胶囊撑成一根高条；
            // 而锚到标题框右端又不对——标题框被 WRAP_CONTENT 撑到父宽时右端就在屏幕边上，
            // 胶囊会被表盘边缘切掉。所以自己按屏宽让出一条（见 ROUND_EDGE_RATIO）。
            params.addRule(RelativeLayout.ALIGN_BASELINE, R.id.pageName)
            params.addRule(RelativeLayout.ALIGN_PARENT_END)
            params.addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
        } else {
            params.addRule(RelativeLayout.START_OF, R.id.timeText)
            params.addRule(RelativeLayout.LEFT_OF, R.id.timeText)
            params.addRule(RelativeLayout.CENTER_VERTICAL)
        }
        val margin = if (placement == Placement.TITLE_ROW) {
            (button.resources.displayMetrics.widthPixels * ROUND_EDGE_RATIO).toInt()
        } else {
            ToolsUtil.dp2px(4f)
        }
        params.marginEnd = margin
        params.rightMargin = margin
        button.layoutParams = params
    }

    /**
     * 把标题右边界让给最靠左的可见按钮。
     *
     * 只在按钮真的显示时才改锚点：GONE 的锚点宽度为 0，若在 XML 里就让标题指过去，别的页面
     * 的标题会被拽到右边缘、压在时钟上（分享按钮当初就踩过这个坑）。
     *
     * 圆屏下标题是居中排的（CENTER_HORIZONTAL + 左右各留 18% 屏宽 padding），再叠一条
     * START_OF 会与居中规则打架，因此这一档不动锚点——标题本来就在中间那条窄带里。
     */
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
