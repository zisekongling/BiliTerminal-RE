package com.RobinNotBad.BiliClient.util.view

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.R
import java.util.WeakHashMap
import kotlin.math.absoluteValue

/**
 * 小屏手表的文字与栏位收敛策略。
 *
 * <p>189 / 233dp 这类窄屏在系统字号放大到 2 倍后，顶栏、底栏和卡片会先把列表挤到没有
 * 一张完整卡片的高度。这里只收【布局占位】：把紧屏上的按钮与卡片文字限制在最大 1.25 倍，
 * 并让分段条跟随文字行高。189dp 与 233dp 都是真实压力档；300dp 及以上的方屏不进入这里。
 *
 * <p>原始字号按 View 记一次，因而重复调用不会累乘缩小；系统字号恢复后同进程内也能还原。
 */
object WatchChrome {
    private const val TIGHT_SCREEN_WIDTH_DP = 260
    private const val MAX_TEXT_SCALE = 1.25f

    private val originalTextSizes = WeakHashMap<TextView, Float>()

    fun isTight(activity: Activity): Boolean = isTight(activity.resources.configuration)

    fun isTight(view: View): Boolean = isTight(view.resources.configuration)

    /**
     * 取实际可用宽与设备最小宽里更紧的一档。
     *
     * <p>有的环绕屏 / 测试设备会把 smallestScreenWidthDp 留成名义上的 320dp，
     * 而窗口实际只有 233dp；只看 smallest 会把这类窄屏漏掉。两个值都为 0
     * （未完成首次配置）时不下「紧屏」结论，避免误伤正常设备。
     */
    private fun isTight(config: Configuration): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && config.isScreenRound) return true
        val smallest = config.smallestScreenWidthDp
        val available = config.screenWidthDp
        val width = if (smallest > 0 && (available <= 0 || smallest < available)) smallest else available
        return isTight(width)
    }

    private fun isTight(smallestWidthDp: Int): Boolean =
        smallestWidthDp in 1 until TIGHT_SCREEN_WIDTH_DP

    /**
     * 把文字限制在 1.25 倍以内，但不放大原本就较小的字。
     *
     * textSize 是已乘过 fontScale 的像素值，所以先按原像素记下，再以
     * `1.25 / fontScale` 折算；不能直接写死 1.25sp，否则 0.5 倍档会被放大。
     */
    fun capText(view: TextView) {
        if (!isTight(view)) return
        val target = cappedTextSizePx(view)
        if ((view.textSize - target).absoluteValue > 0.01f) {
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, target)
        }
    }

    /** 绑定时改用另一字号角色，用该角色覆盖 inflate 时记录的基准，再沿用同一收字策略。 */
    fun setRoleTextSize(view: TextView, @DimenRes role: Int) {
        val original = view.resources.getDimension(role)
        if (isTight(view)) {
            originalTextSizes[view] = original
            capText(view)
        } else {
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, original)
        }
    }

    private fun cappedTextSizePx(view: TextView): Float {
        val original = originalTextSizes.getOrPut(view) { view.textSize }
        val fontScale = view.resources.configuration.fontScale.coerceAtLeast(0.01f)
        if (fontScale <= MAX_TEXT_SCALE) return original
        return if (Build.VERSION.SDK_INT >= 34) {
            val dm = view.resources.displayMetrics
            val sp = TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, original, dm)
            sp * dm.density * MAX_TEXT_SCALE
        } else {
            original * (MAX_TEXT_SCALE / fontScale)
        }
    }

    /**
     * 紧屏上的一行文字按钮：先按 1.25 倍封顶，再在该上限以下按实际宽度自动缩字。
     *
     * 下载页的「全选」和收藏页的「听全部」都在等分宽度的按钮里，2 倍字号下仅限制
     * fontScale 仍放不下四个字。TextView 自带的自动字号会随 text / width 变化重算，
     * 不需要在每个页面手写测量或按文案长度猜字号。Android 8.0 以下没有平台自动字号，
     * 继续沿用封顶结果。
     */
    fun fitSingleLine(view: TextView) {
        if (!isTight(view)) return
        val target = cappedTextSizePx(view)
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, target)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val scaledDensity = view.resources.displayMetrics.scaledDensity.coerceAtLeast(0.01f)
        val range = autoSizeRangePx(target, scaledDensity) ?: return
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            view,
            range.first,
            range.last,
            1,
            TypedValue.COMPLEX_UNIT_PX
        )
    }

    /**
     * 自动字号的上下限（px）。
     *
     * <p>TextView 要求下限严格小于上限，否则在 `onLayout` 直接抛
     * `IllegalArgumentException: Maximum auto-size text size … is less or equal to minimum …`。
     * 大字体倍数下 1.25 倍封顶会把小字压得很小，而「最小 2 倍行高」会在同一档反超封顶值；
     * 这里把下限压到上限减一，封顶后连 2px 都不到时干脆不开自动字号。
     */
    internal fun autoSizeRangePx(targetPx: Float, scaledDensity: Float): IntRange? {
        val maxPx = targetPx.toInt().coerceAtLeast(1)
        if (maxPx <= 1) return null
        val minPx = minOf((2f * scaledDensity).toInt().coerceAtLeast(1), maxPx - 1)
        return minPx..maxPx
    }

    /** 卡片 inflate 后统一收字；卡片里的所有文字都随系统字号放大，需要一起限制。 */
    fun capDescendants(view: View) {
        if (!isTight(view)) return
        if (view is TextView) capText(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) capDescendants(view.getChildAt(i))
        }
    }

    /** 紧屏上的筛选 / 排序与操作条：去掉宽屏档的最小高度，并让文字按宽度自动收字。 */
    private fun compactSegmentedBars(activity: Activity) {
        val root = activity.findViewById<View>(android.R.id.content) ?: return
        val bars = ArrayList<ViewGroup>()
        fun collect(view: View) {
            if (view.id == R.id.filterBar || view.id == R.id.sortBar ||
                view.id == R.id.manageBar || view.id == R.id.multiEntryBar ||
                view.id == R.id.multiSelectBar || view.id == R.id.cache_bottom_bar
            ) {
                (view as? ViewGroup)?.let { bars.add(it) }
                return
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
        }
        collect(root)
        for (bar in bars) {
            // 收口后子项高度被逐个定死；横向 LinearLayout 默认按基线对齐会把较矮的按钮
            // 向下推、底部伸出父栏被 clipToPadding 裁掉（2 倍字号「退出」实测被切 2px）。
            // 栏本身已按居中排版，关掉基线对齐让定高的子项稳定落在栏内。
            (bar as? android.widget.LinearLayout)?.isBaselineAligned = false
            for (i in 0 until bar.childCount) {
                val child = bar.getChildAt(i) as? TextView ?: continue
                // TextView.minHeight 与 View.minimumHeight 是两个独立字段：
                // XML 的 android:minHeight 落在前者，只清后者量出来仍是 48dp。
                if (child.minHeight != 0) child.minHeight = 0
                if (child.minimumHeight != 0) child.minimumHeight = 0
                // 紧屏上两行筛选 + 排序已经吃掉 60dp 以上，文字按 1.25 倍封顶后
                // 再把字体内边距和上下 padding 收紧，给列表留出一张完整卡片的高度。
                child.includeFontPadding = false
                child.setLineSpacing(0f, 1f)
                val density = child.resources.displayMetrics.density
                val padVDp = if (activity.resources.configuration.screenHeightDp in 1..200) 1f else 2f
                val padV = (padVDp * density).toInt()
                // 等宽按钮的自然宽度含左右内边距：6dp 时 233dp 屏、2 倍字号下六颗按钮
                // 的总自然宽度会超过整条，LinearLayout 只能把最后一颗压成 0 宽。
                // 紧屏统一收到 3dp，把宽度留给文字，非圆适配模式也能完整显示全部入口。
                // 圆屏 manageBar 外侧已由 RoundBottomBar 按弦宽内缩，按钮内边距再收到 1dp
                // （相邻按钮间仍留 2dp 间距），避免在窄弦宽里把「退出多选」压成省略号。
                val padHDp = if (
                    bar.id == R.id.manageBar &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    bar.resources.configuration.isScreenRound
                ) {
                    1f
                } else {
                    3f
                }
                val padH = (padHDp * density).toInt()
                if (child.paddingTop != padV || child.paddingBottom != padV ||
                    child.paddingLeft != padH || child.paddingRight != padH
                ) {
                    child.setPadding(padH, padV, padH, padV)
                }
                fitSingleLine(child)
                trimCompactHeight(child)
            }
        }
    }

    /**
     * 紧屏单行按钮的最后一道收口：去掉 TextView 为字体额外行高保留的空白。
     *
     * <p>清掉 minHeight、includeFontPadding 与额外行距后，部分系统字体仍按字体自身的
     * 行框把 wrap_content 撑高十几 px；文字实际 Layout 只有 24px 高时，控件却仍是 45px。
     * 这里以已经排好的文字行框 + 内边距为高度上限（仅当明显更高时才改），
     * 让底栏不再留一截无名空白。首次布局前用独立排版结果估算。
     */
    fun trimCompactHeight(view: TextView) {
        // 在第一次 layout 之前就按真实单行文字排版结果定高。
        // 等布局完成后再收口，父条这一帧仍按旧的 wrap_content 撑完，页面上会留一帧空白。
        val text = view.text ?: return
        if (text.isEmpty()) return
        val layout = android.text.StaticLayout(
            text, view.paint, Int.MAX_VALUE,
            android.text.Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false
        )
        // Android 4.4 的 totalPadding 会读取尚未创建的文字布局，首次测量前只能取复合内边距。
        val padding = if (Build.VERSION.SDK_INT < 21 && view.layout == null) {
            view.compoundPaddingTop + view.compoundPaddingBottom
        } else {
            view.totalPaddingTop + view.totalPaddingBottom
        }
        val wanted = layout.height + padding
        view.layoutParams?.let { lp ->
            if (wanted > 0 && (lp.height == ViewGroup.LayoutParams.WRAP_CONTENT || lp.height > wanted)) {
                lp.height = wanted
                view.requestLayout()
            }
        }
    }

    /**
     * 页面顶栏与分段条的紧屏入口。由 BaseActivity.setRound() 在每次 onStart 调用；
     * 圆屏开关与方屏适配互不影响，这里只按物理小屏宽度决定。
     */
    fun apply(activity: Activity) {
        if (!isTight(activity)) return
        val bar = activity.findViewById<View>(R.id.top)
        // 顶栏时钟/标题按文字控件收口；用安全转换，避免将来某页复用同名 id 为非文字控件时崩溃。
        (bar?.findViewById<View>(R.id.pageName) as? TextView)?.let { capText(it) }
        (bar?.findViewById<View>(R.id.timeText) as? TextView)?.let { capText(it) }
        if (activity.resources.configuration.screenHeightDp in 1..200) {
            val tightV = (1f * activity.resources.displayMetrics.density).toInt()
            listOf(R.id.pageName, R.id.timeText).forEach { id ->
                val v = bar?.findViewById<View>(id) ?: return@forEach
                val lp = v.layoutParams as? ViewGroup.MarginLayoutParams ?: return@forEach
                if (lp.topMargin > tightV || lp.bottomMargin > tightV) {
                    lp.topMargin = minOf(lp.topMargin, tightV)
                    lp.bottomMargin = minOf(lp.bottomMargin, tightV)
                    v.layoutParams = lp
                }
            }
        }
        // btn_share 在不同布局里含义不同：顶栏分享多为 TextView，但 activity_image_viewer
        // 的底部分享键是 ImageButton（#264 新增，见 #1474~1478 崩溃）。强转 TextView 会
        // ClassCastException，这里按安全转换处理，非文字控件直接跳过。
        (activity.findViewById<View>(R.id.btn_share) as? TextView)?.let { capText(it) }
        // 全屏 / 刷新按钮与分享是同一类顶栏文字控件；存在则一并限制。
        (activity.findViewById<View>(R.id.btnFull) as? TextView)?.let { capText(it) }
        (activity.findViewById<View>(R.id.refresh_btn) as? TextView)?.let { capText(it) }
        // 本机视频等页面的空态说明与口径提示都是整段多行文字；2 倍字号下会被
        // 上下固定栏夹得放不下而截掉末尾，同样按紧屏上限收字。
        (activity.findViewById<View>(R.id.empty) as? TextView)?.let { capText(it) }
        (activity.findViewById<View>(R.id.limited_hint) as? TextView)?.let { capText(it) }
        compactSegmentedBars(activity)
    }
}
