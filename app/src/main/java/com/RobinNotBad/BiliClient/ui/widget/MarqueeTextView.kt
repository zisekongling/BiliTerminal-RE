package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.text.TextUtils
import android.util.AttributeSet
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

    init {
        setMarquee()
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