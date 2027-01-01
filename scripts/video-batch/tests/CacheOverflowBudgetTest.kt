package com.RobinNotBad.BiliClient.ui.widget

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

/** 生产底栏 XML 和 Overflow，隔离缓存扫描；屏幕宽高/底部安全距与宿主取法一致。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27, 34], application = Application::class, qualifiers = "w240dp-h240dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class CacheOverflowBudgetTest {
    private class Screen(round: Boolean, initiallyFlush: Boolean = false) {
        init {
            val app = RuntimeEnvironment.getApplication()
            BiliTerminal.context = app
            SharedPreferencesUtil.sharedPreferences = app.getSharedPreferences("overflow-fixture", 0)
            SharedPreferencesUtil.sharedPreferences.edit().putBoolean(SettingsKeys.UI_ROUND, round).commit()
        }
        // 单独承载视图，以免 BaseActivity.onCreate 的主题/初始化影响窗口几何夹具。
        val window = Robolectric.buildActivity(Activity::class.java).setup().get().apply {
            setTheme(R.style.Theme_BiliClient)
        }
        val host = Robolectric.buildActivity(BaseActivity::class.java).get().apply {
            setTheme(R.style.Theme_BiliClient)
            val metrics = DisplayMetrics().also { this@Screen.window.windowManager.defaultDisplay.getRealMetrics(it) }
            screen_width = metrics.widthPixels
            screen_height = metrics.heightPixels
        }
        val root = FrameLayout(window)
        val bar = window.layoutInflater.inflate(R.layout.list_multi_select_bar, root, false) as ViewGroup
        val ids = intArrayOf(R.id.btnMultiSelect, R.id.btnSort, R.id.btnSearch, R.id.btnDrag, R.id.btnListenAll)
        val overflow: RoundBottomBar.Overflow

        init {
            assertEquals(round, RoundBottomBar.isRound(host))
            val bottom = RoundInsets.compute(host.screen_width, host.screen_height, 0, 0, 0, round).bottom
            root.setPadding(0, 0, 0, if (initiallyFlush) 0 else bottom)
            root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            bar.visibility = View.VISIBLE
            ids.forEach { bar.findViewById<TextView>(it).visibility = View.VISIBLE }
            window.setContentView(root)
            idle()
            var layouts = 0
            if (initiallyFlush) bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                check(++layouts < 20) { "零弦宽不应在一帧时间内反复请求布局" }
            }
            overflow = RoundBottomBar.Overflow.install(host, bar, ids, 2, includeSquare = true)!!
            overflow.refresh()
            idle()
        }

        fun idle() = shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS)
        fun budget() = bar.width - bar.paddingLeft - bar.paddingRight
        fun more() = (0 until bar.childCount).map(bar::getChildAt)
            .filterIsInstance<TextView>().single { it.text == "⋯" }
    }

    @Test
    @Config(qualifiers = "w240dp-h240dp-round-mdpi")
    fun hiddenRoundBarKeepsRestingBudgetWhileCacheContentsRefresh() {
        val s = Screen(true)
        try {
            val atRest = s.budget()
            val before = s.ids.map { s.bar.findViewById<View>(it).width }
            assertTrue(atRest > 0 && s.more().width > 0 && before.any { it > 0 })
            // 普通态下缓存后台重扫变更会更新溢出菜单，但不会为此强行展开已收起的栏。
            s.bar.translationY = s.bar.height.toFloat()
            s.bar.visibility = View.INVISIBLE
            s.overflow.refresh()
            assertEquals("隐藏位移不应写回静止态的宽度预算", atRest, s.budget())
            s.idle()
            s.bar.translationY = 0f
            s.bar.visibility = View.VISIBLE
            s.idle()
            assertEquals(before, s.ids.map { s.bar.findViewById<View>(it).width })
            assertTrue(s.more().isShown && s.more().width > 0)
        } finally {
            s.root.removeAllViews()
        }
    }

    @Test
    @Config(qualifiers = "w240dp-h240dp-round-mdpi")
    fun flushRoundEdgeWaitsUntilSafeSpaceReturns() {
        val s = Screen(true, initiallyFlush = true)
        try {
            assertEquals(0, s.budget())
            val safe = RoundInsets.compute(s.host.screen_width, s.host.screen_height, 0, 0, 0, true).bottom
            s.root.setPadding(0, 0, 0, safe)
            s.idle()
            assertTrue(s.budget() > 0 && s.more().width > 0)
            assertTrue(s.ids.any { s.bar.findViewById<View>(it).width > 0 })
        } finally {
            s.root.removeAllViews()
        }
    }

    @Test fun zeroBudgetWaitsForUsableWidthWithoutChurningLayout() {
        val s = Screen(false)
        try {
            val half = s.bar.width / 2
            s.bar.setPadding(half, 0, s.bar.width - half, 0)
            assertEquals(0, s.budget())
            var layouts = 0
            s.bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                assertTrue("零宽不能让布局无限刷新", ++layouts < 15)
            }
            s.overflow.refresh()
            s.idle()
            val settled = layouts
            s.idle()
            assertEquals(settled, layouts)
            // 有了正预算应自行补算，不能一直保留零宽时默认留下的两颗主按钮。
            s.bar.setPadding(half - 6, 0, s.bar.width - half - 6, 0)
            s.idle()
            assertEquals(12, s.budget())
            assertTrue(s.ids.all { s.bar.findViewById<View>(it).width == 0 })
            assertTrue(s.more().isShown && s.more().width > 0)
        } finally {
            s.root.removeAllViews()
        }
    }
}
