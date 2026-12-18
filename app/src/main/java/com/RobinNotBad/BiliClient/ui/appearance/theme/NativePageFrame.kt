package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.RelativeLayout
import com.RobinNotBad.BiliClient.R
import kotlin.math.roundToInt

/** 仅改变原生外框留白、底色与可安全停靠的顶栏约束。不增删/改绑任何业务控件。 */
object NativePageFrame {
    fun apply(root: ViewGroup, page: String, doc: LayoutDocument, appearance: ResolvedAppearance): Boolean {
        if (doc.target != NativeFrameContract.PREFIX + page) return false
        // 只接受根直属的既有原生顶栏，绝不搜索列表、输入区或用户内容。
        val top = (0 until root.childCount).map { root.getChildAt(it) }.singleOrNull { it.id == R.id.top } as? ViewGroup ?: return false
        val nodes = doc.root.children
        if (nodes.size != 2 || nodes.map { it.slot }.toSet() != setOf("header", "body")) return false
        val header = nodes.single { it.slot == "header" }
        val move = nodes.first().slot == "body"
        val changes = if (move) {
            if (page !in NativeFrameContract.dockable || root !is RelativeLayout) return false
            dockingPlan(root, top) ?: return false
        } else emptyList()
        // 先建完所有规则副本再提交，原 Activity 持有的 View、监听器与必需入口均不变。
        for ((view, lp) in changes) view.layoutParams = lp
        fun style(view: View, spec: LayoutNode) {
            spec.paddingHDp?.let {
                val p = (it.coerceIn(0f,12f) * view.resources.displayMetrics.density).roundToInt()
                view.setPadding(view.paddingLeft + p, view.paddingTop, view.paddingRight + p, view.paddingBottom)
            }
            // 不破坏宿主已有的图片、可点击前景或状态 drawable。
            if (view.background == null) ThemeLayoutParser.resolveColorSpec(spec.bg, appearance)?.let(view::setBackgroundColor)
        }
        style(root, doc.root)
        style(top, header)
        if (header.minHeightDp > 0f) {
            top.minimumHeight = maxOf(top.minimumHeight, (header.minHeightDp * top.resources.displayMetrics.density).roundToInt())
        }
        // 只修改已编译页头中标题控件的文字对齐，不读取或重绑标题、时钟、返回操作。
        val align = when (header.gravity) {
            "start" -> Gravity.START
            "center" -> Gravity.CENTER_HORIZONTAL
            "end" -> Gravity.END
            else -> null
        }
        if (align != null) {
            val title = (0 until top.childCount).map { top.getChildAt(it) }.singleOrNull { it.id == R.id.pageName } as? TextView
            if (title != null) title.gravity = (title.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK.inv()) or align
        }
        return true
    }

    private fun dockingPlan(root: RelativeLayout, top: View): List<Pair<View, RelativeLayout.LayoutParams>>? {
        // 未知嵌套约束或页内叠加层不猜测：所有兄弟必须都直接在原顶栏之下。
        val changes = ArrayList<Pair<View, RelativeLayout.LayoutParams>>(root.childCount)
        if (root.childCount < 2) return null
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            val old = child.layoutParams as? RelativeLayout.LayoutParams ?: return null
            val rules = old.rules
            val anchor = if (child === top) RelativeLayout.ALIGN_PARENT_TOP else RelativeLayout.BELOW
            if (rules[anchor] == 0 || (child !== top && rules[anchor] != top.id)) return null
            if (listOf(RelativeLayout.ABOVE, RelativeLayout.BELOW, RelativeLayout.ALIGN_TOP,
                    RelativeLayout.ALIGN_BOTTOM, RelativeLayout.ALIGN_BASELINE, RelativeLayout.CENTER_IN_PARENT,
                    RelativeLayout.CENTER_VERTICAL, RelativeLayout.ALIGN_PARENT_TOP, RelativeLayout.ALIGN_PARENT_BOTTOM)
                    .any { it != anchor && rules[it] != 0 }) return null
            changes += child to RelativeLayout.LayoutParams(old).apply {
                removeRule(anchor)
                if (child === top) addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                else addRule(RelativeLayout.ABOVE, top.id)
            }
        }
        return changes
    }
}
