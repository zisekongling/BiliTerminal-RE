package com.RobinNotBad.BiliClient.player

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import kotlin.math.roundToInt

/**
 * 控制栏收起时只借走原来的时钟与电量行。共用同一个时钟、广播与读屏节点；
 * 透明的临时父容器没有点击监听，不扩大返回键热区，也不拦播放手势。
 */
internal class PlayerStatusStrip(private val bar: RelativeLayout) {
    private val strip = bar.findViewById<LinearLayout>(R.id.clock_layout)
    private val clock = strip.findViewById<TextView>(R.id.clock)
    private val battery = strip.findViewById<View>(R.id.battery)
    private val percent = strip.findViewById<TextView>(R.id.battery_percent)
    private val barIndex = bar.indexOfChild(strip)
    private var parkedHost: RelativeLayout? = null
    private var collapsed = false
    private var cardOpen = false
    private var keep = false

    fun refresh(newUi: Boolean) {
        keep = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_STATUS_WHEN_HIDDEN, false)
        val showClock = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_CLOCK, true)
        val showBattery = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_BATTERY, true)
        clock.visibility = if (showClock) View.VISIBLE else View.GONE
        // 时钟开关不能再关掉它的父布局：电量可以单独显示。
        strip.visibility = if (showClock || showBattery) View.VISIBLE else View.GONE
        if (!newUi) {
            val scale = storedScale()
            clock.textSize = 8f * scale
            percent.textSize = 8f * scale
            val density = bar.resources.displayMetrics.density
            battery.layoutParams = battery.layoutParams.apply {
                width = (16f * density * scale).roundToInt()
                height = (8f * density * scale).roundToInt()
            }
        }
        syncPlacement()
    }

    fun setCollapsed(value: Boolean) {
        collapsed = value
        syncPlacement()
    }

    fun setCardOpen(value: Boolean) {
        cardOpen = value
        syncPlacement()
    }

    private fun syncPlacement() {
        if (!PlayerStatusPolicy.pin(keep, collapsed, cardOpen, strip.visibility == View.VISIBLE)) {
            val host = parkedHost ?: return
            if (strip.parent === host) {
                host.removeView(strip)
                bar.addView(strip, barIndex.coerceAtMost(bar.childCount))
            }
            host.visibility = View.GONE
            return
        }
        val parent = bar.parent as? ViewGroup ?: return
        val host = parkedHost ?: RelativeLayout(bar.context).also {
            // 与顶栏共用父容器和锚点：新版在 FrameLayout 上，旧版在 RelativeLayout 上。
            // 圆屏继续使用既有的顶端留白与居中规则，不把信息贴进表盘的两角。
            val width = ViewGroup.LayoutParams.MATCH_PARENT
            val height = ViewGroup.LayoutParams.WRAP_CONTENT
            val lp = when (parent) {
                is FrameLayout -> FrameLayout.LayoutParams(width, height, Gravity.TOP)
                is RelativeLayout -> RelativeLayout.LayoutParams(width, height).apply { addRule(RelativeLayout.ALIGN_PARENT_TOP) }
                else -> return
            }
            // 容器本身不可聚焦，子控件仍可供无障碍读取。
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            parent.addView(it, parent.indexOfChild(bar) + 1, lp)
            parkedHost = it
        }
        host.setPadding(bar.paddingLeft, bar.paddingTop, bar.paddingRight, bar.paddingBottom)
        host.minimumHeight = bar.height
        if (strip.parent !== host) {
            bar.removeView(strip)
            // 两个父容器都是 RelativeLayout，电量行原有的居中/靠边 LayoutParams 可原样复用。
            host.addView(strip)
        }
        host.visibility = View.VISIBLE
    }

    companion object {
        fun storedScale() = PlayerStatusPolicy.scale(
            SharedPreferencesUtil.getString(SettingsKeys.PLAYER_UI_STATUS_SCALE, PlayerStatusPolicy.DEFAULT_SCALE)
        )
    }
}
