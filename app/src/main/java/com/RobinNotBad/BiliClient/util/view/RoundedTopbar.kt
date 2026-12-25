package com.RobinNotBad.BiliClient.util.view

import android.app.Activity
import android.os.Build
import android.text.Layout
import android.view.View
import android.view.ViewTreeObserver
import android.widget.RelativeLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import java.util.WeakHashMap
import kotlin.math.ceil

/** 只接管横排的“标题（菜单）+ 时间”顶栏。背景仍铺满，手势仍在原控件上。 */
internal object RoundedTopbar {
    // value 不能持有 View，否则弱键也无法释放（布局替换、退出 Activity）。
    private val managed = WeakHashMap<View, Boolean>()
    fun isManaged(v: View) = v.id == R.id.top && managed.containsKey(v)

    class Binding internal constructor(
        val bar: RelativeLayout, private val title: TextView, private val clock: TextView,
        val profile: ScreenProfile, val floor: ScreenProfile.Horizontal
    ) : ViewTreeObserver.OnGlobalLayoutListener, View.OnAttachStateChangeListener {
        private fun params(v: View) = v.layoutParams as RelativeLayout.LayoutParams
        private val baseStart = params(title).marginStart
        private val baseEnd = params(clock).marginEnd
        private val xy = IntArray(2)
        private var baseTopTitle = params(title).topMargin
        private var baseTopClock = params(clock).topMargin
        private var appliedTitle = baseTopTitle
        private var appliedClock = baseTopClock
        private var baseMinimumHeight = bar.minimumHeight
        private var appliedMinimumHeight = baseMinimumHeight
        init {
            managed[bar] = true
            ScreenBand.reset(bar)
            bar.addOnAttachStateChangeListener(this)
            if (bar.isAttachedToWindow) onViewAttachedToWindow(bar)
        }
        override fun onViewAttachedToWindow(v: View) {
            v.viewTreeObserver.addOnGlobalLayoutListener(this)
            v.requestLayout()
        }
        override fun onViewDetachedFromWindow(v: View) {
            if (v.viewTreeObserver.isAlive) v.viewTreeObserver.removeOnGlobalLayoutListener(this)
        }
        fun release() {
            managed.remove(bar)
            bar.removeOnAttachStateChangeListener(this)
            if (bar.isAttachedToWindow) onViewDetachedFromWindow(bar)
            val t = params(title); val c = params(clock)
            if (bar.minimumHeight == appliedMinimumHeight && bar.minimumHeight != baseMinimumHeight) {
                bar.minimumHeight = baseMinimumHeight
            }
            t.marginStart = baseStart; c.marginEnd = baseEnd
            if (t.topMargin == appliedTitle) t.topMargin = baseTopTitle
            if (c.topMargin == appliedClock) c.topMargin = baseTopClock
            title.layoutParams = t; clock.layoutParams = c
        }
        override fun onGlobalLayout() {
            if (bar.width == 0 || title.height == 0 || clock.height == 0 || !bar.isShown) return
            bar.getLocationOnScreen(xy)
            val origin = xy[1]
            val t = params(title); val c = params(clock)
            // 顶栏紧凑模式和主题可能也会更新基础 margin，例如回到前台后切换字号。
            if (t.topMargin != appliedTitle) baseTopTitle = t.topMargin
            if (c.topMargin != appliedClock) baseTopClock = c.topMargin
            val clockWidth = if (c.width > 0) c.width else
                ceil(Layout.getDesiredWidth(clock.text, clock.paint).toDouble()).toInt() +
                    clock.compoundPaddingLeft + clock.compoundPaddingRight
            // 至少保留两字标题（或更短的实际文案）与原有箭头，不强制整条长标题铺满。
            val titleWidth = ceil(minOf(Layout.getDesiredWidth(title.text, title.paint), title.textSize * 2).toDouble()).toInt() +
                title.compoundPaddingLeft + title.compoundPaddingRight
            // 自定义顶栏高度可让子项 CENTER_VERTICAL：这时真正的文字高度已在栏中部，
            // 若再拿 topMargin 当作屏幕 y，不仅会多收左右，还会破坏居中规则。
            val centered = t.rules[RelativeLayout.CENTER_VERTICAL] != 0 && c.rules[RelativeLayout.CENTER_VERTICAL] != 0
            if (bar.minimumHeight != appliedMinimumHeight) baseMinimumHeight = bar.minimumHeight
            val left = xy[0] + bar.paddingLeft; val right = xy[0] + bar.width - bar.paddingRight
            val rtl = bar.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val required = clockWidth + titleWidth
            val e: RoundedHeaderPolicy.Edges
            if (centered) {
                // 小正数 minHeight 也会打开 CENTER_VERTICAL；仅靠左右 margin 可能把两字压成零宽。
                // 从自然高度计算足够的下沉量，再增高栏（居中规则以半高下沉），不挪动整页。
                val natural = bar.paddingTop + bar.paddingBottom +
                    maxOf(title.height + baseTopTitle + t.bottomMargin, clock.height + baseTopClock + c.bottomMargin)
                val geometry = RoundedHeaderPolicy.centered(profile, floor, left, right,
                    origin + title.top, title.height, origin + clock.top, clock.height,
                    baseStart, baseEnd, rtl, required, bar.height, natural, baseMinimumHeight)
                e = geometry.edges
                appliedMinimumHeight = geometry.minimumHeight
            } else {
                val ty = origin + title.top - (t.topMargin - baseTopTitle)
                val cy = origin + clock.top - (c.topMargin - baseTopClock)
                e = RoundedHeaderPolicy.edges(profile, floor, left, right, ty, title.height, cy, clock.height,
                    baseStart, baseEnd, rtl, required)
                appliedMinimumHeight = baseMinimumHeight
            }
            if (bar.minimumHeight != appliedMinimumHeight) bar.minimumHeight = appliedMinimumHeight
            appliedTitle = baseTopTitle + if (centered) 0 else e.down
            appliedClock = baseTopClock + if (centered) 0 else e.down
            if (t.marginStart == e.start && c.marginEnd == e.end &&
                t.topMargin == appliedTitle && c.topMargin == appliedClock) return
            t.marginStart = e.start; c.marginEnd = e.end
            t.topMargin = appliedTitle; c.topMargin = appliedClock
            title.layoutParams = t; clock.layoutParams = c
        }
    }

    fun bind(activity: Activity, previous: Binding?, roundMode: Boolean): Binding? {
        val bar = activity.findViewById<View>(R.id.top) as? RelativeLayout
        // 有额外操作按钮的栏维持原排版；其他页面同名的时间戳也不能接管。
        val title = bar?.findViewById<View>(R.id.pageName) as? TextView
        val clock = bar?.findViewById<View>(R.id.timeText) as? TextView
        val candidate = bar != null && bar.childCount == 2 && title?.parent === bar && clock?.parent === bar &&
            anchoredPair(title, clock)
        val p = if (candidate) ScreenCalibration.current(activity) ?: platformRounded(activity, roundMode) else null
        if (p?.shape != ScreenProfile.Shape.ROUNDED || !ScreenBand.enabled(activity, p)) {
            previous?.release()
            return null
        }
        val floor = p.horizontalFloor(PaddingSettings.readPercents())
        if (previous != null && previous.bar === bar && previous.profile == p && previous.floor == floor) return previous
        previous?.release()
        return Binding(checkNotNull(bar), checkNotNull(title), checkNotNull(clock), p, floor)
    }

    private fun anchoredPair(title: View, clock: View): Boolean {
        val t = (title.layoutParams as? RelativeLayout.LayoutParams)?.rules ?: return false
        val c = (clock.layoutParams as? RelativeLayout.LayoutParams)?.rules ?: return false
        return (t[RelativeLayout.START_OF] == clock.id || t[RelativeLayout.LEFT_OF] == clock.id ||
            t[RelativeLayout.RIGHT_OF] == clock.id) &&
            (c[RelativeLayout.ALIGN_PARENT_END] != 0 || c[RelativeLayout.ALIGN_PARENT_RIGHT] != 0 ||
                c[RelativeLayout.ALIGN_PARENT_LEFT] != 0)
    }

    /** 没有手工校准时只采用系统明确给出的物理圆角；不凭品牌或长宽比捏造半径。 */
    private fun platformRounded(activity: Activity, roundMode: Boolean): ScreenProfile? {
        if (!roundMode || Build.VERSION.SDK_INT < 31 || RoundScreenCompat.reportedRound(activity)) return null
        return PlatformCorners.read(activity)
    }

    // 单独的类避免 Android 4.4 的类校验器解析 RoundedCorner / WindowMetrics。
    @android.annotation.TargetApi(31)
    private object PlatformCorners {
        fun read(activity: Activity): ScreenProfile? = runCatching {
            val metrics = activity.windowManager.maximumWindowMetrics
            val bounds = metrics.bounds
            val display = ScreenCalibration.screen(activity)
            if (bounds.left != 0 || bounds.top != 0 || bounds.width() != display.width || bounds.height() != display.height)
                return@runCatching null
            val radii = (0..3).map { i ->
                val corner = metrics.windowInsets.getRoundedCorner(i) ?: return@map 0
                val r = corner.radius
                val x = if (i == 0 || i == 3) r else display.width - r
                val y = if (i < 2) r else display.height - r
                if (kotlin.math.abs(x - corner.center.x) > 1 || kotlin.math.abs(y - corner.center.y) > 1)
                    return@runCatching null // 窗口坐标并非整块物理屏幕，不能套用四角半径。
                r
            }
            if (radii.take(2).all { it == 0 } ||
                (display.width == display.height && radii.all { it >= display.maxRadius - 1 })) return@runCatching null
            display.copy(shape = ScreenProfile.Shape.ROUNDED, radii = radii).takeIf { it.valid() }
        }.getOrNull()
    }
}
