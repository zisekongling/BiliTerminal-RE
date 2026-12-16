package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.RobinNotBad.BiliClient.R
import kotlin.math.roundToInt

/**
 * 声明式页面布局运行时执行器（首版安全边界）：
 *
 * 允许在宿主授权范围内：
 * 1. 控制非必要组件的显示/隐藏（如顶栏时钟 `topbar_clock`、非关键辅助栏），**永久禁止隐藏返回入口与必留关键操作**；
 * 2. 在同一 `LinearLayout` 父容器内按 `reorderedComponents` 重排已注册组件，绝不破坏 `RelativeLayout`/`ConstraintLayout` 约束；
 * 3. 按 `layoutTemplate`（如 `compact`）微调顶栏/内容紧凑间距。
 *
 * 未声明布局覆写时直接零开销返回。
 */
object DeclarativeLayoutApplier {

    /** 无论任何主题或页面如何声明，都永久禁止隐藏的关键组件语义 ID。 */
    private val PERMANENTLY_PROTECTED_COMPONENT_IDS: Set<String> = setOf(
        "topbar_back",
        "topbar_title",
        "action_play_pause"
    )

    /** 运行时二次保护：禁止把这些核心 View ID 置为 GONE。 */
    private val PROTECTED_VIEW_IDS: Set<Int> = setOf(
        R.id.top,
        R.id.pageName
    )

    /** 语义组件 ID → 常见稳定 View ID 映射表（同时也支持 `tag = "theme_comp:<id>"` 任意扩展）。 */
    private val COMPONENT_TO_VIEW_ID: Map<String, Int> = mapOf(
        "topbar_clock" to R.id.timeText,
        "bottom_bar" to R.id.multiEntryBar
    )

    /**
     * 纯函数：根据宿主 [PageDescriptor] 的白名单与必留组件约束，过滤出安全可执行的 [ResolvedPageLayout]。
     */
    fun computeSafeLayoutPlan(
        pageDesc: PageDescriptor?,
        rawHidden: Set<String>,
        rawOrder: List<String>,
        rawTemplate: String?
    ): ResolvedPageLayout {
        if (pageDesc?.isolatedTheme == true) return ResolvedPageLayout()

        val protectedIds = PERMANENTLY_PROTECTED_COMPONENT_IDS + (pageDesc?.requiredComponents ?: emptySet())
        val safeHidden = rawHidden.filterTo(LinkedHashSet()) { id ->
            id.isNotBlank() && id !in protectedIds
        }

        val allowed = pageDesc?.allowedComponents
        val safeOrder = rawOrder
            .map { it.trim() }
            .filter { it.isNotEmpty() && (allowed == null || allowed.isEmpty() || it in allowed || it in COMPONENT_TO_VIEW_ID) }
            .distinct()

        val safeTemplate = rawTemplate?.trim()?.takeIf { tpl ->
            tpl.isNotEmpty() && (pageDesc == null || pageDesc.allowedTemplates.isEmpty() || tpl in pageDesc.allowedTemplates)
        }

        return ResolvedPageLayout(
            layoutTemplate = safeTemplate,
            hiddenComponents = safeHidden,
            reorderedComponents = safeOrder
        )
    }

    /**
     * 纯函数：给定当前容器内子组件 ID 列表和主题期望顺序，计算稳定的最终顺序。
     * - 仅重排同时出现在当前容器与 `requestedOrder` 中的项；
     * - 未提及的兄弟项保持原有相对顺序紧随其后；
     * - 忽略不存在或重复的 ID。
     */
    fun computeReorderedIds(currentIds: List<String>, requestedOrder: List<String>): List<String> {
        if (currentIds.size <= 1 || requestedOrder.isEmpty()) return currentIds
        val currentSet = currentIds.toSet()
        val prioritized = requestedOrder.distinct().filter { it in currentSet }
        if (prioritized.size <= 1 && prioritized.firstOrNull() == currentIds.firstOrNull()) {
            return currentIds
        }
        val prioritizedSet = prioritized.toSet()
        val remaining = currentIds.filter { it !in prioritizedSet }
        return prioritized + remaining
    }

    /** 将已过滤的 [ResolvedPageLayout] 安全应用到 Activity 的真实内容视图。 */
    fun apply(activity: Activity, appearance: ResolvedAppearance) {
        val plan = appearance.pageLayout
        if (plan.isEmpty) return
        val content = activity.findViewById<View>(android.R.id.content) ?: return

        // 1. 非必要组件显隐（严格保护返回入口与顶栏标题）
        for (compId in plan.hiddenComponents) {
            if (compId in PERMANENTLY_PROTECTED_COMPONENT_IDS) continue
            val target = findComponentView(content, compId) ?: continue
            if (target.id in PROTECTED_VIEW_IDS) continue
            if (target.visibility != View.GONE) {
                target.visibility = View.GONE
            }
        }

        // 2. 同 LinearLayout 父容器内的安全组件重排
        if (plan.reorderedComponents.size >= 2) {
            reorderInSameLinearLayout(content, plan.reorderedComponents)
        }

        // 3. 布局模板微调（compact 模式适度收紧顶栏高度与边距，保护圆屏安全区）
        if (plan.layoutTemplate == "compact") {
            val topbar = content.findViewById<View>(R.id.top)
            if (topbar != null && topbar.layoutParams != null && topbar.layoutParams.height > 0) {
                val minPx = (28 * activity.resources.displayMetrics.density).roundToInt()
                val targetH = (topbar.layoutParams.height * 0.85f).roundToInt().coerceAtLeast(minPx)
                if (topbar.layoutParams.height != targetH) {
                    topbar.layoutParams.height = targetH
                    topbar.requestLayout()
                }
            }
        }
    }

    private fun findComponentView(root: View, componentId: String): View? {
        val byTag = root.findViewWithTag<View>("theme_comp:$componentId")
        if (byTag != null) return byTag
        val resId = COMPONENT_TO_VIEW_ID[componentId] ?: return null
        return root.findViewById(resId)
    }

    private fun reorderInSameLinearLayout(root: View, requestedOrder: List<String>) {
        val resolved = LinkedHashMap<String, View>()
        for (compId in requestedOrder) {
            val v = findComponentView(root, compId) ?: continue
            resolved[compId] = v
        }
        if (resolved.size < 2) return

        // 按父容器分组，只对同属一个 LinearLayout 的直接子 View 重排
        val byParent = LinkedHashMap<LinearLayout, MutableList<Pair<String, View>>>()
        for ((compId, view) in resolved) {
            val parent = view.parent as? LinearLayout ?: continue
            byParent.getOrPut(parent) { ArrayList() }.add(compId to view)
        }
        for ((parent, entries) in byParent) {
            if (entries.size < 2) continue
            val viewToKey = entries.associate { (k, v) -> v to k }
            val currentChildren = (0 until parent.childCount).map { parent.getChildAt(it) }
            val currentKeys = currentChildren.mapIndexed { idx, v -> viewToKey[v] ?: "__other_$idx" }
            val keyToChild = currentKeys.zip(currentChildren).toMap()
            val finalOrder = computeReorderedIds(currentKeys, requestedOrder)
            if (finalOrder == currentKeys) continue

            val savedParams = currentChildren.associateWith { it.layoutParams }
            parent.removeAllViews()
            for (k in finalOrder) {
                val child = keyToChild[k] ?: continue
                val lp = savedParams[child]
                if (lp != null) parent.addView(child, lp) else parent.addView(child)
            }
        }
    }
}
