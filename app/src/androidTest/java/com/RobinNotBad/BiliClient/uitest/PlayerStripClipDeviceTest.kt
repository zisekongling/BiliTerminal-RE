package com.RobinNotBad.BiliClient.uitest

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.ui.widget.MaxWidthHorizontalScrollView
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerStripClipDeviceTest {
    /** 用纯色行隔离按钮图案。通过父容器绘制，覆盖横滑后画布原点偏移的情况。 */
    @Test fun bothEdgesStayRoundedWhenScrollingAndResizing() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val context = inst.targetContext
            val parent = FrameLayout(context)
            val strip = MaxWidthHorizontalScrollView(context).apply {
                background = null
                isHorizontalScrollBarEnabled = false
                setPadding(4, 4, 4, 4)
                addView(View(context).apply {
                    minimumWidth = 300
                    minimumHeight = 40
                    setBackgroundColor(Color.WHITE)
                }, WRAP_CONTENT, WRAP_CONTENT)
            }
            parent.addView(strip, WRAP_CONTENT, WRAP_CONTENT)
            val bitmap = Bitmap.createBitmap(320, 48, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            fun layoutStrip(limit: Int) {
                strip.maxWidthPx = limit
                parent.measure(
                    View.MeasureSpec.makeMeasureSpec(bitmap.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(bitmap.height, View.MeasureSpec.EXACTLY)
                )
                parent.layout(0, 0, bitmap.width, bitmap.height)
            }
            fun checkEdges(offset: Int, corner: Int) {
                strip.scrollTo(offset, 0)
                assertEquals(offset, strip.scrollX)
                bitmap.eraseColor(Color.TRANSPARENT)
                parent.draw(canvas)
                for (x in listOf(5, strip.width - 6)) {
                    assertEquals(corner, bitmap.getPixel(x, 5))
                    assertEquals(corner, bitmap.getPixel(x, 42))
                    assertEquals(Color.WHITE, bitmap.getPixel(x, 24))
                }
                assertEquals(Color.WHITE, bitmap.getPixel(strip.width / 2, 5))
            }
            layoutStrip(128)
            checkEdges(0, Color.TRANSPARENT)
            checkEdges(57, Color.TRANSPARENT)
            checkEdges(180, Color.TRANSPARENT)
            layoutStrip(64)
            checkEdges(120, Color.TRANSPARENT)
            layoutStrip(MaxWidthHorizontalScrollView.UNLIMITED)
            assertEquals(308, strip.width)
            checkEdges(0, Color.WHITE)
        }
    }
}
