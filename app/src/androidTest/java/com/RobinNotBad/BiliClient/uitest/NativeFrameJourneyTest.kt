package com.RobinNotBad.BiliClient.uitest

import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import androidx.test.core.app.ActivityScenario
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.junit.Assert.*
import org.junit.Test

class NativeFrameJourneyTest {
    private fun document(page: String, bottom: Boolean): LayoutDocument {
        val first = if (bottom) "body" else "header"
        val last = if (bottom) "header" else "body"
        return requireNotNull(ThemeLayoutParser.parse("""{"dslVersion":2,"target":"native.frame.$page","root":{
            "type":"column","paddingHDp":4,"children":[{"type":"slot","slot":"$first"},{"type":"slot","slot":"$last"}]}}""").document)
    }

    private fun RelativeLayout.paramsOf(v: View) = v.layoutParams as RelativeLayout.LayoutParams

    @Test fun realMessageLayoutPreservesBackAndContentAndMovesHeader() {
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { s ->
            s.onActivity { a ->
                a.setContentView(R.layout.activity_message)
                val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as RelativeLayout
                val top = root.findViewById<View>(R.id.top)
                val body = root.getChildAt(1)
                val children = root.childCount
                var clicks = 0
                top.setOnClickListener { clicks++ }
                assertTrue(NativePageFrame.apply(root, "message.center", document("message.center",true), ThemeStore().resolveCurrent()))
                assertEquals(children, root.childCount)
                assertSame(top, root.findViewById<View>(R.id.top))
                assertSame(body, root.getChildAt(1))
                assertTrue(root.paramsOf(top).rules[RelativeLayout.ALIGN_PARENT_BOTTOM] != 0)
                assertEquals(top.id,root.paramsOf(body).rules[RelativeLayout.ABOVE])
                assertEquals(0,root.paramsOf(body).rules[RelativeLayout.BELOW])
                top.performClick(); assertEquals(1,clicks)
            }
        }
    }

    @Test fun frameKeepsSearchInputAndAllExistingChildrenOnNonDockablePages() {
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { s ->
            s.onActivity { a ->
                for ((page, layout) in listOf(
                    "search.main" to R.layout.activity_search,
                    "downloads.list" to R.layout.activity_simple_refresh,
                    "article.detail" to R.layout.activity_opus_info,
                    "live.detail" to R.layout.activity_live_info,
                    "home.bangumi" to R.layout.activity_bangumi
                )) {
                    a.setContentView(layout)
                    val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
                    val original = (0 until root.childCount).map { root.getChildAt(it) }
                    val oldLeft = root.paddingLeft
                    assertTrue(page, NativePageFrame.apply(root, page, document(page, false), ThemeStore().resolveCurrent()))
                    assertEquals(original, (0 until root.childCount).map { root.getChildAt(it) })
                    assertTrue(page, root.paddingLeft > oldLeft)
                }
            }
        }
    }

    @Test fun incompatibleOverlayRejectsWholeFrameWithoutPartialLayoutChanges() {
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { s ->
            s.onActivity { a ->
                a.setContentView(R.layout.activity_message)
                val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as RelativeLayout
                val top = root.findViewById<View>(R.id.top)
                val before = top.layoutParams
                val left = root.paddingLeft
                root.addView(View(a), RelativeLayout.LayoutParams(10,10))
                assertFalse(NativePageFrame.apply(root, "message.center", document("message.center",true), ThemeStore().resolveCurrent()))
                assertSame(before, top.layoutParams)
                assertEquals(left,root.paddingLeft)
            }
        }
    }
}
