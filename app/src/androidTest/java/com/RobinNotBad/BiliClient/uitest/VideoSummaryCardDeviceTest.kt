package com.RobinNotBad.BiliClient.uitest

import android.graphics.Rect
import android.view.LayoutInflater
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.info.VideoSummaryCardUi
import com.RobinNotBad.BiliClient.ui.widget.RotaryNestedScrollView
import org.junit.Assert.*
import org.junit.Test

/** 使用实际详情页布局和摘要控件，离线验证按钮、展开、定位和用户手势取消。 */
class VideoSummaryCardDeviceTest {
    @Test fun actualSummaryLayoutShowsFeedbackAndDoesNotStealManualScroll() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val ctx = ContextThemeWrapper(inst.targetContext, R.style.Theme_BiliClient)
            val root = LayoutInflater.from(ctx).inflate(R.layout.fragment_video_info, null) as RotaryNestedScrollView
            val ui = VideoSummaryCardUi(root)
            // 原始布局下摘要位于操作区下方，模拟小屏。
            val width = (ctx.resources.displayMetrics.density * 220).toInt()
            val height = (ctx.resources.displayMetrics.density * 180).toInt()
            fun layout() {
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, width, height)
            }
            layout()
            val normalLabel = ui.button.text.toString()
            val initial = ui.interaction.beginRequest(root.scrollY)!!
            ui.setLoading(true)
            assertEquals(ctx.getString(R.string.btn_video_conclusion_loading), ui.button.text.toString())
            assertNull(ui.interaction.beginRequest(root.scrollY))
            ui.setLoading(false)
            assertEquals(normalLabel, ui.button.text.toString())
            ui.summaryText.text = "摘要第一行\n" + "测试正文\n".repeat(30)
            ui.showSummary()
            layout()
            val header = root.findViewById<TextView>(R.id.ai_summary_header)
            val rect = Rect()
            header.getDrawingRect(rect)
            root.offsetDescendantRectToMyCoords(header, rect)
            assertTrue(rect.top > root.height)
            val reveal = ui.interaction.finishRequest(initial)!!
            ui.revealIfNeeded(reveal)
            assertEquals(rect.top, root.scrollY + root.paddingTop)
            val visible = root.scrollY
            ui.revealIfNeeded(ui.interaction.newReveal(visible))
            assertEquals(visible, root.scrollY)

            root.scrollTo(0, 0)
            val stale = ui.interaction.newReveal(root.scrollY)
            val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 2f, 2f, 0)
            try {
                root.dispatchTouchEvent(event)
                event.action = MotionEvent.ACTION_CANCEL
                root.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
            ui.revealIfNeeded(stale)
            assertEquals(0, root.scrollY)
            header.performClick()
            assertEquals(View.GONE, root.findViewById<View>(R.id.ai_summary_body).visibility)
            ui.dispose()
        }
    }
}
