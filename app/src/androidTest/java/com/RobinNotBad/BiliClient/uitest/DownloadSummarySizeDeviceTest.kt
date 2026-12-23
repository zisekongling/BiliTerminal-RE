package com.RobinNotBad.BiliClient.uitest

import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.local.configureSquareDownloadSummary
import org.junit.Assert.*
import org.junit.Test

class DownloadSummarySizeDeviceTest {
    @Test fun narrowSquareKeepsReportedProgressInTwoRows() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val base = inst.targetContext
            for ((width, fontScale) in listOf(180 to 1f, 280 to 1.5f, 360 to 1f)) {
                val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                    screenWidthDp = width
                    this.fontScale = fontScale
                })
                val bar = LayoutInflater.from(context).inflate(R.layout.download_bottom_bar, null) as LinearLayout
                bar.visibility = View.VISIBLE
                val percent = bar.findViewById<TextView>(R.id.text_total_percent)
                val speed = bar.findViewById<TextView>(R.id.text_total_speed)
                val eta = bar.findViewById<TextView>(R.id.text_total_eta)
                percent.text = "2/4 2并行 (34.3%)"
                speed.text = "134.5 KB/s"
                eta.text = "7分21秒"
                configureSquareDownloadSummary(bar)
                configureSquareDownloadSummary(bar)
                val px = (context.resources.displayMetrics.density * width).toInt()
                bar.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                bar.layout(0, 0, px, bar.measuredHeight)
                listOf(percent, speed, eta).forEach { assertEquals(1, it.lineCount) }
                assertSame(speed.parent, eta.parent)
                if (width == 360) assertSame(percent.parent, speed.parent) else {
                    assertSame(bar, percent.parent)
                    assertTrue(percent.width > speed.width)
                    assertEquals(0, percent.layout.getEllipsisCount(0))
                }
            }
        }
    }
}
