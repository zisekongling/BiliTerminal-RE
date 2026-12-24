package com.RobinNotBad.BiliClient.activity.video.info

import android.graphics.Rect
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.widget.RotaryNestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/** 仅针对视频详情里的摘要按钮和总结卡片，不改变通用滚动或网络请求行为。 */
internal class VideoSummaryCardUi(val scroll: RotaryNestedScrollView) {
    val button: MaterialButton = scroll.findViewById(R.id.video_summary)
    private val card: MaterialCardView = scroll.findViewById(R.id.ai_summary_card)
    private val header: TextView = scroll.findViewById(R.id.ai_summary_header)
    private val body: LinearLayout = scroll.findViewById(R.id.ai_summary_body)
    val summaryText: TextView = scroll.findViewById(R.id.ai_summary_text)
    val sections: LinearLayout = scroll.findViewById(R.id.ai_summary_sections)
    val interaction = VideoSummaryInteraction()
    private var expanded = false

    init {
        setLoading(false)
        hideSummary()
        scroll.onUserScrollInteraction = interaction::onUserInteraction
        header.setOnClickListener {
            interaction.onUserInteraction()
            setExpanded(!expanded)
        }
    }

    fun setLoading(loading: Boolean) {
        button.setText(if (loading) R.string.btn_video_conclusion_loading else R.string.text_fragmentvideoinfo_01)
        // 保持焦点位置不动，尤其是方屏/键盘；重复请求由 interaction 的主线程闸门挡掉。
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        body.visibility = if (value) View.VISIBLE else View.GONE
        header.setCompoundDrawablesRelativeWithIntrinsicBounds(
            0, 0, if (value) R.drawable.arrow_up else R.drawable.arrow_down, 0
        )
    }

    fun showSummary() {
        card.visibility = View.VISIBLE
        setExpanded(true)
    }

    fun hideSummary() {
        card.visibility = View.GONE
        setExpanded(false)
        summaryText.text = ""
        sections.removeAllViews()
    }

    /** 等卡片真正展开、计算完高度再定位，以免拿到上次的坐标或 0 高度。 */
    fun revealAfterLayout(reveal: VideoSummaryInteraction.Reveal, isForeground: () -> Boolean) {
        scroll.doOnPreDraw {
            if (isForeground()) revealIfNeeded(reveal)
        }
    }

    /** 同帧定位，不留下会与手动表冠/触摸争抢的滚动动画。 */
    fun revealIfNeeded(reveal: VideoSummaryInteraction.Reveal) {
        if (!expanded || card.visibility != View.VISIBLE ||
            !interaction.canReveal(reveal, scroll.scrollY) ||
            header.height <= 0 || summaryText.height <= 0
        ) return
        val headerRect = Rect()
        header.getDrawingRect(headerRect)
        scroll.offsetDescendantRectToMyCoords(header, headerRect)
        val textRect = Rect()
        summaryText.getDrawingRect(textRect)
        scroll.offsetDescendantRectToMyCoords(summaryText, textRect)
        val previewBottom = minOf(textRect.bottom, textRect.top + summaryText.lineHeight)
        VideoSummaryInteraction.targetScrollY(
            scroll.scrollY, scroll.height, scroll.paddingTop, scroll.paddingBottom,
            headerRect.top, previewBottom
        )?.let { scroll.scrollTo(scroll.scrollX, it) }
    }

    fun dispose() {
        interaction.dispose()
        scroll.onUserScrollInteraction = null
        button.setOnClickListener(null)
        header.setOnClickListener(null)
    }
}
