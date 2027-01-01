package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.widget.TopbarCornerInset
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 一次播放页创建时的顶栏布局；不持有 Activity，也不参与视频/控制栏几何。 */
internal class PlayerTopbarLayout private constructor(val centered: Boolean, val cornerPx: Int) {
    companion object {
        fun read(context: Context): PlayerTopbarLayout {
            val centered = RoundScreenCompat.isTopbarRoundEnabled(context)
            val raw = SharedPreferencesUtil.getInt(SettingsKeys.TOPBAR_CORNER_INSET, 0)
            return PlayerTopbarLayout(centered,
                TopbarCornerInset.resolvePx(raw, context.resources.displayMetrics.density, centered))
        }
    }

    /** 在刚载入的旧版布局上应用一次。只内缩内容，整个顶栏仍可点击返回。 */
    fun bindLegacy(bar: RelativeLayout, screenWidth: Int) {
        if (!centered) {
            if (cornerPx > 0) {
                bar.setPadding(bar.paddingLeft + cornerPx, bar.paddingTop,
                    bar.paddingRight + cornerPx, bar.paddingBottom)
            }
            return
        }
        val padding = (screenWidth * 0.03).toInt()
        bar.setPadding(padding * 7, padding, padding * 7, 0)
        val clockLayout = bar.findViewById<LinearLayout>(R.id.clock_layout)
        clockLayout.orientation = LinearLayout.HORIZONTAL
        clockLayout.layoutParams = RelativeLayout.LayoutParams(-2, -2).apply {
            addRule(RelativeLayout.CENTER_HORIZONTAL)
        }
        val title = bar.findViewById<TextView>(R.id.text_title)
        title.layoutParams = RelativeLayout.LayoutParams(-1, -2).apply {
            addRule(RelativeLayout.BELOW, R.id.clock_layout)
            topMargin = padding / 2
        }
        title.gravity = Gravity.CENTER
        val clock = clockLayout.findViewById<TextView>(R.id.clock)
        clock.layoutParams = (clock.layoutParams as LinearLayout.LayoutParams).apply {
            leftMargin = padding / 2
            topMargin = padding / 4
        }
    }
}
