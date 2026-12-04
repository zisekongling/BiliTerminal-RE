package com.RobinNotBad.BiliClient.util.view

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.RelativeLayout

/**
 * 页内卡片遮罩（播放器里的 `card_bg`）：每次显隐回调一次，让宿主把控制层按钮跟着收起来。
 *
 * <h3>为什么要一个 View 子类，而不是在调用处手工同步</h3>
 * `PlayerActivity` 里给 `card_bg` 赋值的位置有十几处（字幕 / 发弹幕 / 跳转时间 / 动作卡片 /
 * 分P / 清晰度 / 看点……），每一处再手动补一句「顺便藏一下按钮」，新加卡片时必然会漏。
 * 遮罩的显隐本身就是那个唯一信号，把回调挂在 [setVisibility] 上，谁改都跑不掉。
 *
 * <h3>解决的现场问题（控制台反馈 #261「锁定按钮在弹幕输入框的上方」）</h3>
 * 11.21 的 0787a4e3 只把遮罩 bringToFront 到新版控制层之上，可遮罩是半透明的
 * （经典风格 `#70000000`、M3 `#D6000000`），底下那排锁定 / 更多按钮照样透得出来，
 * 位置正好压在屏幕正中的输入卡片上，看起来就是「按钮浮在卡片上面」。
 * 真正干净的做法是卡片打开期间把整层按钮收起来，见 `PlayerCardChromePolicy`。
 */
class CardScrimLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
) : RelativeLayout(context, attrs, defStyleAttr, defStyleRes) {

    /** 遮罩从不可见变可见时为 true（= 有卡片打开）。为空时不回调（XML 膨胀阶段就是这个状态）。 */
    var onScrimVisibleChanged: ((Boolean) -> Unit)? = null

    override fun setVisibility(visibility: Int) {
        val before = this.visibility
        super.setVisibility(visibility)
        if (before == visibility) return
        onScrimVisibleChanged?.invoke(visibility == View.VISIBLE)
    }
}