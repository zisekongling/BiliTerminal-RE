package com.RobinNotBad.BiliClient.util.view

import android.graphics.Typeface
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import java.util.WeakHashMap

/**
 * 列表多选的「选中态」画法（26.12.05 从四个适配器里抽出来）。
 *
 * 视频卡（[com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder]）、下载列表、缓存列表、
 * 文件夹页原先各写一份，口径本来就一致：选中走「主色 + 加粗」，未选中回常态色与常规字重。
 * 下面几条是踩过坑定下来的，改的时候别打破：
 *
 * - **行首不加任何引导符**：`▸`（U+25B8）在部分手表系统字体里没有字形，行首会变方块
 *   （反馈 #265 的「左侧有个不明字符」），换个字符只是把运气挪到别的设备上。
 * - **不整卡压暗**：`itemView.alpha` 会把封面、UP 名、时长一起弄灰，暗色主题下糊成一片
 *   （反馈 #140）。这里只在画样式时把 alpha 归 1，算兜底清掉旧样式。
 * - **加粗走 `setTypeface(typeface, style)`**，不用 `paint.isFakeBoldText`：前者会正常触发
 *   重新测量，且把当前 typeface 传回去能保住布局里声明的字体族（为 null 时等于默认族）。
 * - **不用复选框**：`cell_video_local.xml` 里的 `checkbox_select` 会把内容整体右移，
 *   而几个列表本来就是「主色 + 加粗」这一套，同一种视觉更不容易看懵。
 */
object SelectionStyle {

    /**
     * 每个标题 / 名称 TextView 的「常态文字色」，按 view 各记一份。
     *
     * 必须记住第一次读到的值：多选时标题已被改成主色，现读 `currentTextColor` 会把主色
     * 当成常态色一路污染下去。弱引用键保证 holder 回收后不把 View 吊在这里。
     */
    private val normalColors = WeakHashMap<TextView, Int>()

    /** 取（并记住）[label] 的常态文字色。 */
    fun normalColorOf(label: TextView): Int = normalColors.getOrPut(label) { label.currentTextColor }

    /**
     * 画一行的选中态，并把整行透明度归 1（兜底清掉旧版本留下的压暗）。
     *
     * @param holder 当前行，用来清 alpha
     * @param label 该行承载标题 / 名称的 TextView
     * @param selectionMode 当前是否处于多选
     * @param selected 这一条是否被勾中
     */
    fun apply(holder: RecyclerView.ViewHolder, label: TextView, selectionMode: Boolean, selected: Boolean) {
        val normal = normalColorOf(label)
        holder.itemView.alpha = 1f
        paint(label, normal, selectionMode, selected)
    }

    /** 只改文字、不碰整行透明度（文件夹页那条路径历史上就没有压暗）。 */
    fun apply(label: TextView, selectionMode: Boolean, selected: Boolean) {
        paint(label, normalColorOf(label), selectionMode, selected)
    }

    private fun paint(label: TextView, normal: Int, selectionMode: Boolean, selected: Boolean) {
        if (!selectionMode) {
            label.setTextColor(normal)
            label.setTypeface(label.typeface, Typeface.NORMAL)
            return
        }
        label.setTextColor(if (selected) ColorScheme.PRIMARY else normal)
        label.setTypeface(label.typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
    }
}
