package com.RobinNotBad.BiliClient.ui.appearance.theme

/** Bounded, host-fed menu surface. A package can style entries but cannot invent a destination. */
object MenuSurfaceContract {
    const val TARGET = "menu.surface"
    const val CAPABILITY = "menu.surface_v1"
    const val FAN_CAPABILITY = "menu.fan_v1"
    fun validate(doc: LayoutDocument, target: String, def: ThemeDefinition? = null): List<String> {
        val errors = mutableListOf<String>()
        if (target != TARGET) {
            if (doc.target == TARGET) errors += "menu.surface 不得映射到别的页面"
            fun visit(n: LayoutNode) {
                if (n.menuGeometry != null) errors += "menuGeometry 只允许在 menu.surface 根节点"
                if (n.itemsSource?.startsWith("menu.") == true || n.bind?.startsWith("menu.") == true)
                    errors += "动态菜单绑定只允许在 menu.surface"
                n.children.forEach(::visit)
            }
            visit(doc.root)
            return errors
        }
        val r = doc.root
        if (doc.target != TARGET || doc.dslVersion != 2 || (def != null && CAPABILITY !in def.manifest.requires)) {
            errors += "menu.surface 需要显式 target=menu.surface、dslVersion=2 和 requires: menu.surface_v1"
        }
        if (r.type != "radial" || r.itemsSource != "menu.enabled" || r.radialStart != 0f || r.radialSweep != 360f ||
            r.pageSize !in setOf(4,6,8) || r.activation !in setOf("tap","doubleTap") ||
            r.children.size != 1 || r.action != null || r.bind != null) {
            errors += "menu.surface 根须为完整 radial；items=menu.enabled，pageSize=4/6/8，activation=tap/doubleTap，且只含一个模板"
        }
        if (r.menuGeometry != null && r.menuGeometry !in setOf("wheel", "fan")) errors += "menuGeometry 仅支持 wheel 或 fan"
        if (r.menuGeometry == "fan" && def != null && FAN_CAPABILITY !in def.manifest.requires)
            errors += "扇叶菜单须声明 requires: menu.fan_v1"
        if (r.children.any { it.menuGeometry != null }) errors += "menuGeometry 只允许在 menu.surface 根节点"
        val t = r.children.singleOrNull()
        if (t == null || t.type != "button" || t.bind != "menu.label" || t.action != null ||
            t.children.isNotEmpty() || t.svgAsset != null || t.itemsSource != null) {
            errors += "动态菜单模板须为 bind=menu.label 的叶子 button；不允许主题指定动作或读取私有数据"
        }
        return errors
    }
}

sealed class MenuCell {
    data class Entry(val index: Int) : MenuCell()
    /** 保留物理角度的空槽，不绘制、不聚焦，也不接收点击。 */
    object Empty : MenuCell()
    object Previous : MenuCell()
    object Next : MenuCell()
}

/** Every real item appears exactly once in input order. Top/bottom paging cells and equal angles coexist. */
object MenuPages {
    fun plan(count: Int, capacity: Int, mode: MenuWheelV2.Paging = MenuWheelV2.Paging.ADAPTIVE): List<List<MenuCell>> {
        require(capacity in setOf(4,6,8))
        if (count <= 0) return emptyList()
        if (mode == MenuWheelV2.Paging.FIXED_POLES_CYCLIC) {
            if (count <= 8) return listOf(List(count) { MenuCell.Entry(it) })
            // 固定 8 个几何位置；只留空末页缺的目的地，上下翻始终可见。
            return List((count - 1) / 6 + 1) { page ->
                var item = page * 6
                List(8) { slot ->
                    when (slot) {
                        0 -> MenuCell.Previous
                        4 -> MenuCell.Next
                        else -> if (item < count) MenuCell.Entry(item++) else MenuCell.Empty
                    }
                }
            }
        }
        val out = mutableListOf<List<MenuCell>>()
        var start = 0
        while (start < count) {
            val prev = start > 0
            val free = capacity - if (prev) 1 else 0
            val next = count - start > free
            val take = minOf(count - start, free - if (next) 1 else 0)
            val cells = take + (if (prev) 1 else 0) + (if (next) 1 else 0)
            var item = start
            out += List(cells) { index ->
                when {
                    prev && index == 0 -> MenuCell.Previous
                    next && index == cells / 2 -> MenuCell.Next
                    else -> MenuCell.Entry(item++)
                }
            }
            start += take
        }
        return out
    }

    /** 只接受宿主的上下翻页动作；旧分页到边界就停，新分页首尾相接。 */
    fun turn(page: Int, pages: Int, cell: MenuCell, mode: MenuWheelV2.Paging): Int {
        if (pages <= 1) return 0
        val current = page.coerceIn(0, pages - 1)
        val cyclic = mode == MenuWheelV2.Paging.FIXED_POLES_CYCLIC
        return when (cell) {
            MenuCell.Previous -> if (current > 0) current - 1 else if (cyclic) pages - 1 else 0
            MenuCell.Next -> if (current < pages - 1) current + 1 else if (cyclic) 0 else current
            else -> current
        }
    }
}

/** Touch-only two-tap confirmation, scoped to the same cell/page/generation. */
class MenuActivation {
    private var lastId: Int? = null
    private var lastAt = 0L
    fun reset() { lastId = null }
    fun click(id: Int, time: Long, timeout: Long, doubleTap: Boolean, accessibilityOrKeyboard: Boolean): Boolean {
        if (!doubleTap || accessibilityOrKeyboard) { reset(); return true }
        val twice = lastId == id && time - lastAt in 0..timeout
        if (twice) reset() else { lastId = id; lastAt = time }
        return twice
    }
}
