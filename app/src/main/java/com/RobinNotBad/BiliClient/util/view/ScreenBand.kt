package com.RobinNotBad.BiliClient.util.view

import android.view.View
import android.view.ViewGroup
import java.util.WeakHashMap

/**
 * 按带（band）适配：让每个控件只按**自己在屏幕上的纵向区间**取左右内缩。
 *
 * <h3>为什么要有它</h3>
 * 圆屏中部空间被浪费的根因是「所有控件都吃整页内接安全框」——`safe()` 取的是整段可视区里
 * 四角内缩的最大值，等于圆的内接矩形，中部那一条明明有整屏宽，却也被收成内接框那么窄。
 * `docs/display-samples.md` §7 定的口径是：控件可用横向区间 = `profile.band(yTop, yBottom)`
 * 的 left / right，控件矩形必须整体落在 band 内。
 *
 * <h3>不重复计算（§7 第 2 条）</h3>
 * 一个控件只取一个来源。「谁该吃 band」由纯函数 [BandTraversal.collect] 判定，本类只负责落地：
 *
 * - 纵向滚动容器（RecyclerView / ListView / ScrollView / NestedScrollView）自身**不吃** band，
 *   它的每一行按自己的纵向区间取 band——首尾行自然收得多、中间行几乎不收；
 * - 含纵向滚动容器或豁免项的祖先同样不吃 band（否则整页收一次、行再收一次就叠了两层）；
 * - 其余控件（顶栏、底栏、播放器控制栏、短视频按钮、回复操作栏、弹窗按钮行……）**整块**按自己的
 *   纵向区间取 band；
 * - 背景与视频画面允许铺满：`SurfaceView` / `TextureView` / `VideoView` 整棵子树豁免
 *   （[exempt] 可再手动豁免）。
 *
 * 因此调用方必须**同时**把页面级横向留白清零（只留纵向），否则 band 与 `safe()` 会叠加。
 * 见 [com.RobinNotBad.BiliClient.activity.base.BaseActivity] 的 `refreshWindowBoundsAndUserPadding`。
 *
 * 仅在采用轮廓适配的阅读页安装；其他页面不挂监听。
 * 只改左右 padding、不改高度，所以各行的纵向区间不会因为本类而移动，一轮即可收敛。
 * 已适配的控件把基准 padding 记下来，重复布局时值不变就不再 `setPadding`，不会引发反复 relayout。
 */
object ScreenBand {

    /** 每个控件的基准 padding 与我们上次写下去的值；外部改过 padding 时重新记基准。 */
    private val states = WeakHashMap<View, State>()

    /** 手动豁免的控件（整棵子树不参与 band）。 */
    private val exempted = WeakHashMap<View, Boolean>()

    /** 已挂过监听的根，避免重复挂。 */
    private val installed = WeakHashMap<View, Boolean>()

    private class State(val base: IntArray, val applied: IntArray)

    // ------------------------------------------------------------------ 纯函数（可单测）

    /**
     * 控件在纵向区间 `[yTop, yBottom]`（屏幕坐标）上的左右内缩。
     *
     * @param floor 用户「界面边距」横向百分比算出的下限；显式要求的留白必须保留，
     *              它是常量、与 band 无关，不算重复计算。
     */
    fun horizontalFor(
        profile: ScreenProfile,
        yTop: Int,
        yBottom: Int,
        floor: ScreenProfile.Horizontal
    ): ScreenProfile.Horizontal {
        val band = profile.band(yTop, yBottom)
        return ScreenProfile.Horizontal(
            maxOf(band.left, floor.left),
            maxOf(band.right, floor.right)
        )
    }

    /** 是不是纵向滚动容器（自身不吃 band，行各自吃）。 */
    fun isVerticalScroller(className: String): Boolean = BandTraversal.isVerticalScroller(className)

    /** 是不是允许铺满的控件（视频画面）。 */
    fun isFullBleed(className: String): Boolean = BandTraversal.isFullBleed(className)

    // ------------------------------------------------------------------ 落地

    /** 手动豁免一个控件（整棵子树不参与 band）。 */
    fun exempt(view: View) {
        exempted[view] = true
    }

    /** 恢复一个控件的原始 padding（页面销毁或校准被清除时用不到，弱引用会自己回收）。 */
    fun reset(view: View) {
        val state = states.remove(view) ?: return
        view.setPadding(state.base[0], state.base[1], state.base[2], state.base[3])
    }

    /** 在阅读页铺开各可见行，不观察或读取任何本地校准设置。 */
    fun install(root: View, profile: ScreenProfile, padding: RoundInsets.PaddingPercents) {
        if (installed.put(root, true) != null) return
        val floor = profile.horizontalFloor(padding)
        root.viewTreeObserver.addOnGlobalLayoutListener { apply(root, profile, floor) }
        root.post { apply(root, profile, floor) }
    }

    /** 对一棵子树做一轮按带适配；返回本轮是否改过任何控件的 padding。 */
    fun apply(root: View, profile: ScreenProfile, floor: ScreenProfile.Horizontal): Boolean {
        if (root.width <= 0 || root.height <= 0) return false
        if (root !is ViewGroup) return false
        val targets = ArrayList<View>()
        for (i in 0 until root.childCount) {
            BandTraversal.collect(root.getChildAt(i), CLASS_NAME, VISIBLE, EXEMPT, CHILDREN, targets)
        }
        var changed = false
        for (target in targets) {
            if (applyBand(target, profile, floor)) changed = true
        }
        return changed
    }

    // 遍历用的访问器：提成常量，避免每轮布局都新建 lambda
    private val CLASS_NAME: (View) -> String = { it.javaClass.name }
    private val VISIBLE: (View) -> Boolean = { it.visibility == View.VISIBLE }
    private val EXEMPT: (View) -> Boolean = {
        exempted.containsKey(it) || BandTraversal.isFullBleed(it.javaClass.name)
    }
    private val CHILDREN: (View) -> List<View> = { view ->
        if (view is ViewGroup) {
            val list = ArrayList<View>(view.childCount)
            for (i in 0 until view.childCount) list.add(view.getChildAt(i))
            list
        } else {
            emptyList()
        }
    }

    /** 把 band 落到单个控件上；值没变就不动，避免反复 relayout。 */
    private fun applyBand(
        view: View,
        profile: ScreenProfile,
        floor: ScreenProfile.Horizontal
    ): Boolean {
        if (view.width <= 0 || view.height <= 0) return false
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val insets = horizontalFor(profile, location[1], location[1] + view.height, floor)
        val current = intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        var state = states[view]
        if (state == null || !state.applied.contentEquals(current)) {
            // 首次适配，或者别人（页面自己 / 列表复用）改过 padding：重新记基准，不覆盖别人的修改
            state = State(current, current)
            states[view] = state
        }
        val left = state.base[0] + insets.left
        val right = state.base[2] + insets.right
        if (current[0] == left && current[2] == right) return false
        view.setPadding(left, state.base[1], right, state.base[3])
        states[view] = State(state.base, intArrayOf(left, state.base[1], right, state.base[3]))
        return true
    }
}
