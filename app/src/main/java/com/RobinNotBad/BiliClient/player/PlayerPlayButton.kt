package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.util.AttributeSet
import android.widget.ImageView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.widget.VectorImageButton

/**
 * 长视频和短视频分别在缓冲、播放、暂停、结束等回调切图。严格档统一把带灰底的旧图
 * 换成单色图标，按压反馈由按钮本身绘制，避免状态切换后又出现第二层圆底。
 */
class PlayerPlayButton(context: Context, attrs: AttributeSet) : VectorImageButton(context, attrs) {
    private val strict = UiStyle.isStrict()

    init {
        if (strict) {
            setBackgroundResource(ThemeAttrs.drawableRes(context, R.attr.playerCenterButton))
            setColorFilter(ColorScheme.WearStrict.ON_PRIMARY)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            // 父类已在构造时读过 srcCompat，首次换图也要走严格档。
            val source = context.obtainStyledAttributes(attrs, intArrayOf(androidx.appcompat.R.attr.srcCompat))
            val icon = source.getResourceId(0, 0)
            source.recycle()
            setImageResource(icon)
        }
    }

    override fun setImageResource(resId: Int) {
        if (!strict) {
            super.setImageResource(resId)
            return
        }
        val icon = when (resId) {
            R.drawable.btn_player_play -> R.drawable.ic_player_v2_play
            R.drawable.btn_player_pause -> R.drawable.ic_player_v2_pause
            else -> resId
        }
        contentDescription = context.getString(
            if (icon == R.drawable.ic_player_v2_pause) R.string.audio_notif_pause
            else R.string.audio_notif_play
        )
        super.setImageResource(icon)
    }
}
