package com.RobinNotBad.BiliClient.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.widget.TextView
import com.RobinNotBad.BiliClient.util.TimeUtil

/**
 * 显示"时:分"并在整分钟自刷新的 TextView。
 *
 * <p><b>为什么不用 {@code @JvmOverloads} 主构造</b>：minSdk 19 下绝不能调
 * {@code TextView(context, attrs, defStyleAttr, defStyleRes)} 这个 4 参构造，它是 API 21 才有的。
 * 而 `@JvmOverloads` 生成的 2 参构造（XML inflate 用的那个）方法体里调的正是它 ——
 * 4.4 上一被布局解析就会崩。改写成三个显式次构造之后，每个都只碰 API 1 就存在的重载。
 */
@SuppressLint("AppCompatCustomView")
class TextClock : TextView {

    constructor(context: Context) : super(context) {
        init()
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init()
    }

    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr) {
        init()
    }

    private var stopped = false
    private var ticking = false

    /**
     * 是否由外部托管文字（顶栏灵动岛用）。
     *
     * 打开后 [startTick] 直接返回：`onAttachedToWindow` / `onScreenStateChanged` /
     * `onVisibilityAggregated` 都会调它，如果不拦住，亮屏或重新可见时会把灵动岛的事件文字
     * 覆盖回时间。关闭时再 [startTick] 就能恢复自走时钟。
     */
    @Volatile
    var externallyManaged: Boolean = false

    fun init() {
        typeface = Typeface.DEFAULT_BOLD
        // 数字字形的墨迹右沿可能比行宽多出 1px（如 0.5 字号下的「04:44」），
        // wrap_content 只按行宽取整会让最右一列被 View 边界裁掉；补 1px 右内边距兜住。
        setPadding(paddingLeft, paddingTop, paddingRight + 1, paddingBottom)
    }

    private val ticker = object : Runnable {
        override fun run() {
            removeCallbacks(this)
            if (stopped) return

            ticking = true
            val now = System.currentTimeMillis()
            val nextText = TimeUtil.formatTime(now)
            // 文本没变时不要 setText：TextView 会 requestLayout，而本控件在布局期间的
            // onVisibilityAggregated 会再次 startTick，形成每帧重排的死循环。
            if (text?.toString() != nextText) text = nextText

            val next = 60000 - now % 60000
            postDelayed(this, next)
        }
    }

    fun startTick() {
        if (externallyManaged) return
        // onVisibilityAggregated(true) 在每次布局都会回调；已经在走就不要再触发一次 setText。
        if (!stopped && ticking) return
        stopped = false
        ticker.run()
    }

    fun stopTick() {
        stopped = true
        ticking = false
        removeCallbacks(ticker)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTick()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopTick()
    }

    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)

        if (screenState == SCREEN_STATE_ON) startTick()
        else stopTick()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)

        if (isVisible) startTick()
        else stopTick()
    }
}
