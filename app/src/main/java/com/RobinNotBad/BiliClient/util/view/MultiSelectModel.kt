package com.RobinNotBad.BiliClient.util.view

/**
 * 多选状态机 + 条目数据（纯逻辑，不依赖 Android，可直接跑 JVM 单测）。
 *
 * <h3>为什么单独抽出来</h3>
 * 弹窗层（[com.RobinNotBad.BiliClient.util.TerminalDialog.multiChoice]）和页面层（各列表页的多选工具条）
 * 之前各写一份「勾选数组 + 计数 + 全选 + 上限」的循环，逻辑相同、细节各不相同：
 * 上限判定有的比 `>=`、有的比 `>`；「全选」在有条目因上限没勾上时该显示「全选」还是「取消全选」，
 * 三道实现给出三个答案。把状态放在这里、界面只读状态，这类分歧就只剩一处。
 *
 * <h3>三条规则</h3>
 * - `selectable[i] == false` 的条目（已下载、队列中之类）永远勾不上，也不计入上限分母；
 * - `limit <= 0` 表示不限；实际能勾多少是 [cap]（= min(上限, 可勾条目数)）；
 * - [allSelected] 判的是「勾满了 [cap]」而不是「勾满了全部条目」——上限 100 选 300 条的列表，
 *   全选之后按钮就得变成「取消全选」，否则再点一次毫无反应，看起来像坏了。
 */
enum class ToggleResult {
    /** 本次点成了勾选。 */
    CHECKED,

    /** 本次点成了取消勾选。 */
    UNCHECKED,

    /** 已经勾到上限，本次没动。 */
    BLOCKED,

    /** 这一条本来就不可勾。 */
    NOT_SELECTABLE
}

/**
 * 多选列表里的一条。
 *
 * @param text       行文字，调用方负责截断（表盘宽度很小，长标题会占满整屏）
 * @param selectable false 表示这一条只展示、勾不上（例如番剧里「已下载」的那一集）
 * @param state      未勾选时右侧状态位要显示的文字（如「已下载」）；勾上之后一律显示 ✓
 * @param tag        调用方自己的数据（一般是列表条目对象），组件不读它，只原样带回来
 */
class MultiSelectItem(
    val text: CharSequence,
    val selectable: Boolean = true,
    val state: CharSequence? = null,
    val tag: Any? = null
)

/**
 * 可折叠的一组（番剧按季分组的场景）。
 *
 * @param title    组标题；null 表示这组不需要组头，也就没有「全选本组」这一行（扁平列表就传 null）
 * @param items    组内条目
 * @param expanded 初始是否展开
 */
class MultiSelectGroup(
    val title: CharSequence? = null,
    val items: List<MultiSelectItem> = emptyList(),
    val expanded: Boolean = false
)

/**
 * 多选状态机。所有方法都是 O(n)，n 是条目数（手表端最多也就几百条）。
 *
 * @param selectable 每条是否可勾，长度就是条目数
 * @param limit      上限，<=0 表示不限
 */
class MultiSelectModel(selectable: BooleanArray, val limit: Int = 0) {

    private val canPick = BooleanArray(selectable.size) { selectable[it] }
    private val picked = BooleanArray(selectable.size)

    /** 条目总数。 */
    val size: Int get() = canPick.size

    /** 可勾条目数（上限的分母）。 */
    val selectableCount: Int
        get() {
            var n = 0
            for (b in canPick) if (b) n++
            return n
        }

    /** 实际能勾多少条：有上限时取上限与可勾数的较小者。 */
    val cap: Int
        get() = if (limit <= 0) selectableCount else minOf(limit, selectableCount)

    fun isSelectable(index: Int): Boolean = index >= 0 && index < canPick.size && canPick[index]

    fun isChecked(index: Int): Boolean = index >= 0 && index < picked.size && picked[index]

    fun count(): Int {
        var n = 0
        for (b in picked) if (b) n++
        return n
    }

    /** 组内已勾数。传越界下标会被忽略。 */
    fun countIn(indices: IntArray): Int {
        var n = 0
        for (i in indices) if (isChecked(i)) n++
        return n
    }

    /** 是否已经勾到 [cap]。 */
    fun isAtCap(): Boolean = cap > 0 && count() >= cap

    /**
     * 直接设某条的勾选态。
     *
     * @return 状态是否真的变了；不可勾、或因上限被拒都返回 false
     */
    fun setChecked(index: Int, checked: Boolean): Boolean {
        if (!isSelectable(index)) return false
        if (checked && !picked[index] && isAtCap()) return false
        val changed = picked[index] != checked
        picked[index] = checked
        return changed
    }

    /** 点一下某条。 */
    fun toggle(index: Int): ToggleResult {
        if (!isSelectable(index)) return ToggleResult.NOT_SELECTABLE
        if (picked[index]) {
            picked[index] = false
            return ToggleResult.UNCHECKED
        }
        if (isAtCap()) return ToggleResult.BLOCKED
        picked[index] = true
        return ToggleResult.CHECKED
    }

    fun clearAll() {
        java.util.Arrays.fill(picked, false)
    }

    /**
     * 全选（受上限截断：勾到 [cap] 为止，剩下的留给下一批）。
     *
     * @return true 表示有可勾条目因上限没勾上，调用方该提示一句
     */
    fun selectAll(): Boolean {
        var budget = cap
        for (i in picked.indices) {
            if (!canPick[i]) {
                picked[i] = false
                continue
            }
            picked[i] = budget > 0
            if (budget > 0) budget--
        }
        return selectableCount > cap
    }

    /** 是否已经勾满 [cap]——「取消全选」的判定口径。 */
    fun allSelected(): Boolean = cap > 0 && count() >= cap

    /**
     * 全选 / 取消全选 的切换。
     *
     * @return true 表示本次全选被上限截断（已清空时返回 false）
     */
    fun toggleAll(): Boolean {
        if (allSelected()) {
            clearAll()
            return false
        }
        return selectAll()
    }

    /** 组内可勾项是否全部已勾；组内一条可勾的都没有时返回 false。 */
    fun groupAllSelected(indices: IntArray): Boolean {
        var any = false
        for (i in indices) {
            if (!isSelectable(i)) continue
            any = true
            if (!isChecked(i)) return false
        }
        return any
    }

    /**
     * 勾上某一组（受上限截断）。
     *
     * @return true 表示组内还有可勾未勾的条目（被上限挡住了）
     */
    fun selectGroup(indices: IntArray): Boolean {
        for (i in indices) if (isSelectable(i) && !isChecked(i)) setChecked(i, true)
        for (i in indices) if (isSelectable(i) && !isChecked(i)) return true
        return false
    }

    /** 清空某一组（不影响其它组）。 */
    fun clearGroup(indices: IntArray) {
        for (i in indices) if (i >= 0 && i < picked.size) picked[i] = false
    }

    /** 已勾下标，升序。 */
    fun selectedIndices(): IntArray {
        val out = ArrayList<Int>(count())
        for (i in picked.indices) if (picked[i]) out.add(i)
        return out.toIntArray()
    }
}
