package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.ScreenProfile
import com.RobinNotBad.BiliClient.ui.appearance.theme.ScreenShape
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeLayoutParser
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeLayoutRenderer
import org.junit.Assert.*
import org.junit.Test

/** 在真实 Android View 容器里切换窗口快照；宿主同一个可操作业务槽必须完整保留。 */
class AdaptiveLayoutSlotJourneyTest {
    @Test fun rowAndColumnKeepOneWorkingNativeControl() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val slot = """{"type":"slot","slot":"feed_list"}"""
        val doc = """{"dslVersion":2,"target":"home.recommend","root":{"type":"column","children":[$slot]},
          "variants":[{"id":"wide","when":{"orientation":"landscape"},"root":{"type":"row","children":[$slot]}}]}"""
        val source = requireNotNull(ThemeLayoutParser.parse(doc).document)
        ActivityScenario.launch<MenuActivity>(Intent(ctx, MenuActivity::class.java)).use { scene ->
            scene.onActivity { activity ->
                val original = Button(activity)
                var count = 0
                original.setOnClickListener { count++ }
                val body = FrameLayout(activity)
                val host = activity.findViewById<ViewGroup>(android.R.id.content)
                host.addView(body)
                body.addView(original)
                val small = ScreenProfile.defaultRoundWatch()
                val wide = small.copy(shape = ScreenShape.RECT, availableWidthPx = 500, availableHeightPx = 250)
                for ((n, screen) in listOf(small, wide, small).withIndex()) {
                    val root = ThemeLayoutRenderer.inflatePage(activity, source.forScreen(screen),
                        activity.resolvedAppearance().copy(screen = screen), activity.filesDir,
                        mapOf("feed_list" to original), setOf("feed_list")) as LinearLayout
                    body.removeAllViews()
                    body.addView(root)
                    assertEquals(if (n == 1) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL, root.orientation)
                    assertSame(original, (root.getChildAt(0) as FrameLayout).getChildAt(0))
                    assertTrue(original.performClick())
                    assertEquals(n + 1, count)
                    assertTrue(original.isAttachedToWindow)
                }
                host.removeView(body)
            }
        }
    }
}
