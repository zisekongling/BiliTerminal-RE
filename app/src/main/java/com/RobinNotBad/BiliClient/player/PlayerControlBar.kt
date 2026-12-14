package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle

/** 长短视频的进度条在布局加载时共用一次初始化。长视频的其余按钮由槽位渲染器摆放。 */
class PlayerControlBar(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onFinishInflate() {
        super.onFinishInflate()
        if (!UiStyle.isStrict()) return

        val progress = findViewById<SeekBar>(R.id.videoprogress)
        val thumbWidth = resources.getDimensionPixelSize(R.dimen.space_xs)
        val thumbHeight = resources.getDimensionPixelSize(R.dimen.icon_md)
        progress.thumb = GradientDrawable().apply {
            setSize(thumbWidth, thumbHeight)
            cornerRadius = thumbWidth / 2f
            setColor(ColorScheme.WearStrict.PRIMARY)
        }
        progress.thumbOffset = thumbWidth / 2

        // 严格档短视频与长视频同样可以横滑。把播放键放在初始视口内，窄屏也给每颗按钮留足热区。
        val row = findViewById<LinearLayout>(R.id.short_player_buttons) ?: return
        val time = findViewById<TextView>(R.id.text_progress)
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_body_small))
        val parent = row.parent as ViewGroup
        val scroll = HorizontalScrollView(context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
        }
        val placement = row.layoutParams
        parent.removeView(row)
        parent.addView(scroll, placement)
        scroll.addView(row, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        val touch = resources.getDimensionPixelSize(R.dimen.touch_min)
        val iconPad = resources.getDimensionPixelSize(R.dimen.space_md)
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
                button.setTextColor(ColorScheme.WearStrict.ON_SURFACE)
            }
        }
        val play = row.findViewById<PlayerPlayButton>(R.id.button_video)
        scroll.post { scroll.scrollTo(play.left + (play.width - scroll.width) / 2, 0) }
    }
}
