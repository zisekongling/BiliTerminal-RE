package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.google.android.material.R as MaterialR

/** 长短视频的进度条在布局加载时共用一次初始化。长视频的其余按钮由槽位渲染器摆放。 */
class PlayerControlBar(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onFinishInflate() {
        super.onFinishInflate()
        if (!UiStyle.isStrict()) return

        PlayerSlider.applyTo(findViewById<SeekBar>(R.id.videoprogress))

        // 严格档短视频与长视频同样可以横滑。把播放键放在初始视口内，窄屏也给每颗按钮留足热区。
        val row = findViewById<LinearLayout>(R.id.short_player_buttons) ?: return
        val time = findViewById<TextView>(R.id.text_progress)
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_body_small))
        val parent = row.parent as ViewGroup
        val density = resources.displayMetrics.density
        parent.setPadding(parent.paddingLeft, (2f * density).toInt(), parent.paddingRight, (4f * density).toInt())
        val scroll = HorizontalScrollView(context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
        }
        val placement = row.layoutParams
        parent.removeView(row)
        parent.addView(scroll, placement)
        scroll.addView(row, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        val touch = resources.getDimensionPixelSize(R.dimen.strict_player_bottom_button_size)
        val iconPad = (touch - resources.getDimensionPixelSize(R.dimen.strict_player_bottom_icon_size)) / 2
        for (index in 0 until row.childCount) {
            val button = row.getChildAt(index)
            button.layoutParams = (button.layoutParams as LayoutParams).apply {
                height = touch
                width = if (button is TextView) LayoutParams.WRAP_CONTENT else touch
                weight = 0f
            }
            button.minimumWidth = touch
            if (button is PlayerPlayButton) continue
            button.setBackgroundResource(R.drawable.strict_player_action)
            if (button is ImageView) {
                button.setPadding(iconPad, iconPad, iconPad, iconPad)
            } else if (button is TextView) {
                button.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_label_small))
                button.setTextColor(ThemeAttrs.color(context, MaterialR.attr.colorOnSurface))
            }
        }
        val play = row.findViewById<PlayerPlayButton>(R.id.button_video)
        scroll.post { scroll.scrollTo(play.left + (play.width - scroll.width) / 2, 0) }
    }
}
