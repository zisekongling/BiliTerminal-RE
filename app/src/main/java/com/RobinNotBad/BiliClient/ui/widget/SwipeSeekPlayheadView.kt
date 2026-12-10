package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * 横划调进度浮层里那根「当前播放位置」竖线（26.12.10）。
 *
 * 小进度条的填充条画的是拖动目标，这根线标的是视频**此刻真正的播放位置**：
 * 两条参照叠在同一条轨道上，才看得出这次拖动离当前位置有多远。
 *
 * 画法分三层，为的是在两种界面风格下都「亮眼」：
 * 1. 半透明琥珀光晕（比本体宽一圈，暗底的浮层上像一圈辉光）；
 * 2. 深色细边（浅色「经典」皮肤下靠它把亮线从白底里勾出来）；
 * 3. 琥珀色本体。
 *
 * 颜色写死不跟皮肤走：皮肤给的是白 / 灰这类中性色（见 styleSwipeSeekBar），
 * 跟着换就成了同色，反而看不见。竖向超出轨道的那几 dp 靠父容器 clipChildren=false 放行。
 */
class SwipeSeekPlayheadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x3DFFD54F
        style = Paint.Style.FILL
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xA6000000.toInt()
        style = Paint.Style.FILL
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD54F.toInt()
        style = Paint.Style.FILL
    }

    /** 光晕往两侧各外扩多少 px。 */
    private val glowSpread = 1.8f * density

    /** 深色边往两侧各外扩多少 px。 */
    private val edgeSpread = 0.8f * density

    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // 端头半径取半宽：本体是一根竖着的胶囊，与轨道的圆角条观感一致
        val radius = w / 2f

        rect.set(-glowSpread, 0f, w + glowSpread, h)
        canvas.drawRoundRect(rect, radius + glowSpread, radius + glowSpread, glowPaint)

        rect.set(-edgeSpread, 0f, w + edgeSpread, h)
        canvas.drawRoundRect(rect, radius + edgeSpread, radius + edgeSpread, edgePaint)

        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, radius, radius, corePaint)
    }
}
