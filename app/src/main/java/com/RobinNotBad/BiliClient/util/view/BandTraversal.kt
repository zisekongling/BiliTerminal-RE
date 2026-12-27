package com.RobinNotBad.BiliClient.util.view

/**
 * 「谁该吃 band」的判定——**纯函数**，不碰任何 Android 类型，可以直接在 JVM 单测里跑。
 *
 * 规则（`docs/display-samples.md` §7 第 2 条「不重复计算」）：
 *
 * - 不可见的节点整棵跳过（返回 0，不影响祖先的判定）；
 * - 手动豁免、或允许铺满的控件（视频画面）整棵子树豁免，祖先**不再**收缩；
 * - 纵向滚动容器自身不吃 band，它的每一行各自吃——首尾行收得多、中间行几乎不收；
 * - 子孙里只要有滚动容器或豁免项，就下钻到更细的一层去落 band；
 * - 其余节点（顶栏、底栏、控制栏、弹窗按钮行、列表行……）**整块**按自己的纵向区间吃 band，
 *   并且标记为「已处理」，祖先因此不会再叠一层。
 *
 * 关键点：返回的「已处理」与「这次有没有真的改 padding」无关。哪怕算出来的内缩恰好等于现有
 * padding（一个像素都不用动），它也照样算处理过，否则父级会误以为没人管、再收一次。
 *
 * 单趟遍历：每个节点只访问一次，用 [SPECIAL] 位告诉父级「我这棵子树里有需要更细一层处理的东西」。
 */
object BandTraversal {

    /** 这一层已经处理过（自己或更细的层级已经吃到 band），祖先不用再收。 */
    const val HANDLED = 1

    /** 这棵子树里有纵向滚动容器或豁免项，祖先不能整块收缩。 */
    const val SPECIAL = 2

    /** 纵向滚动容器的类名后缀；横向滚动容器不算（它的子项各有自己的纵向区间）。 */
    val VERTICAL_SCROLLER_SUFFIXES = listOf(
        "RecyclerView", "ListView", "ScrollView", "NestedScrollView", "ExpandableListView"
    )

    /** 允许铺满屏幕、不参与越界判定的类名后缀（§7 第 5 条：背景与视频画面允许铺满）。 */
    val FULL_BLEED_SUFFIXES = listOf("SurfaceView", "TextureView", "VideoView")

    /** 是不是纵向滚动容器（自身不吃 band，行各自吃）。 */
    fun isVerticalScroller(className: String): Boolean {
        if (className.endsWith("HorizontalScrollView")) return false
        return VERTICAL_SCROLLER_SUFFIXES.any { className.endsWith(it) }
    }

    /** 是不是允许铺满的控件（视频画面）。 */
    fun isFullBleed(className: String): Boolean = FULL_BLEED_SUFFIXES.any { className.endsWith(it) }

    /**
     * 遍历一棵子树，把「该吃 band 的节点」收集到 [out]。
     *
     * @return [HANDLED] / [SPECIAL] 的按位或；0 表示整棵子树不可见、什么都没做。
     */
    fun <T> collect(
        node: T,
        className: (T) -> String,
        visible: (T) -> Boolean,
        exempt: (T) -> Boolean,
        children: (T) -> List<T>,
        out: MutableList<T>
    ): Int {
        if (!visible(node)) return 0
        if (exempt(node)) return HANDLED or SPECIAL
        val isScroller = isVerticalScroller(className(node))
        val kids = children(node)
        if (!isScroller && kids.isEmpty()) {
            // 叶子：整块按自己的纵向区间收
            out.add(node)
            return HANDLED
        }
        val local = ArrayList<T>()
        var flags = 0
        for (kid in kids) {
            flags = flags or collect(kid, className, visible, exempt, children, local)
        }
        if (isScroller || (flags and SPECIAL) != 0) {
            // 自己是滚动容器，或者子孙里有更细的一层要处理：只把子孙的落点带上去
            out.addAll(local)
            return HANDLED or SPECIAL
        }
        // 子孙里既没有滚动容器也没有豁免项：整块按自己的纵向区间收，丢掉子孙那层
        out.add(node)
        return HANDLED
    }
}
