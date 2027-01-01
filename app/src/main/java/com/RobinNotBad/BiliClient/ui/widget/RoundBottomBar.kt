package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.view.RoundBottomBarPolicy
import com.RobinNotBad.BiliClient.util.view.RoundGeometry
import com.RobinNotBad.BiliClient.util.view.WatchChrome
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * 底栏的圆屏适配（26.12.11，对应设计稿 `design/watch-bars/bottom.html` 的 A 方案「弦内避让」）。
 *
 * <h3>为什么底栏需要单独一套</h3>
 * 圆屏适配（`player_ui_round`）以前只管顶栏：`BaseActivity.setRound()` 只挪 pageName 与
 * timeText，全仓**没有任何一处**处理底栏（唯一的例外是 `DownloadListActivity` 自己手写了一段
 * 下载条浮层）。于是 13 份带底栏的布局在圆屏上原样贴着屏幕底边画：底边弦宽比屏宽窄得多，
 * 两端按钮正好落在被圆切掉的那块里。
 *
 * <h3>两个动作</h3>
 * 1. [inset]：把通栏底栏的左右内缩到「栏身中线所在高度的弦宽」，并在两侧做渐隐，
 *    保证**整条底栏的内容**都落在圆内。方屏原样不动。
 * 2. [Overflow.install]：圆屏下按钮排不下（180dp 表盘上底栏可用宽度约 134dp，而缓存页
 *    非多选态要排 6~7 颗按钮，实测要 200dp+），按优先级与弦宽预算留几颗、其余收进 ⋯。
 *    ⋯ 点开是工程统一的 [TerminalDialog] 菜单，条目直接复用原按钮的文字与点击逻辑
 *    （`performClick()`），**不复制任何业务判断**。
 *
 * <h3>不改的东西</h3>
 * 方屏一律直接 return，行为与改动前完全一致；底栏自身的可见性、动画、随列表收放都不受影响
 * （页面每次改完可见性后调一次 [Overflow.refresh] 即可）。
 */
object RoundBottomBar {

    /** 与顶栏和全局留白统一使用圆屏适配的有效状态。 */
    fun isRound(context: Context): Boolean = RoundScreenCompat.isRoundModeEnabled(context)

    /** 两侧渐隐占底栏宽度的比例（设计稿 A 方案约 10% 起淡）。 */
    private const val FADE_FRACTION = 0.10f

    /** 圆屏下底栏左右内边距的上限：布局里的 6dp 叠上弦宽内缩后会把 3 颗动作挤没。 */
    private const val ROUND_SIDE_PADDING_DP = 3f

    private val originals = WeakHashMap<View, IntArray>()
    private val appliedInset = WeakHashMap<View, Int>()
    private val faded = WeakHashMap<View, Boolean>()
    private val installed = WeakHashMap<View, Boolean>()
    private val compacted = WeakHashMap<View, String>()
    private val fixedLineBox = WeakHashMap<TextView, Boolean>()

    private fun compactSignature(view: View): String = buildString {
        if (view is TextView) {
            append(view.visibility).append(':').append(view.text).append(';')
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child is TextView) {
                    append(child.id).append('=').append(child.visibility).append(':').append(child.text).append(';')
                }
            }
        }
    }

    private fun maybeCompact(activity: BaseActivity, bar: View) {
        if (!WatchChrome.isTight(activity)) return
        if (bar !is ViewGroup && bar !is TextView) return
        val sig = compactSignature(bar)
        if (compacted[bar] == sig) return
        compacted[bar] = sig
        if (bar is ViewGroup) {
            compactTextButtons(bar)
        } else if (bar is TextView) {
            compactSingleTextButton(bar)
        }
    }

    private fun compactSingleTextButton(child: TextView) {
        // TextView 未显式设置 minHeight 时 getter 返回 -1（不是 0）；先归零再套策略，
        // 否则默认状态会被当成“非正数不处理”，整条收字分支被跳过。
        val target = RoundBottomBarPolicy.compactedMinHeightPx(
            child.minHeight.coerceAtLeast(0),
            child.layoutParams?.height == ViewGroup.LayoutParams.WRAP_CONTENT
        )
        // TextView.minHeight 与 View.minimumHeight 是两个独立字段：前者是 TextView
        // 自己排版用的最小行高（XML android:minHeight 写的那个），只改后者不生效。
        if (child.minHeight != target) child.minHeight = target
        if (child.minimumHeight != target) child.minimumHeight = target
        if (target == 0) {
            child.includeFontPadding = false
            // 主题字体的额外行距仍会被 TextView 算进 wrap_content 高度；
            // 单行按钮不需要它，留着就是底栏下方那截无名留白。
            child.setLineSpacing(0f, 1f)
            val padV = (2f * child.resources.displayMetrics.density).toInt()
            if (child.paddingTop != padV || child.paddingBottom != padV) {
                child.setPadding(child.paddingLeft, padV, child.paddingRight, padV)
            }
            WatchChrome.fitSingleLine(child)
            WatchChrome.trimCompactHeight(child)
            fixedLineBox[child] = true
        }
    }

    /**
     * 圆屏底栏去掉「宽屏档」给纯文字按钮多加的最小高度（26.12.15 反馈：横向能显示后仍觉底栏虚高）。
     *
     * 只处理直接子 View 里的文字按钮，且必须 `layout_height=wrap_content`：
     * 列表操作条（多选 / 听全部 / 排序…）都是这种形态，原先靠 `minHeight=48dp` 居中，圆屏上
     * 文字上下各空出一大截。去掉 minHeight 后高度回到文字行高 + 原有 padding，字号放大时仍能
     * 跟着长高。`MaterialButton` 等自定义按钮不是纯 TextView，固定高度的条也不动——缓存页的
     * `cache_bottom_bar` 因此保持原样。方屏根本不会进这里（[inset] 开头已按 isRound 返回）。
     */
    private fun compactTextButtons(bar: ViewGroup) {
        // 定高后的按钮不能再按字体基线对齐：字号变化会让较矮的按钮上下漂移并伸出父栏。
        (bar as? LinearLayout)?.isBaselineAligned = false
        for (i in 0 until bar.childCount) {
            val child = bar.getChildAt(i)
            if (child !is TextView) continue
            compactSingleTextButton(child)
        }
    }

    /**
     * 圆屏下底栏实际用的左右内边距：取布局原值与本文件上限 [ROUND_SIDE_PADDING_DP] 的较小者。
     *
     * 内缩量已经按弦宽算准了，栏内再垫 6dp 会把本就紧张的一行再吃掉 21px——实测 180dp 表盘上
     * 就是「三颗动作放不下」和「放得下」的差别。
     */
    private fun sidePaddingPx(bar: View): Int {
        val cap = (ROUND_SIDE_PADDING_DP * bar.resources.displayMetrics.density).toInt()
        val orig = originals[bar]
        val left = orig?.get(0) ?: bar.paddingLeft
        return minOf(left, cap)
    }

    /**
     * 底栏**中线**所在高度上表盘真正露出来的宽度（px，椭圆弦宽）。
     *
     * <h3>为什么用物理屏幕坐标，而不是 window_width / window_height</h3>
     * `window_width/window_height` 是「界面边距」裁剪后的内容尺寸，而 `getLocationInWindow`
     * 的 y 从整个窗口顶算起（包含内容容器的顶部 padding，以及非沉浸式时系统栏给根布局加的顶
     * padding）。拿前者当屏高去减后者，等于把底栏到屏幕底边的距离少算了一整个顶部边距：
     * 用户只把「界面边距 → 上」调大一点，底栏就会被当成贴在屏幕最底端，弦宽骤降到几十像素，
     * 左右 inset 几乎把整条栏吃光，只剩「多选」被省略成「…」——26.12.15 圆屏反馈截图即此。
     * 所以这里统一用物理屏幕 [BaseActivity.screen_width]×[BaseActivity.screen_height] 与
     * `getLocationOnScreen`：顶/底边距、系统栏怎么挪，量到的都是底栏在中线上的真实位置。
     *
     * 圆屏也不一定是正方分辨率（如 378×496）：按椭圆算弦宽，不能用屏宽当直径套圆公式。
     *
     * @return 可见宽度 px；未布局 / 尺寸未知 / 已离屏时返回 0，由调用方决定兜底
     */
    private fun chordAtBarMiddlePx(activity: BaseActivity, bar: View): Int {
        val screenW = activity.screen_width
        val screenH = activity.screen_height
        if (screenW <= 0 || screenH <= 0 || bar.height <= 0 || !bar.isAttachedToWindow) return 0
        val loc = IntArray(2)
        bar.getLocationOnScreen(loc)
        val midFromBottom = screenH - (loc[1] + bar.height / 2f)
        return RoundGeometry.ellipseChordWidthPx(screenW, screenH, midFromBottom.coerceAtLeast(0f))
    }

    /**
     * 把通栏底栏收进圆内：左右 padding 各加「(栏宽 − 栏身中线处弦宽) / 2」，并把纯色背景换成两侧渐隐。
     *
     * 只处理圆屏；方屏直接返回。可以在 `onCreate` 里调（内部等布局完成再算），重复调用无副作用。
     */
    fun inset(activity: BaseActivity, bar: View) = inset(activity, bar, useRestingY = false)

    private fun inset(activity: BaseActivity, bar: View, useRestingY: Boolean) {
        // 按可见子项的文案+可见性签名做紧凑化：文案动态变更会重算，相同签名不重复 requestLayout。
        maybeCompact(activity, bar)
        if (!isRound(activity)) return
        val orig = originals.getOrPut(bar) {
            intArrayOf(bar.paddingLeft, bar.paddingTop, bar.paddingRight, bar.paddingBottom)
        }
        val compute = compute@{
            maybeCompact(activity, bar)
            // 收回动画压到零高时没有可用的弦宽，不要把这一帧写成永久的全宽 padding。
            if (bar.width <= 0 || bar.height <= 0) return@compute
            val screenW = activity.screen_width
            val screenH = activity.screen_height
            if (screenW <= 0 || screenH <= 0) return@compute

            // 只按文字行框的上下边求圆弦：按钮本身可能垂直居中在一个较高的容器里，
            // 拿栏身中线算出来的宽度会让字的上角或下角落在圆外（下载页顶栏和缓存页底栏都踩过）。
            var minHalf = Float.MAX_VALUE
            val loc = IntArray(2)
            bar.getLocationOnScreen(loc)
            // 溢出菜单预算用于静止态排版。缓存栏平移到圆外时不能把临时位移算成弦宽；
            // 父窗口的位置和真实内边距仍然保留。
            if (useRestingY) loc[1] -= bar.translationY.roundToInt()
            var textLines = 0
            if (bar is TextView) {
                if (bar.visibility != View.VISIBLE) return@compute
                val autoSized =
                    TextViewCompat.getAutoSizeTextType(bar) != TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE
                val fixedHeight = (bar.layoutParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT) > 0
                if (fixedLineBox[bar] == true || autoSized || fixedHeight) {
                    val boxTop = loc[1] + bar.paddingTop
                    val boxBottom = loc[1] + bar.height - bar.paddingBottom
                    minHalf = minOf(minHalf, halfWidthAtY(screenW, screenH, boxTop.toFloat()),
                        halfWidthAtY(screenW, screenH, boxBottom.toFloat()))
                    textLines++
                } else {
                    val layout = bar.layout ?: return@compute
                    if (layout.lineCount <= 0) return@compute
                    val top = loc[1] + bar.totalPaddingTop - bar.scrollY
                    for (line in 0 until layout.lineCount) {
                        val lineTop = top + layout.getLineTop(line)
                        val lineBottom = top + layout.getLineBottom(line)
                        minHalf = minOf(minHalf, halfWidthAtY(screenW, screenH, lineTop.toFloat()),
                            halfWidthAtY(screenW, screenH, lineBottom.toFloat()))
                        textLines++
                    }
                }
            } else {
                val group = bar as? ViewGroup ?: return@compute
                val horizontalBaselineAligned =
                    (group as? LinearLayout)?.let {
                        it.orientation == LinearLayout.HORIZONTAL && it.isBaselineAligned
                    } == true
                for (i in 0 until group.childCount) {
                    val c = group.getChildAt(i)
                    if (c.visibility != View.VISIBLE || c !is TextView) continue
                    val autoSized =
                        TextViewCompat.getAutoSizeTextType(c) != TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE
                    when (
                        RoundBottomBarPolicy.verticalBoundsMode(
                            fixedLineBox = fixedLineBox[c] == true,
                            autoSized = autoSized,
                            horizontalBaselineAligned = horizontalBaselineAligned
                        )
                    ) {
                        RoundBottomBarPolicy.VerticalBoundsMode.BAR_CONTENT_BOX -> {
                            // 紧凑行的求弦只依赖栏身位置；即使上轮把所有按钮压成零宽，也能重新恢复。
                            // 自动缩字的行框会随可用宽度变高变矮：padding 一变，行框跟着变，
                            // 再算出的安全 padding 又反向变回去（实测在 136/138px 之间每帧振荡）。
                            // 这类按钮已被 trimCompactHeight 定成「封顶字号」的单行高度；
                            // 栏又是按最高子项 + 上下 padding 的 wrap_content，所以直接取整栏的
                            // 内容盒上下沿最稳。不能取子 View 的 top/bottom：横向 LinearLayout 按
                            // baseline 对齐，字号一缩 top 就在 4px/7px 间跳（实测），反馈环仍在；
                            // 也不能用 totalPadding*（居中会让它随当前字号反向变化）。
                            val boxTop = loc[1] + bar.paddingTop
                            val boxBottom = loc[1] + bar.height - bar.paddingBottom
                            minHalf = minOf(minHalf, halfWidthAtY(screenW, screenH, boxTop.toFloat()),
                                halfWidthAtY(screenW, screenH, boxBottom.toFloat()))
                            textLines++
                        }
                        RoundBottomBarPolicy.VerticalBoundsMode.VIEW_BOUNDS -> {
                            // 固定高度自动缩字按钮（如更新页 44dp MaterialButton）：
                            // 其自身 top/bottom 不受缩字影响，避免动态 lineTop/lineBottom 引发振荡。
                            if (c.height <= 0) continue
                            val viewTop = loc[1] + c.top
                            val viewBottom = loc[1] + c.bottom
                            minHalf = minOf(minHalf, halfWidthAtY(screenW, screenH, viewTop.toFloat()),
                                halfWidthAtY(screenW, screenH, viewBottom.toFloat()))
                            textLines++
                        }
                        RoundBottomBarPolicy.VerticalBoundsMode.LINE_BOX -> {
                            if (c.width <= 0 || c.height <= 0) continue
                            val layout = c.layout ?: continue
                            if (layout.lineCount <= 0) continue
                            val top = loc[1] + c.top + c.totalPaddingTop - c.scrollY
                            for (line in 0 until layout.lineCount) {
                                val lineTop = top + layout.getLineTop(line)
                                val lineBottom = top + layout.getLineBottom(line)
                                minHalf = minOf(minHalf, halfWidthAtY(screenW, screenH, lineTop.toFloat()),
                                    halfWidthAtY(screenW, screenH, lineBottom.toFloat()))
                                textLines++
                            }
                        }
                    }
                }
            }
            if (textLines == 0) return@compute
            val centerX = screenW / 2f
            val safeLeft = centerX - minHalf
            val safeRight = centerX + minHalf
            val side = sidePaddingPx(bar)
            val left = maxOf(side, (safeLeft - loc[0]).toInt()).coerceAtLeast(0)
            val right = maxOf(side, (loc[0] + bar.width - safeRight).toInt()).coerceAtLeast(0)
            val topPad = if (bar is TextView) bar.paddingTop else orig[1]
            val bottomPad = if (bar is TextView) bar.paddingBottom else orig[3]
            if (bar.paddingLeft != left || bar.paddingRight != right) {
                bar.setPadding(left, topPad, right, bottomPad)
                // compute() 可能由 onLayoutChange 触发（此时父布局正在 layout 中），
                // 直接 requestLayout 会被本次遍历吞掉，子控件仍停在旧 padding 的位置。
                bar.post { bar.requestLayout() }
            }
            applyFade(bar)
        }
        // 只挂一次布局监听：页面每次刷新可见性都会再调一遍 inset()，重复挂会攒一堆监听
        if (installed[bar] == true) {
            compute()
            return
        }
        installed[bar] = true
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> compute() }
        bar.post { compute() }
    }

    /** 椭圆表盘在屏幕绝对 y 处的半弦宽；圆盘就是按半径算的对称圆。 */
    private fun halfWidthAtY(screenW: Int, screenH: Int, y: Float): Float {
        val b = screenH / 2f
        val dy = ((y - b) / b).coerceIn(-1f, 1f)
        return (screenW / 2f) * kotlin.math.sqrt((1f - dy * dy).coerceAtLeast(0f))
    }

    /**
     * 把底栏的纯色背景换成「中间实色、两端渐隐」的横向渐变。
     *
     * 圆盘上底栏两端本来就被表盘切掉了，硬边会正好落在弧线上；渐隐后视觉上是一条浮在弧里的条，
     * 而不是一块被裁掉一角的方块。背景不是纯色（自定义 drawable / 图片）时保持原样。
     */
    private fun applyFade(bar: View) {
        if (faded[bar] == true) return
        val color = solidColorOf(bar.background) ?: return
        faded[bar] = true
        bar.background = FadeDrawable(color, FADE_FRACTION)
    }

    /**
     * 从背景里取出纯色。
     *
     * 只认 `ColorDrawable`：`?attr/colorSurfaceContainer` 这类主题色属性在 XML 里展开成的就是它。
     * 形状 drawable（`GradientDrawable`）、ripple（`RippleDrawable`）一律当作「不是纯色」跳过渐隐——
     * 那两种背景铺在圆盘上边界照样由表盘裁切，只是没有淡出过渡，比猜错颜色（把描边色当底色）安全。
     */
    private fun solidColorOf(drawable: Drawable?): Int? = (drawable as? ColorDrawable)?.color

    /** 横向渐隐：中间实色，两端 [fraction] 宽度淡出到透明。 */
    private class FadeDrawable(private val color: Int, private val fraction: Float) : Drawable() {
        private val paint = Paint()

        override fun onBoundsChange(bounds: android.graphics.Rect) {
            super.onBoundsChange(bounds)
            if (bounds.width() <= 0 || bounds.height() <= 0) {
                paint.shader = null
                return
            }
            val w = bounds.width().toFloat()
            val edge = (fraction.coerceIn(0f, 0.45f) * w).coerceAtLeast(0.001f)
            paint.shader = LinearGradient(
                bounds.left.toFloat(), 0f, bounds.right.toFloat(), 0f,
                intArrayOf(Color.TRANSPARENT, color, color, Color.TRANSPARENT),
                floatArrayOf(0f, edge / w, 1f - edge / w, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0 || paint.shader == null) return
            canvas.drawRect(b, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }
    /**
     * 底栏的「⋯ 更多」收敛（圆屏专用）。
     *
     * <h3>为什么是「压宽度」而不是「藏起来」</h3>
     * 底栏的可见性是页面在 `updateSelectionBar()` / `renderBottomBar()` 里自己算的，而且算完就
     * `return`。这里如果把多出来的按钮 `GONE` 掉，下一次页面刷新时它看到的是「本来就不该显示」，
     * 于是自己算出来的那套可见性判断就失真了。所以这里只改**宽度**：按钮仍是 `VISIBLE`（页面的
     * 判断照旧成立），只是被压成 0 宽，肉眼看不见、也点不到；下次 [refresh] 先全部还原成本来的
     * 宽度再重新算，状态永远由页面说了算。
     *
     * <h3>留哪几颗</h3>
     * 按 [priorityIds] 的顺序保留 [maxPrimary] 颗（默认 3 颗），不在名单里的排最后。已选计数那种
     * `0dp + weight` 的标签不算按钮、永远留在条上（它是信息不是操作，且不占挤压预算）。
     *
     * 用法：`onCreate` 里 `install(...)` 拿实例；之后**每次**改完按钮可见性调一次 [refresh]。
     * 方屏下 `install` 返回 null，页面原逻辑一行都不用改。
     */
    class Overflow private constructor(
        private val activity: BaseActivity,
        private val bar: ViewGroup,
        private val priorityIds: IntArray,
        private val maxPrimary: Int,
        private val moreText: CharSequence
    ) {
        /** 每个子 View 原本的宽度（0 表示「0dp + weight」，宽度由 weight 分配）。 */
        private val origWidths = HashMap<View, Int>()

        /** 每个子 View 原本的 weight（「多选」这种 0dp + weight 的按钮要连 weight 一起收回才压得掉）。 */
        private val origWeights = HashMap<View, Float>()

        /** 每个子 View 的自然宽度（WRAP_CONTENT 量出来的宽度，不含挤压），按需测量一次后缓存。 */
        private val naturalWidths = HashMap<View, Int>()

        /** 本轮被压进 ⋯ 的按钮，菜单现算时用它拿文字。 */
        private var currentExtras: List<View> = emptyList()

        /** 首帧预算为 0（条还没排版）时挂起，等下一次布局回调补算一次。 */
        private var followUpPending = false

        private val more: TextView

        init {
            for (i in 0 until bar.childCount) {
                val child = bar.getChildAt(i)
                origWidths[child] = child.layoutParams?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT
                origWeights[child] = (child.layoutParams as? LinearLayout.LayoutParams)?.weight ?: 0f
            }
            more = createMoreButton()
            // 首帧 refresh 时条多半还没排版（height = 0，预算算不出来），只能先按上限留几颗；
            // 等条真正量出高度后补算一次，否则「按弦宽自适应」要等到下一次可见性变化才生效
            bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (followUpPending && bar.height > 0 && contentBudgetPx() > 0) {
                    followUpPending = false
                    refresh()
                }
            }
        }

        private fun origWidthOf(view: View): Int =
            origWidths[view] ?: view.layoutParams?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT

        /**
         * 设宽度；[collapse] 为真时连 weight 一起清零。
         *
         * 「多选」是 `0dp + weight`：只把宽度设成 0 没用，LinearLayout 会按 weight 重新分给它；
         * 但还原时也不能因为原宽度是 0 就继续把 weight 清掉，否则它再也回不来（实测第二次进来
         * 条上只剩排序 / 拖动）。所以「压掉」和「还原」必须是两个动作，不能靠 width==0 推断。
         */
        private fun setWidth(view: View, width: Int, collapse: Boolean) {
            val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            val weight = (lp as? LinearLayout.LayoutParams)?.weight ?: 0f
            val targetWeight = if (collapse) 0f else (origWeights[view] ?: 0f)
            if (lp.width == width && weight == targetWeight) return
            lp.width = width
            (lp as? LinearLayout.LayoutParams)?.weight = targetWeight
            view.layoutParams = lp
        }

        /**
         * 按钮自己的自然宽度：WRAP_CONTENT 用 UNSPECIFIED 量一次，不受「被上一轮压成 0 宽」影响。
         * 「0dp + weight」的按钮（多选）量出来是文字宽度，正好是它至少需要占的宽度。
         */
        private fun naturalWidthOf(view: View): Int {
            naturalWidths[view]?.let { return it }
            val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            view.measure(spec, spec)
            val margins = (view.layoutParams as? ViewGroup.MarginLayoutParams)
                ?.let { it.leftMargin + it.rightMargin } ?: 0
            val width = view.measuredWidth + margins
            naturalWidths[view] = width
            return width
        }

        /**
         * 条上这一行实际可用的宽度：栏身**中线**处的弦宽减去栏的左右内边距。
         *
         * 不能拿顶边的弦宽当预算——顶边只是这条栏最宽的那一行，按钮却是垂直居中的，
         * 文字落在中线上，而中线的弦比顶边窄得多（180dp 表盘上 40dp 高的栏：顶边 117dp、
         * 中线只有 93dp）。按顶边放得下的按钮，字会被表盘圆角切掉。
         */
        private fun contentBudgetPx(): Int {
            if (bar.width <= 0) return 0
            return (bar.width - bar.paddingLeft - bar.paddingRight).coerceAtLeast(0)
        }

        private fun createMoreButton(): TextView {
            val view = TextView(activity)
            view.id = View.generateViewId()
            // 样式抄同排第一颗文字按钮：字号 / 字重 / 颜色 / 最小高度 / 内边距 / 背景，
            // 让它看起来是这一族按钮里的一个，而不是新塞进来的控件
            val sibling = firstButtonSibling()
            if (sibling != null) {
                view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sibling.textSize)
                view.typeface = sibling.typeface
                view.setTextColor(sibling.textColors)
                view.minHeight = sibling.minHeight
                view.setPadding(
                    sibling.paddingLeft, sibling.paddingTop,
                    sibling.paddingRight, sibling.paddingBottom
                )
                view.background = sibling.background?.constantState?.newDrawable()
            } else {
                val pad = (activity.resources.displayMetrics.density * 6f).toInt()
                view.setPadding(pad, pad, pad, pad)
            }
            view.text = moreText
            view.gravity = Gravity.CENTER
            view.visibility = View.GONE
            view.contentDescription = moreText
            view.setOnClickListener { showMenu() }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.gravity = Gravity.CENTER_VERTICAL
            bar.addView(view, lp)
            origWidths[view] = ViewGroup.LayoutParams.WRAP_CONTENT
            return view
        }

        /** 条上第一颗可见的文字按钮，用来给 ⋯ 抄样式。 */
        private fun firstButtonSibling(): TextView? {
            for (i in 0 until bar.childCount) {
                val child = bar.getChildAt(i)
                if (child === more) continue
                if (child is TextView && child.visibility == View.VISIBLE &&
                    child.text.isNotEmpty() && origWidthOf(child) != 0
                ) {
                    return child
                }
            }
            return null
        }

        private fun labelOf(view: View): String {
            val text = (view as? TextView)?.text?.toString().orEmpty().trim()
            if (text.isNotEmpty()) return text
            return view.contentDescription?.toString()?.trim().orEmpty()
        }

        private fun priorityIndexOf(view: View): Int {
            val index = priorityIds.indexOf(view.id)
            return if (index >= 0) index else Int.MAX_VALUE
        }

        /**
         * 这一轮留几颗按钮：先受 [maxPrimary] 上限约束，再按弦宽预算逐颗往下砍。
         *
         * 固定留 3 颗是不够的：同样是 3 颗，「全选 / 操作 / 退出」比「多选 / 排序 / 拖动」宽出一截，
         * 而表盘在不同高度上的弦宽又差很多。所以这里量一遍真实宽度，放不下就少留一颗、多出来的进 ⋯。
         * 预算为 0（还没排版）时退回 [maxPrimary]，等下一次布局回调重算。
         */
        private fun resolveKeepCount(ordered: List<View>, budget: Int): Int {
            val limit = minOf(ordered.size, maxPrimary)
            if (budget <= 0) return limit
            for (count in limit downTo 0) {
                val keptWidth = ordered.take(count).sumOf { naturalWidthOf(it) }
                val moreWidth = if (count < ordered.size) naturalWidthOf(more) else 0
                if (keptWidth + moreWidth <= budget) return count
            }
            return 0
        }

        /**
         * 每次页面改完底栏按钮可见性后调一次。
         *
         * 顺序：先把上一轮压掉的按钮宽度还原 → 按页面此刻的可见性挑出「可见的按钮」→ 按优先级与
         * 弦宽预算决定留几颗（[resolveKeepCount]）→ 其余压成 0 宽 → 决定 ⋯ 显不显示。
         * 整个过程不改任何可见性。
         */
        fun refresh() {
            val children = ArrayList<View>(bar.childCount)
            for (i in 0 until bar.childCount) {
                val child = bar.getChildAt(i)
                if (child !== more) children.add(child)
            }
            children.forEach { setWidth(it, origWidthOf(it), collapse = false) }

            val visible = children.filter { it.visibility == View.VISIBLE && labelOf(it).isNotEmpty() }
            // 「已选 N 项」这种 0dp + weight 的计数标签没有 id 在优先级名单里，是信息不是操作；
            // 而「多选」也是 0dp + weight，却在名单里，必须当按钮算（否则它会被 weight 挤成一条缝）
            val buttons = visible.filter { it.id in priorityIds || origWidthOf(it) != 0 }
            val labels = visible.filter { it !in buttons }
            val ordered = buttons.sortedBy { priorityIndexOf(it) }
            inset(activity, bar, useRestingY = true)
            val budget = contentBudgetPx()
            // 已测量也可能暂时没有可用宽度；布局回调只在预算恢复为正时再算一次。
            followUpPending = budget <= 0
            val keepCount = resolveKeepCount(ordered, budget)
            val kept = ordered.take(keepCount).toSet()
            val extras = ordered.drop(keepCount)

            Logu.d(
                "roundbar",
                "refresh budget=$budget kept=${kept.map { labelOf(it) }} ext=${extras.size}"
            )
            extras.forEach { setWidth(it, 0, collapse = true) }
            // 计数标签（「已选 N 项」）是 0dp + weight，会吃掉条上的剩余宽度。实测多选态下它被挤成 3px，
            // 而「退出多选」被挤进 ⋯——两样都没用了。规则：条上还有 2 颗以上动作（或已经有东西进了 ⋯）
            // 时它就收起，把宽度让给动作；只剩 1 颗动作时（拖动排序中的「完成」）留它当填充，
            // 因为那时条上除了它没有别的状态提示。
            val collapseLabels = kept.size >= 2 || extras.isNotEmpty()
            labels.forEach { setWidth(it, if (collapseLabels) 0 else origWidthOf(it), collapse = collapseLabels) }
            currentExtras = extras
            more.visibility = if (extras.isEmpty()) View.GONE else View.VISIBLE
            inset(activity, bar, useRestingY = true)
        }

        private fun showMenu() {
            // 菜单条目在点开的这一刻现算：按钮文字会变（「全选 / 取消全选」「拖动 / 完成」），
            // 缓存一份名字迟早显示过期文案
            val items = currentExtras.filter { it.visibility == View.VISIBLE }
            if (items.isEmpty()) {
                more.visibility = View.GONE
                return
            }
            val labels = items.map { labelOf(it) }
            TerminalDialog.menu(activity, title = null, items = labels) { index ->
                // 复用原按钮的点击逻辑：不复制任何业务判断，按钮改了这里自动跟上
                items.getOrNull(index)?.performClick()
                // 点完往往换了一个模式（比如「拖动」→ 进拖动模式），可见性由页面自己刷新，
                // 这里只补一次收敛，免得菜单项对应的按钮被页面重新点亮后仍然埋在 ⋯ 里
                bar.post { refresh() }
            }.show()
        }

        companion object {
            /**
             * 圆屏下安装「⋯ 收敛」；方屏返回 null（调用方照常走原逻辑）。
             *
             * @param priorityIds 排不下时优先留在条上的按钮 id，**按想留下的顺序**排列（不是集合）
             * @param maxPrimary 条上最多留几颗按钮（不含计数标签）；实际留几颗还要过弦宽预算，
         *   放不下会少留几颗、多出来的进 ⋯
             */
            fun install(
                activity: BaseActivity,
                bar: ViewGroup,
                priorityIds: IntArray,
                maxPrimary: Int = 3,
                moreText: CharSequence = "⋯",
                includeSquare: Boolean = false
            ): Overflow? {
                if (!includeSquare && !isRound(activity)) return null
                inset(activity, bar, useRestingY = true)
                return Overflow(activity, bar, priorityIds, maxPrimary, moreText)
            }
        }
    }
}
