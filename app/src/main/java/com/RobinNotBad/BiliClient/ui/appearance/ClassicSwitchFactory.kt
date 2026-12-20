package com.RobinNotBad.BiliClient.ui.appearance

import android.view.View
import android.view.ViewGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.switchmaterial.SwitchMaterial

/**
 * 「界面风格 = 经典」时，把界面里的 Material 3 开关换成 PR #48 之前的旧开关。
 *
 * ## 为什么要换类
 * 开关的**形状**由控件类决定：MaterialSwitch 画 M3 的胶囊轨道与圆点，SwitchMaterial（AppCompat
 * SwitchCompat 的 Material 皮）画旧版的小轨道。主题属性只能换样式参数，换不了类，
 * 而为了这一个差异去复制 4 个布局、再在页面里按风格选布局，成本更高。
 *
 * ## 为什么不用 LayoutInflater.Factory2（这条路走过，会崩）
 * 曾经在 `BaseActivity.onCreate` 里给 `layoutInflater.factory2` 装钩子，结果一进设置页就抛
 * `IllegalStateException: A factory has already been set on this LayoutInflater`：
 * AppCompat 在 `super.onCreate` 阶段（AppCompatDelegateImpl.installViewFactory）已经装过自己的
 * Factory2，之后任何 setFactory2 都会抛。**AppCompat 页面里不允许在 super.onCreate 之后再 setFactory2。**
 *
 * ## 现在的做法：视图挂上之后就地换
 * 视图树 inflate 完成后，递归找出所有 [MaterialSwitch]，在原位置换成 [SwitchMaterial]：
 * 布局参数、id、文字、选中态、可用态、可见性、背景都抄过去，页面代码照旧按 id 找控件。
 * 挂点三处（都在布局 inflate 之后立刻调用）：
 * - `BaseActivity.onContentChanged`：所有 setContentView 页面（设置搜索页、布局适配页、调试页）；
 * - `SettingsAdapter` / `MessageSettingsAdapter` 的 onCreateViewHolder：设置项列表的开关单元格。
 *
 * ## 为什么不能把 AttributeSet 原样传下去
 * 布局里每个开关都写着 style="@style/Widget.ReBili.SettingsSwitch"，而这个样式的 parent 是
 * Widget.Material3.CompoundButton.MaterialSwitch，里面钉死了 M3 的
 * android:thumb=@drawable/mtrl_switch_thumb / track=@drawable/mtrl_switch_track（实测
 * material-1.12.0.aar）。XML 里的 style 优先级高于 defStyleAttr，照着旧 attrs 构造 SwitchMaterial
 * 会继续画 M3 的轨道。PR #48 之前的开关是**不带 style 属性**的 SwitchMaterial，形状来自主题的
 * switchStyle（@style/SwitchCompatStyle）——所以这里用 `SwitchMaterial(context)` 裸构造，
 * 形状由主题覆盖层换出来的 switchStyle 决定。
 */
object ClassicSwitchFactory {

    /**
     * 经典档更换控件类。严格档只换轨道与滑块，沿用 MaterialSwitch 的点击、拖动及读屏语义。
     */
    fun applyTo(root: View?) {
        if (root == null) return
        val style = UiStyle.current()
        if (!UiStyle.isClassic(style) && !UiStyle.isStrict(style)) return
        val trace = AppearancePerfStats.enabled
        val t0 = if (trace) System.nanoTime() else 0L
        // 惰性分配：不含开关的页面（推荐/详情/评论/历史/收藏等）零列表分配
        var targets: MutableList<MaterialSwitch>? = null
        targets = collect(root, targets)
        val t1 = if (trace) System.nanoTime() else 0L
        if (UiStyle.isStrict(style)) targets?.forEach(WearShapes::toggle) else targets?.forEach(::replace)
        if (trace) {
            AppearancePerfStats.recordSwitchPass(
                collectNs = t1 - t0,
                replaceNs = System.nanoTime() - t1,
                replacedCount = if (UiStyle.isStrict(style)) 0 else (targets?.size ?: 0)
            )
        }
    }

    private fun collect(view: View, out: MutableList<MaterialSwitch>?): MutableList<MaterialSwitch>? {
        if (view is MaterialSwitch) {
            val list = out ?: ArrayList(4)
            list.add(view)
            return list
        }
        var acc = out
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                acc = collect(view.getChildAt(i), acc)
            }
        }
        return acc
    }

    private fun replace(old: MaterialSwitch) {
        val parent = old.parent as? ViewGroup ?: return
        val index = parent.indexOfChild(old)
        val fresh = SwitchMaterial(old.context)
        fresh.id = old.id
        fresh.text = old.text
        fresh.isChecked = old.isChecked
        fresh.isEnabled = old.isEnabled
        fresh.isClickable = old.isClickable
        fresh.visibility = old.visibility
        fresh.background = old.background
        fresh.tag = old.tag
        val lp = old.layoutParams
        parent.removeViewAt(index)
        parent.addView(fresh, index, lp)
    }
}
