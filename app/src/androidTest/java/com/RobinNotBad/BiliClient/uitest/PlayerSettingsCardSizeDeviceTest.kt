package com.RobinNotBad.BiliClient.uitest

import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerUiActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerSettingsCardSizing
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.ui.widget.PlayerSettingsCardPanel
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** #758: 从实际播放器界面设置点默认组，检查紧凑窗口、大字号、列表继续可滚、关闭。 */
class PlayerSettingsCardSizeDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun await(scene: ActivityScenario<SettingPlayerUiActivity>, message: String,
                      check: (SettingPlayerUiActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            inst.waitForIdleSync()
            var ready = false
            scene.onActivity { ready = check(it) }
            if (ready) return
            SystemClock.sleep(40)
        }
        fail(message)
    }

    @Test fun groupCardKeepsMembersReachableAtNormalAndLargeFont() {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(PlayerUiLayout.KEY, SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE,
            SettingsKeys.TOPBAR_ISLAND, SettingsKeys.UI_IMMERSIVE_FULLSCREEN)
        val old = prefs.all
        try {
            for (scale in listOf(1f, 1.5f, 2f)) {
                assertTrue(prefs.edit().putString(PlayerUiLayout.KEY, PlayerUiLayout.encode(PlayerUiLayout.DEFAULT))
                    .putBoolean(SettingsKeys.UI_ROUND, false).putBoolean(SettingsKeys.TOPBAR_ISLAND, false)
                    .putBoolean(SettingsKeys.UI_IMMERSIVE_FULLSCREEN, false)
                    .putFloat(SettingsKeys.FONT_SIZE_SCALE, scale).commit())
                ActivityScenario.launch(SettingPlayerUiActivity::class.java).use { scene ->
                    var groupPosition = RecyclerView.NO_POSITION
                    await(scene, "未找到默认按钮组") { activity ->
                        val list = activity.findViewById<RecyclerView>(R.id.contentList) ?: return@await false
                        val adapter = list.adapter as? SettingsAdapter ?: return@await false
                        val label = activity.getString(R.string.setting_player_ui_group_count,
                            PlayerButtons.DEFAULT_RIGHT_GROUP.size)
                        groupPosition = adapter.list.indexOfFirst { it.name == label }
                        if (groupPosition < 0) return@await false
                        val manager = list.layoutManager as? LinearLayoutManager
                        if (manager != null) manager.scrollToPositionWithOffset(groupPosition, 0)
                        else list.scrollToPosition(groupPosition)
                        true
                    }
                    await(scene, "按钮组未滚入窗口") { activity ->
                        val list = activity.findViewById<RecyclerView>(R.id.contentList)
                        val holder = list.findViewHolderForAdapterPosition(groupPosition) ?: return@await false
                        holder.itemView.getGlobalVisibleRect(Rect()) && holder.itemView.performClick()
                    }
                    await(scene, "底部按钮组编辑卡未完成展开") { activity ->
                        val panel = activity.findViewById<View>(R.id.cardPanel)
                        val list = activity.findViewById<RecyclerView>(R.id.cardList)
                        panel.isShown && panel.height > 0 && panel.translationY == 0f &&
                            list.height > 0 && list.adapter != null
                    }
                    scene.onActivity { activity ->
                        val panel = activity.findViewById<View>(R.id.cardPanel)
                        val host = panel.parent as ViewGroup
                        val top = activity.findViewById<View>(R.id.top)
                        val list = activity.findViewById<RecyclerView>(R.id.cardList)
                        val panelBox = Rect()
                        val topBox = Rect()
                        assertTrue(panel.getGlobalVisibleRect(panelBox))
                        assertTrue(top.getGlobalVisibleRect(topBox))
                        assertTrue("卡片不可盖住顶栏", panelBox.top >= topBox.bottom)
                        val lp = panel.layoutParams as ViewGroup.MarginLayoutParams
                        val available = host.height - host.paddingTop - host.paddingBottom -
                            lp.topMargin - lp.bottomMargin
                        val cap = PlayerSettingsCardSizing.maxHeightPx(available,
                            activity.resources.displayMetrics.density, activity.resources.configuration.fontScale)
                        assertTrue("卡片必须遵守实际窗口限高", panel.height <= cap)
                        assertTrue("卡顶至少留有遮罩", panel.height < host.height)
                        val title = activity.findViewById<TextView>(R.id.cardTitle)
                        assertEquals(activity.getString(R.string.setting_player_ui_group_title), title.text.toString())
                        assertTrue("长组仍应可滚动", list.canScrollVertically(1))
                        // 第一行是提示，第二行才是第一个真正能点的成员。普通字号不应只显示提示。
                        if (scale == 1f) {
                            val firstMember = list.findViewHolderForAdapterPosition(1)
                            val rect = Rect()
                            assertNotNull("普通字号应露出至少首个成员", firstMember)
                            assertTrue(firstMember!!.itemView.getGlobalVisibleRect(rect) && rect.height() > 0)
                        }
                        list.scrollToPosition(list.adapter!!.itemCount - 1)
                    }
                    await(scene, "大组的最后一项必须能滚入卡片") { activity ->
                        val list = activity.findViewById<RecyclerView>(R.id.cardList)
                        val holder = list.findViewHolderForAdapterPosition(list.adapter!!.itemCount - 1)
                        holder != null && holder.itemView.getGlobalVisibleRect(Rect())
                    }
                    scene.onActivity { activity ->
                        val list = activity.findViewById<RecyclerView>(R.id.cardList)
                        val manager = list.layoutManager as? LinearLayoutManager
                        if (manager != null) manager.scrollToPositionWithOffset(1, 0)
                        else list.scrollToPosition(1)
                    }
                    await(scene, "首个成员设置必须可点击") { activity ->
                        val list = activity.findViewById<RecyclerView>(R.id.cardList)
                        val first = list.findViewHolderForAdapterPosition(1) ?: return@await false
                        first.itemView.getGlobalVisibleRect(Rect()) && first.itemView.performClick()
                    }
                    await(scene, "点击成员没有进入子设置") { activity ->
                        val title = activity.findViewById<TextView>(R.id.cardTitle)
                        title.text.toString().startsWith("← ")
                    }
                    scene.onActivity { activity ->
                        assertTrue(activity.findViewById<View>(R.id.cardClose).performClick())
                    }
                    await(scene, "关闭按钮失效") { activity ->
                        activity.findViewById<View>(R.id.cardPanel).visibility == View.GONE
                    }
                }
            }
        } finally {
            val editor = prefs.edit()
            keys.forEach { key ->
                when (val value = old[key]) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                    null -> editor.remove(key)
                    else -> error("测试设置类型不匹配")
                }
            }
            assertTrue(editor.commit())
        }
    }

    @Test fun shortPanelWrapsContentAndReactsToActualMeasurementConstraint() {
        inst.runOnMainSync {
            val context = inst.targetContext
            val panel = PlayerSettingsCardPanel(context)
            panel.orientation = LinearLayout.VERTICAL
            panel.addView(View(context), ViewGroup.LayoutParams(80, 30))
            val width = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
            panel.measure(width, View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.AT_MOST))
            assertEquals(30, panel.measuredHeight)
            panel.removeAllViews()
            panel.addView(View(context), ViewGroup.LayoutParams(80, 500))
            for (available in listOf(240, 176, 120)) {
                panel.measure(width, View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST))
                assertEquals(PlayerSettingsCardSizing.maxHeightPx(available,
                    context.resources.displayMetrics.density, context.resources.configuration.fontScale),
                    panel.measuredHeight)
            }
        }
    }
}
