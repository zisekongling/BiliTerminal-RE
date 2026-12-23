package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.video.RecommendActivity
import com.RobinNotBad.BiliClient.activity.video.ShortVideoPlayerActivity
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** #741/#742：只在显式指定的干净测试设备运行，不需要登录或视频成功加载。 */
class ShortVideoMenuReturnTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private inline fun <reified T : Activity> resumed(): T {
        val timeout = SystemClock.elapsedRealtime() + 8000L
        do {
            var page: T? = null
            inst.runOnMainSync {
                page = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<T>().firstOrNull()
            }
            page?.let { return it }
            SystemClock.sleep(50L)
        } while (SystemClock.elapsedRealtime() < timeout)
        throw AssertionError("未返回预期页面：" + T::class.java.simpleName)
    }

    private fun label(view: View, text: String): View? {
        if ((view as? TextView)?.text?.toString() == text || view.contentDescription?.toString() == text)
            return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            label(view.getChildAt(i), text)?.let { return it }
        }
        return null
    }

    @Test fun shortVideoReturnsToSameMenuThenSameHome() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val enabledKey = SharedPreferencesUtil.MENU_ENABLED
        val previous = prefs.getString(enabledKey, null)
        try {
            assertTrue(prefs.edit().putString(enabledKey, "recommend;short_video;settings").commit())
            val start = Intent(inst.targetContext, RecommendActivity::class.java)
                .putExtra("from", "recommend").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<RecommendActivity>(start).use {
                val home = resumed<RecommendActivity>()
                inst.runOnMainSync { home.menuClick.run() }
                val menu = resumed<MenuActivity>()
                repeat(2) { n ->
                    inst.runOnMainSync {
                        val root = menu.findViewById<View>(R.id.menu_layout)
                        var target = label(root, MenuActivity.btnNames.getValue("short_video").first)
                        while (target != null && !target.isClickable) target = target.parent as? View
                        assertTrue("未找到短视频菜单项", target?.performClick() == true)
                    }
                    val child = resumed<ShortVideoPlayerActivity>()
                    inst.runOnMainSync {
                        assertFalse(child.isTaskRoot)
                        assertSame(home, BiliTerminal.getInstanceActivityOnTop())
                        if (n == 0) child.onBackPressed() else child.menuClick.run()
                    }
                    assertSame(menu, resumed<MenuActivity>())
                }
                inst.runOnMainSync { menu.onBackPressed() }
                assertSame(home, resumed<RecommendActivity>())
            }
        } finally {
            assertTrue(prefs.edit().putString(enabledKey, previous).commit())
        }
    }
}
