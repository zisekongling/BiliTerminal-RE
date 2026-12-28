package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Rect
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.widget.AppCompatTextView
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.RobinNotBad.BiliClient.util.PowerSavePolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

// 基类用 AppCompatTextView 而不是原生 TextView：布局里给跑马灯标题加的图标走
// app:drawableStartCompat（矢量），只有 AppCompatTextView 的构造函数会去读 Compat 属性；
// 换成原生 TextView 的话 app:* 属性被静默忽略，图标直接不显示（详见 docs/architecture-map.md 兼容清单）
class MarqueeTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : AppCompatTextView(context, attrs, defStyle) {

    /** 播放页标题在「更多」滚动列表抢占焦点后仍要继续滚动。其他页面保持系统默认行为。 */
    var keepMarqueeOnFocusLoss = false

    init {
        setMarquee()
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        if (!focused) restartSelectedMarquee()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == View.VISIBLE) restartSelectedMarquee()
    }

    private fun restartSelectedMarquee() {
        // Android TextView 在焦点丢失时无条件 stopMarquee()，即使仍然 selected。
        // 只恢复已启用且可见的标题，不抢回焦点，也不绕过全局/省电开关。
        if (!keepMarqueeOnFocusLoss || !isSelected || ellipsize != TextUtils.TruncateAt.MARQUEE ||
            !isShown || !hasWindowFocus() ||
            !PowerSavePolicy.allowMarquee(
                SharedPreferencesUtil.getBoolean(SettingsKeys.MARQUEE_ENABLE, true),
                PowerSaveManager.isEnabled()
            )
        ) return
        isSelected = false
        isSelected = true
    }

    /**
     * 按业务开关临时关掉跑马灯（反馈 #490：私信名字）。
     *
     * 布局里所有 MarqueeTextView 在构造时就按全局「文字跑马灯」开关定过一次；
     * 有些页面还有自己的开关（如「私信名字跑马灯」），那就得能在绑定时按条目当前值再定一次。
     * 关掉时回落 [TextUtils.TruncateAt.END] 省略号——长名字仍看得见开头，不会被截成 0 宽；
     * 打开时**重新走一遍** [setMarquee]，所以全局开关关着时本开关也点不亮跑马灯。
     */
    fun setMarqueeEnabled(enabled: Boolean) {
        if (enabled) {
            setMarquee()
        } else {
            isSelected = false
            ellipsize = TextUtils.TruncateAt.END
            setSingleLine()
        }
    }

    fun setMarquee() {
        if (!isInEditMode) {
            val allow = PowerSavePolicy.allowMarquee(
                SharedPreferencesUtil.getBoolean(SettingsKeys.MARQUEE_ENABLE, true),
                PowerSaveManager.isEnabled()
            )
            if (allow) {
                isSelected = true
                ellipsize = TextUtils.TruncateAt.MARQUEE
                setSingleLine()
                marqueeRepeatLimit = -1
                isFocusable = true
                isFocusableInTouchMode = true
            } else {
                isSelected = false
                ellipsize = TextUtils.TruncateAt.END
                setSingleLine()
            }
        }
    }
}