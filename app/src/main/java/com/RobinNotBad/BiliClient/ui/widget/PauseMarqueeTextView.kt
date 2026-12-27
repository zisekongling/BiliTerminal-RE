package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.os.SystemClock
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import androidx.appcompat.widget.AppCompatTextView
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.RobinNotBad.BiliClient.util.PowerSavePolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 滚到头会停几秒、再从头开始下一轮的跑马灯（听歌主控台的歌名）。
 *
 * 系统自带的跑马灯（`ellipsize="marquee"`）一轮接一轮无缝循环，没有「停下来让人读完」的时刻；
 * 播放中歌名又会被每 0.4 秒一次的进度快照反复 setText，滚动被不断复位，看起来就是来回乱跳。
 *
 * 这里自己滚：文字比控件宽时从左往右匀速滚，滚到头停 [PAUSE_MS] 再回到开头开始下一轮；
 * 文字放得下就静止不动。全局「文字跑马灯」开关关掉或处于省电模式时不滚，退回省略号截断。
 *
 * 基类用 AppCompatTextView 而不是原生 TextView，理由与 [MarqueeTextView] 相同。
 */
class PauseMarqueeTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : AppCompatTextView(context, attrs, defStyle) {

    companion object {
        /** 滚到头后停多久再开始下一轮。 */
        const val PAUSE_MS = 3000L

        /** 滚动速度（dp/秒），与系统跑马灯的观感速度接近。 */
        private const val SPEED_DP_PER_SEC = 30f
    }

    private val speedPxPerMs: Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, SPEED_DP_PER_SEC, resources.displayMetrics
    ) / 1000f

    /** 布局里写死的对齐方式；文字放不下要滚时临时换成靠左，滚完恢复。 */
    private val declaredGravity: Int = gravity

    private var offsetPx = 0f
    private var lastFrameMs = 0L
    private var scrolling = false
    private var cachedMaxScrollPx = -1

    private val frame = object : Runnable {
        override fun run() {
            if (!scrolling) return
            val max = if (cachedMaxScrollPx >= 0) cachedMaxScrollPx else maxScrollPx()
            if (max <= 0) {
                settle()
                return
            }
            val now = SystemClock.uptimeMillis()
            val elapsed = (now - lastFrameMs).coerceIn(0L, 64L)
            lastFrameMs = now
            offsetPx = (offsetPx + elapsed * speedPxPerMs).coerceAtMost(max.toFloat())
            scrollTo(offsetPx.toInt(), 0)
            if (offsetPx >= max) {
                // 滚到头：停一会儿，再回开头开始下一轮
                scrolling = false
                postDelayed(restart, PAUSE_MS)
            } else {
                postOnAnimation(this)
            }
        }
    }

    private val restart = Runnable { start() }

    init {
        setSingleLine()
    }

    /** 全局「文字跑马灯」开关与省电模式都允许时才滚。 */
    private fun marqueeAllowed(): Boolean = PowerSavePolicy.allowMarquee(
        SharedPreferencesUtil.getBoolean(SettingsKeys.MARQUEE_ENABLE, true),
        PowerSaveManager.isEnabled()
    )

    /** 文字比控件宽出多少像素（放得下就是 0），结果缓存到 [cachedMaxScrollPx]。 */
    private fun maxScrollPx(): Int {
        val textWidth = paint.measureText(text?.toString().orEmpty())
        val value = (textWidth + compoundPaddingLeft + compoundPaddingRight - width).toInt().coerceAtLeast(0)
        cachedMaxScrollPx = value
        return value
    }

    /** 从开头开始滚；不该滚或放得下就静止。 */
    private fun start() {
        removeCallbacks(frame)
        removeCallbacks(restart)
        offsetPx = 0f
        scrollTo(0, 0)
        if (!isAttachedToWindow || width <= 0 || !marqueeAllowed() || maxScrollPx() <= 0) {
            settle()
            return
        }
        ellipsize = null
        gravity = (declaredGravity and Gravity.VERTICAL_GRAVITY_MASK) or Gravity.START
        scrolling = true
        lastFrameMs = SystemClock.uptimeMillis()
        postOnAnimation(frame)
    }

    /** 不滚了：恢复布局里写的对齐方式，放不下的文字退回省略号截断。 */
    private fun settle() {
        scrolling = false
        removeCallbacks(frame)
        removeCallbacks(restart)
        offsetPx = 0f
        scrollTo(0, 0)
        gravity = declaredGravity
        ellipsize = if (maxScrollPx() > 0) TextUtils.TruncateAt.END else null
    }

    private fun stop() {
        scrolling = false
        removeCallbacks(frame)
        removeCallbacks(restart)
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        cachedMaxScrollPx = -1
        if (isAttachedToWindow) start()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) {
            cachedMaxScrollPx = -1
            if (isAttachedToWindow) start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            if (isAttachedToWindow) start()
        } else {
            stop()
        }
    }
}
