package com.RobinNotBad.BiliClient.adapter.video

import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.util.view.DragSelectTarget
import com.RobinNotBad.BiliClient.util.view.SelectionStyle

/**
 * 多选列表的公共基类（26.12.05 抽出来）。
 *
 * 谁在用：收藏夹视频列表 [VideoCardAdapter]、下载列表 [DownloadAdapter]、缓存列表
 * [CacheListAdapter]、缓存文件夹页 [LocalFolderAdapter]。它们原先各自写一份 `selectionMode`
 * 字段与「主色 + 加粗」的绘制，现在只留 [SelectionStyle] 一处实现。
 *
 * 约定：**勾中哪些条目由页面持有**（`selectedAids` / `selectedIds` / `selectedVideoTitles`
 * 这类集合），适配器只在绑定时按集合画样式，不在内部维护勾选状态——删除、刷新、重排之后
 * 集合仍然对得上，也不会出现页面与列表两份真相。
 *
 * 两个入口：整行（顺便清压暗）与只改文字。视觉口径与理由见 [SelectionStyle]。
 */
abstract class SelectionAdapter<VH : RecyclerView.ViewHolder> : RecyclerView.Adapter<VH>(),
    DragSelectTarget {

    /**
     * 多选模式开关。
     *
     * 打开后条目点击 / 长按改由页面处理成勾选切换，列表这边只负责按选中集合画样式；
     * 关掉即恢复正常点击。
     */
    var selectionMode: Boolean = false

    /**
     * 拖动连选的起手回调（26.12.11）：多选态长按落在第 position 行时调它，position 是
     * **适配器行下标**（不是业务下标）。
     *
     * 为 null 时（页面没装拖动连选）长按维持老行为——切换这一条的勾选。装了之后长按不再
     * 切换勾选，改由 [com.RobinNotBad.BiliClient.util.view.DragSelectTouch] 接管整串手势：
     * 落点只加不减、滑过的按开关语义处理。
     *
     * 返回 false = 这一行起不了手势（分隔行、占位列），此时回落到原来的长按行为，
     * 不会出现「长按了却什么也没发生」。
     */
    var onSelectionDragStart: ((position: Int) -> Boolean)? = null

    /**
     * 拖动连选中「把第 position 行翻一下」的实际动作，页面接到自己的 toggle 上
     * （如收藏夹的 toggleSelected）。为 null 时拖动连选整个不生效。
     */
    var onSelectionDragToggle: ((position: Int) -> Unit)? = null

    /**
     * 多选态长按的统一入口：装了拖动连选就从这里起手，否则走 [ifNotDragging]（原来的切换勾选）。
     *
     * 调用方（四个子类的长按监听）只管把「这一行是第几行」和自己原来的长按动作传进来，
     * 多选态的判定与分流收在这一处，免得四份拷贝各写一遍还各漏一处。
     *
     * 非多选态一律走 [ifNotDragging]：拖动连选只属于多选，常态长按仍是弹菜单 / 进多选。
     */
    protected fun handleLongPress(rowPosition: Int, ifNotDragging: () -> Unit) {
        val start = onSelectionDragStart
        if (selectionMode && start != null && start.invoke(rowPosition)) return
        ifNotDragging()
    }

    /**
     * 拖动连选经过第 position 行：锚点只加不减，滑过按开关语义。
     *
     * 通用逻辑收在这里，子类只需回答两个问题——这一行能不能选（[isSelectableRow]）、
     * 现在选没选中（[isRowSelected]）——真正的翻转动作由页面经 [onSelectionDragToggle] 提供，
     * 保证与单击勾选走同一条路径（选中集合、提示栏、上限都在那一处维护）。
     */
    override fun dragSelectAt(position: Int, anchor: Boolean): Boolean {
        if (!selectionMode) return false
        val toggle = onSelectionDragToggle ?: return false
        if (!isSelectableRow(position)) return false
        if (anchor && isRowSelected(position)) return true
        toggle.invoke(position)
        return true
    }

    /** 这一行是不是可选条目（分隔行 / 占位行 / 表头返回 false）。默认整行可选。 */
    protected open fun isSelectableRow(position: Int): Boolean = true

    /** 这一行现在是否已勾选。默认当作没选——那样锚点会先勾一次，对幂等的页面无害。 */
    protected open fun isRowSelected(position: Int): Boolean = false

    /** 画一行的选中态（含整行透明度兜底），适用于整卡式条目。 */
    protected fun applySelection(holder: RecyclerView.ViewHolder, label: TextView, selected: Boolean) {
        SelectionStyle.apply(holder, label, selectionMode, selected)
    }

    /** 只改文字的选中态，不碰整行透明度。 */
    protected fun applySelection(label: TextView, selected: Boolean) {
        SelectionStyle.apply(label, selectionMode, selected)
    }
}
