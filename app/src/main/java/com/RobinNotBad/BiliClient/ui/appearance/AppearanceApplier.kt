package com.RobinNotBad.BiliClient.ui.appearance

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.cardview.widget.CardView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.Logu
import com.google.android.material.R as MaterialR
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * 把当前外观（自定义字体 + 圆角档位 + 卡片描边 + 正文行距）套到界面上。四者共用**同一次**遍历。
 *
 * ## 为什么圆角也要走遍历（而不是主题属性）
 * 曾试过用主题属性做圆角的运行时切换：`<item name="cardCornerRadius">?attr/appCornerRadius</item>`
 * 配合 `theme.applyStyle(覆盖样式)`。**真机实测半径变成 0**——卡片角完全没被裁，
 * 连原来 `@dimen/card_round` 的 6/10dp 都丢了。维度属性的 `?attr/` 间接层在这里没有解析成功。
 * 现在 XML 里圆角就是具体 dimen（默认「方角」），只有选「圆角」时才在运行时覆盖。
 *
 * ## 为什么字体不用 `LayoutInflater.Factory2`（更漂亮的做法）
 * `LayoutInflater.setFactory2()` 只在**从未设过** factory 时可用，否则抛 `IllegalStateException`。
 * 而 `BaseActivity : AppCompatActivity`，AppCompat 已经在 `super.onCreate()` 里装好了自己的
 * factory（还带着 Material 的控件替换，`MaterialButton`/`MaterialCardView` 靠它）。
 * 用自己的 factory 顶掉它会让 `<Button>` 退回普通 Button——比字体问题严重。
 * 公开 API 没有干净办法把两个 factory 串起来，所以走遍历。
 *
 * ## 性能代价（手表优先，必须说清楚）
 * - **三项都没启用时零开销**：字体未装 + 圆角为默认「方角」+ 描边为默认「跟随主题」→
 *   本对象的入口立即 return，一次遍历都不做。默认状态就是这条路径，绝大多数用户付 0 代价。
 * - 启用后：每次 `Activity.onContentChanged()` 跑**一次**遍历，字体、圆角、描边在同一次里处理。
 * - 列表项由 `RecyclerView` 复用、绑定发生在遍历之后，故对遍历中遇到的每个 `RecyclerView`
 *   挂 `OnChildAttachStateChangeListener`，只处理**新挂上来的** item 视图；复用的视图再次挂载时
 *   因 `!==` / `!=` 判断而几乎零成本。
 *
 * 这套代价是**用户主动开启**换来的，不是所有人付。
 */
object AppearanceApplier {

    /** 已经挂过监听器的容器，避免重复挂（弱引用，随 Activity 一起回收）。 */
    private val hookedGroups = WeakHashMap<ViewGroup, Boolean>()

    /** 已派生的带样式字体缓存（NORMAL/BOLD/ITALIC/BOLD_ITALIC）。 */
    private var cachedBase: Typeface? = null
    private val cachedStyled = arrayOfNulls<Typeface>(4)

    /**
     * 把当前外观套到该 Activity 的整个内容视图上。
     *
     * 由 [com.RobinNotBad.BiliClient.activity.base.BaseActivity.onContentChanged] 调用——
     * 那是 `setContentView` 之后必被触发的钩子，能同时覆盖普通布局与 `asyncInflate` 的替换布局。
     */
    fun applyToContentView(
        activity: Activity,
        resolvedOverride: com.RobinNotBad.BiliClient.ui.appearance.theme.ResolvedAppearance? = null
    ) {
        if (UiStyle.isStrict() && resolvedOverride == null) {
            val root = activity.findViewById<View>(android.R.id.content) ?: return
            applyStrict(root)
            // 遍历之后才 addView 的行（设置索引页 asyncInflate、RecyclerView 复用项）同样要补齐严格档样式。
            if (root is ViewGroup) hookStrict(root)
            return
        }
        val trace = AppearancePerfStats.enabled
        val t0 = if (trace) System.nanoTime() else 0L
        val userTypeface = FontStyle.typeface(activity)
        val themeFontPath = resolvedOverride?.fontAssetPath?.value.orEmpty()
        val typeface = userTypeface ?: if (themeFontPath.isNotEmpty() && resolvedOverride != null) {
            com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeAssetManager.loadFont(
                activity.filesDir,
                resolvedOverride.fontOwner,
                themeFontPath
            )
        } else {
            null
        }
        // 默认「方角」时 XML 里就是目标值，不需要任何运行时覆盖 → 只有非默认档才取 radius
        val radius = if (CornerStyle.needsRuntimeOverride()) CornerStyle.radiusPx(activity) else null
        // 描边同理：默认「跟随主题」等于 XML 现值，只有选「细」/「明显」才在运行时覆盖卡片描边
        val stroke = if (CardStrokeStyle.needsRuntimeOverride()) CardStrokeStyle.strokePx(activity) else null
        // 行距同理：默认「标准」= 不动（字号/字族之外没有任何属性可以承载行高，只能运行时设）
        val spacing = if (TextLineSpacing.needsRuntimeOverride()) TextLineSpacing.multiplier() else null
        val skipped = typeface == null && radius == null && stroke == null && spacing == null &&
            ColorScheme.seedPalette(activity) == null && resolvedOverride == null
        if (trace) AppearancePerfStats.recordApplyStart(System.nanoTime() - t0, skipped)
        if (skipped) return
        // L1 验收靠这一行判定「行距档到底进没进遍历」：Debug 包 logcat 里搜 appearance 即可
        if (spacing != null) Logu.d("appearance", "行距档位=compact，倍数=$spacing")

        val root = activity.findViewById<View>(android.R.id.content) ?: return
        val t1 = if (trace) System.nanoTime() else 0L
        apply(root, typeface, radius, stroke, spacing, resolvedOverride)
        if (trace) AppearancePerfStats.recordTraverse(System.nanoTime() - t1)
    }

    /** XML 里显式指定 ButtonStyle 的按钮不会重新读取 materialButtonStyle，需在这里补齐严格档。 */
    private fun applyStrict(view: View) {
        if (view is MaterialButton) {
            val context = view.context
            val primary = ThemeAttrs.color(context, MaterialR.attr.colorPrimary)
            val primaryContainer = ThemeAttrs.color(context, MaterialR.attr.colorPrimaryContainer)
            val onContainer = ThemeAttrs.color(context, MaterialR.attr.colorOnPrimaryContainer)
            val onPrimary = ThemeAttrs.color(context, MaterialR.attr.colorOnPrimary)
            val onSurface = ThemeAttrs.color(context, MaterialR.attr.colorOnSurface)
            fun alpha(color: Int, a: Int) = (a shl 24) or (color and 0x00FFFFFF)
            // 亮色主色较深，玻璃按钮也要配同一套前景。按下时同时切换容器和文字角色。
            val liquid = UiStyle.isLiquid()
            val states = arrayOf(
                intArrayOf(-android.R.attr.state_enabled),
                intArrayOf(android.R.attr.state_pressed),
                intArrayOf()
            )
            val fill = ColorStateList(
                states, intArrayOf(alpha(onSurface, 0x1F), primaryContainer, if (liquid) alpha(primary, 0xEA) else primary)
            )
            val content = ColorStateList(
                states, intArrayOf(alpha(onSurface, 0x61), onContainer, onPrimary)
            )
            val isTextButton = view.backgroundTintList?.defaultColor == android.graphics.Color.TRANSPARENT
            // 显式旧样式可能带有更高的默认下限。保留按钮内缩，多行文字由 wrap_content 撑高。
            val height = view.resources.getDimensionPixelSize(
                if (isTextButton) R.dimen.strict_control_size else R.dimen.strict_button_height
            )
            view.minHeight = height + view.insetTop + view.insetBottom
            view.minimumHeight = view.minHeight
            if (view.icon != null) {
                view.iconSize = view.resources.getDimensionPixelSize(R.dimen.strict_icon_size)
                view.iconPadding = view.resources.getDimensionPixelSize(R.dimen.strict_padding_vertical)
            }
            view.cornerRadius = (view.resources.displayMetrics.density * 999f).toInt()
            view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, view.resources.getDimension(
                if (isTextButton) R.dimen.strict_label_small else R.dimen.strict_label_medium
            ))
            view.rippleColor = ColorStateList.valueOf(
                ThemeAttrs.color(context, MaterialR.attr.colorControlHighlight)
            )
            if (isTextButton) {
                view.backgroundTintList = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
                view.setTextColor(primary)
                view.iconTint = ColorStateList.valueOf(primary)
            } else {
                view.backgroundTintList = fill
                view.setTextColor(content)
                view.iconTint = content
            }
        }
        if (view is MaterialCardView) ColorScheme.seedPalette(view.context)?.applyCard(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) applyStrict(view.getChildAt(index))
        }
    }

    /** 给严格档的每个容器挂层级监听，覆盖遍历之后动态加进来的按钮与嵌套容器。 */
    private fun hookStrict(group: ViewGroup) {
        if (hookedGroups.containsKey(group)) return
        hookedGroups[group] = true
        group.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View, child: View) {
                applyStrict(child)
                if (child is ViewGroup) hookStrict(child)
            }

            override fun onChildViewRemoved(parent: View, child: View) = Unit
        })
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child is ViewGroup) hookStrict(child)
        }
    }

    private fun apply(
        view: View,
        typeface: Typeface?,
        radius: Float?,
        stroke: Float?,
        spacing: Float?,
        resolvedOverride: com.RobinNotBad.BiliClient.ui.appearance.theme.ResolvedAppearance?
    ) {
        if (AppearancePerfStats.enabled) AppearancePerfStats.recordViewVisited()
        val isDslOwned = view.getTag(com.RobinNotBad.BiliClient.R.id.tag_dsl_owned_view) == true
        if (!isDslOwned && (view is MaterialButton || view is MaterialCardView)) {
            val palette = ColorScheme.seedPalette(view.context)
            if (palette != null && !GlassStyle.isEnabled()) {
                when (view) {
                    is MaterialButton -> palette.applyButton(view)
                    is MaterialCardView -> palette.applyCard(view)
                }
            }
        }
        // P4/P6：先套用页面/组件级 ResolvedAppearance 策略，再叠用户显式旧版设置覆盖（保证用户显式设置优先）；
        // Layout DSL v2 自建节点保持主题声明的精确配色/渐变/圆角，不被外层二次覆盖。
        if (!isDslOwned && resolvedOverride != null) {
            applyResolvedSingleView(view, resolvedOverride)
        }
        // 字体与行距都落在 TextView 上，但触发条件不同：字体可能没装、行距可能仍是默认档，
        // 所以「任一非空」才进，别写成只看 typeface != null（那会让行距档整条失效）
        if (view is TextView && (typeface != null || spacing != null)) {
            // 行距不碰按钮：菜单行与整屏大按钮都是 MaterialButton（它本身是 TextView），
            // 收行距会把单行按钮的基线挪位置，看着像「行没对齐」。字体不受这条限制。
            val skipSpacing = view is MaterialButton || isDslOwned
            applyToTextView(view, typeface, if (skipSpacing) null else spacing)
        }
        if (!isDslOwned && radius != null) applyRadius(view, radius)
        if (!isDslOwned && stroke != null) applyStroke(view, stroke)
        if (view is ViewGroup) {
            hookGroup(view, typeface, radius, stroke, spacing, resolvedOverride)
            for (i in 0 until view.childCount) {
                apply(view.getChildAt(i), typeface, radius, stroke, spacing, resolvedOverride)
            }
        }
    }

    /**
     * 给每个 `ViewGroup` 挂 `OnHierarchyChangeListener`，覆盖**遍历之后才加进来**的子视图。
     *
     * 这一条是必需的，不是保险：设置索引页（`SettingMainActivity`）的卡片是在
     * `asyncInflate` 回调里**程序化 `addView`** 加进容器的，发生在本遍历之后；
     * 只在 `onContentChanged` 走一遍的话，那一整页都不会生效。
     * `RecyclerView` 的 item 挂载同样走 `addView`，所以这条也顺带覆盖了列表项，
     * 不需要再单独挂 `OnChildAttachStateChangeListener`。
     *
     * 全工程没有其它地方用 `setOnHierarchyChangeListener`（grep 确认），所以这里直接设置，
     * 不需要链式保留别人的回调。
     */
    private fun hookGroup(
        group: ViewGroup,
        typeface: Typeface?,
        radius: Float?,
        stroke: Float?,
        spacing: Float?,
        resolvedOverride: com.RobinNotBad.BiliClient.ui.appearance.theme.ResolvedAppearance?
    ) {
        if (hookedGroups.containsKey(group)) return
        hookedGroups[group] = true
        if (AppearancePerfStats.enabled) AppearancePerfStats.recordGroupHooked()
        group.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View, child: View) {
                val trace = AppearancePerfStats.enabled
                val t0 = if (trace) {
                    AppearancePerfStats.recordDynamicChildCallback()
                    System.nanoTime()
                } else {
                    0L
                }
                apply(child, typeface, radius, stroke, spacing, resolvedOverride)
                if (trace) AppearancePerfStats.recordTraverse(System.nanoTime() - t0)
            }

            override fun onChildViewRemoved(parent: View, child: View) = Unit
        })
    }

    /**
     * 圆角只作用于卡片与按钮——它们是 XML 里唯一从 `card_round` 取值的控件。
     *
     * **普通 `androidx.cardview.widget.CardView` 也必须处理**：本工程并非只有
     * `MaterialCardView`（实测 `dumpsys activity top` 里两者同时存在，settings 索引页的卡片就是
     * 普通 `CardView`）。普通 CardView 不读 `materialCardViewStyle`，XML 里的
     * `cardCornerRadius` 对它无效，只有 `setRadius()` 能改——漏掉它就会出现
     * 「有的卡片跟着档位变、有的不变」。
     *
     * 分支顺序有意义：`MaterialCardView extends CardView`，必须先匹配子类。
     */
    private fun applyRadius(view: View, radius: Float) {
        when (view) {
            is MaterialCardView -> if (view.radius != radius) {
                view.radius = radius
                if (AppearancePerfStats.enabled) AppearancePerfStats.recordRadiusApplied()
            }
            is CardView -> if (view.radius != radius) {
                view.radius = radius
                if (AppearancePerfStats.enabled) AppearancePerfStats.recordRadiusApplied()
            }
            is MaterialButton -> {
                val px = radius.toInt()
                if (view.cornerRadius != px) {
                    view.cornerRadius = px
                    if (AppearancePerfStats.enabled) AppearancePerfStats.recordRadiusApplied()
                }
            }
        }
    }

    /**
     * 描边只作用于 `MaterialCardView`。
     *
     * 普通 `CardView` 与圆角不同，**没有**描边 API（`strokeWidth` / `strokeColor` 是 Material 加的），
     * 本工程那几处普通 CardView（settings 索引页）靠背景色区分层次，本来就不需要边框。
     * `MaterialButton` 的描边语义是「轮廓按钮」（有没有边由 `strokeColor` 决定），
     * 在这里加粗会把普通按钮画成描边框——那是改变控件类型，不动。
     *
     * 描边颜色沿用主题的 `strokeColor`（`?attr/colorOutlineVariant`），这里只改宽度；
     * 值不变时跳过，避免无谓的 invalidate。
     */
    private fun applyStroke(view: View, strokePx: Float) {
        if (view !is MaterialCardView) return
        val px = strokePx.roundToInt()
        if (view.strokeWidth != px) {
            view.strokeWidth = px
            if (AppearancePerfStats.enabled) AppearancePerfStats.recordStrokeApplied()
        }
    }

    /**
     * 单独设置 TextView 的字体与行距。
     *
     * 字体：**保留它原有的粗体/斜体**——直接 `setTypeface(custom)` 会把 `android:textStyle="bold"`
     * 的效果抹掉（自定义字体是按 NORMAL 解析的），所以要按原样式派生一份。
     *
     * 行距：只改倍数（`setLineSpacing(0f, multiplier)`），不动附加像素。
     * 两者都可能为 null（只开了其中一项），各管各的。
     */
    private fun applyToTextView(textView: TextView, typeface: Typeface?, spacing: Float?) {
        var applied = false
        if (typeface != null) {
            val current = textView.typeface
            val style = current?.style?.and(0x3) ?: Typeface.NORMAL
            val target = styled(typeface, style)
            if (current !== target) {
                textView.typeface = target
                applied = true
            }
        }
        if (spacing != null && textView.lineSpacingMultiplier != spacing) {
            textView.setLineSpacing(0f, spacing)
            applied = true
        }
        if (applied && AppearancePerfStats.enabled) AppearancePerfStats.recordTextApplied()
    }

    private fun applyResolvedSingleView(
        view: View,
        appearance: com.RobinNotBad.BiliClient.ui.appearance.theme.ResolvedAppearance
    ) {
        when (view) {
            is MaterialCardView, is CardView -> {
                com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.applyCard(
                    view,
                    appearance,
                    applyBackgroundColor = true
                )
            }
            is MaterialButton -> {
                com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.applyButton(view, appearance)
                if (appearance.iconOverrides.isNotEmpty() && view.icon != null) {
                    val filesDir = try { view.context?.filesDir } catch (_: Throwable) { null }
                    if (filesDir != null) {
                        com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.applyButtonIconOverride(
                            view,
                            appearance,
                            filesDir
                        )
                    }
                }
            }
            is android.widget.CompoundButton -> {
                com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.applyCompoundButton(view, appearance)
                com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.applyText(view, appearance)
            }
            is TextView -> {
                com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.applyText(view, appearance)
            }
            is android.widget.ImageView -> {
                if (appearance.iconOverrides.isNotEmpty()) {
                    val filesDir = try { view.context?.filesDir } catch (_: Throwable) { null }
                    if (filesDir != null) {
                        com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.applyIconOverride(
                            view,
                            appearance,
                            filesDir
                        )
                    }
                }
            }
        }
    }

    private fun styled(base: Typeface, style: Int): Typeface {
        if (cachedBase !== base) {
            cachedBase = base
            cachedStyled.fill(null)
        }
        cachedStyled[style]?.let { return it }
        val derived = if (style == Typeface.NORMAL) base else Typeface.create(base, style)
        cachedStyled[style] = derived
        return derived
    }
}
