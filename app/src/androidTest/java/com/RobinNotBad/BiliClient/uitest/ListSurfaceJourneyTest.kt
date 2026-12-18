package com.RobinNotBad.BiliClient.uitest

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.junit.Assert.*
import org.junit.Test

/** 用两种真实列表 XML 验证：换位不是复制；原重试、导航入口及列表身份均保留。 */
class ListSurfaceJourneyTest {
    @Test fun movesOriginalSlotsAndKeepsNativeCallbacks() {
        val raw = """{"target":"list.surface.user.history","dslVersion":2,"root":{"type":"column","children":[
            {"type":"slot","slot":"tools"},{"type":"slot","slot":"body","children":[
            {"type":"slot","slot":"error","gravity":"bottom","textSizeSp":18}]},
            {"type":"slot","slot":"footer"},{"type":"slot","slot":"header"}]}}"""
        val doc = requireNotNull(ThemeLayoutParser.parse(raw).document)
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                for (layout in listOf(R.layout.activity_simple_refresh, R.layout.activity_simple_main_refresh)) {
                    a.setContentView(layout)
                    val before = a.findViewById<View>(R.id.recyclerView)
                    val top = a.findViewById<View>(R.id.top)
                    val empty = a.findViewById<TextView>(R.id.emptyTip)
                    var retries = 0
                    empty.setOnClickListener { retries++ }
                    val surface = requireNotNull(ListPageSurface.install(a, doc, ThemeStore().resolveCurrent()))
                    assertSame(before, a.findViewById<View>(R.id.recyclerView))
                    val head = top.parent as ViewGroup
                    val outer = head.parent as ViewGroup
                    assertSame(head, outer.getChildAt(outer.childCount - 1))
                    val original = empty.text
                    empty.visibility = View.VISIBLE
                    surface.render(failed = true)
                    assertEquals(a.getText(R.string.text_load_failed_retry), empty.text)
                    empty.performClick()
                    assertEquals(1, retries)
                    surface.render(failed = false)
                    assertEquals(original, empty.text)
                    assertSame(top, a.findViewById<View>(R.id.top))
                    // 二次安装或结构不兼容时不能改动已经在显示的树。
                    assertNull(ListPageSurface.install(a, doc, ThemeStore().resolveCurrent()))
                    assertSame(before, a.findViewById<View>(R.id.recyclerView))
                }
            }
        }
    }
}
