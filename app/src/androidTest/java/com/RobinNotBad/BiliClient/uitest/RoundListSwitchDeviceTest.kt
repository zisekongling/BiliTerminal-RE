package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.appcompat.widget.SwitchCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.activity.settings.GROUP_ROUND_ADAPT
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingsIndex
import com.RobinNotBad.BiliClient.activity.settings.TodoListActivity
import com.RobinNotBad.BiliClient.ui.appearance.RoundListEffect
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.ui.widget.RoundEdgeHost
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 真实布局设置入口、滚动列表几何与逐行效果，不请求任何视频接口。 */
class RoundListSwitchDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val prefs get() = SharedPreferencesUtil.getSharedPreferences()
    private val listKey = SettingsKeys.UI_ROUND_LIST_EFFECT
    private val roundKey = SettingsKeys.UI_ROUND

    private fun withPrefs(block: () -> Unit) {
        val keys = listOf(listKey, roundKey, SettingsKeys.POWER_SAVE_MODE,
            SettingsKeys.UI_ROUND_TOPBAR, SettingsKeys.UI_ROUND_REPLY, SettingsKeys.UI_ROUND_IMAGE,
            SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT,
            SettingsKeys.PADDING_H, SettingsKeys.PADDING_TOP, SettingsKeys.PADDING_BOTTOM)
        val old = keys.associateWith { prefs.all[it] }
        try {
            assertTrue(prefs.edit().putInt(SettingsKeys.PADDING_H, 0).putInt(SettingsKeys.PADDING_TOP, 0)
                .putInt(SettingsKeys.PADDING_BOTTOM, 0).commit())
            block()
        } finally {
            val edit = prefs.edit()
            old.forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    else -> edit.remove(key)
                }
            }
            edit.commit()
        }
    }

    @Test fun bothSettingsSearchToDistinctRowsAndSwitchOnlyTheirOwnValue() = withPrefs {
        val context = inst.targetContext
        assertTrue(prefs.edit().putBoolean(roundKey, false).putBoolean(listKey, false).commit())
        val entries = SettingsIndex.build()
        val listEntry = SettingsIndex.search(entries, "圆屏列表").single { it.highlightId == listKey }
        val roundEntry = SettingsIndex.search(entries, "圆屏适配").single { it.highlightId == roundKey }
        assertNotEquals(listEntry.targetId, roundEntry.targetId)
        assertTrue(SettingsIndex.search(entries, "边缘渐隐").any { it.highlightId == listKey })
        assertTrue(SettingsIndex.search(entries, "弹窗圆屏").any { it.highlightId == roundKey })
        assertEquals(1, entries.count { it.name == context.getString(R.string.setting_round_player_video_fit) })
        fun toggle(key: String, expectedTitle: Int) {
            val intent = Intent(context, SettingGroupActivity::class.java)
                .putExtra("group_type", GROUP_ROUND_ADAPT)
                .putExtra("highlight_id", key)
            ActivityScenario.launch<SettingGroupActivity>(intent).use { scene ->
                val deadline = SystemClock.uptimeMillis() + 10000
                var clicked = false
                while (!clicked && SystemClock.uptimeMillis() < deadline) {
                    inst.waitForIdleSync()
                    scene.onActivity { activity ->
                        val rv = activity.findViewById<RecyclerView>(R.id.recyclerView) ?: return@onActivity
                        for (i in 0 until rv.childCount) {
                            val switch = rv.getChildAt(i).findViewById<SwitchCompat>(R.id.setting_switch)
                            if (switch?.text?.toString() == activity.getString(expectedTitle)) {
                                assertTrue(switch.performClick())
                                clicked = true
                                break
                            }
                        }
                    }
                    if (!clicked) SystemClock.sleep(40)
                }
                assertTrue("设置搜索落点必须能点击对应开关：$key", clicked)
            }
        }
        toggle(listKey, R.string.setting_index_round_list)
        assertTrue(prefs.getBoolean(listKey, false))
        assertFalse(prefs.getBoolean(roundKey, false))
        toggle(roundKey, R.string.setting_round_general)
        assertTrue(prefs.getBoolean(listKey, false))
        assertTrue(prefs.getBoolean(roundKey, false))
        toggle(listKey, R.string.setting_index_round_list)
        assertFalse(prefs.getBoolean(listKey, true))
        assertTrue(prefs.getBoolean(roundKey, false))
        for ((key, label) in listOf(SettingsKeys.UI_ROUND_TOPBAR to R.string.setting_round_topbar,
            SettingsKeys.UI_ROUND_REPLY to R.string.setting_round_reply,
            SettingsKeys.UI_ROUND_IMAGE to R.string.setting_round_image)) {
            assertEquals(key, entries.single { it.name == context.getString(label) }.highlightId)
            assertTrue(prefs.edit().remove(key).commit())
            toggle(key, label)
            assertFalse(key, prefs.getBoolean(key, true))
            assertTrue(prefs.getBoolean(roundKey, false))
        }
        assertFalse(RoundScreenCompat.isTopbarRoundEnabled(context))
        assertFalse(RoundScreenCompat.isReplyRoundEnabled(context))
        assertFalse(RoundScreenCompat.isImageRoundEnabled(context))
    }

    @Test fun squareSettingsHomeListOnlyShapesCardsWithoutPromotingViewport() = withPrefs {
        assertTrue(prefs.edit().putBoolean(roundKey, false).putBoolean(listKey, true)
            .putBoolean(SettingsKeys.POWER_SAVE_MODE, true).commit())
        ActivityScenario.launch(SettingMainActivity::class.java).use { scene ->
            val deadline = SystemClock.uptimeMillis() + 10000
            var ready = false
            while (!ready && SystemClock.uptimeMillis() < deadline) {
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val cards = activity.findViewById<ViewGroup>(R.id.settings_container)
                    ready = cards != null && cards.childCount > 2
                }
            }
            assertTrue("真实设置主页已载入分类卡片", ready)
            scene.onActivity { activity ->
                val scroll = activity.findViewById<ScrollView>(R.id.scrollView)
                val top = activity.findViewById<View>(R.id.top)
                assertTrue(RoundChoiceListOverlay.owns(scroll))
                assertNotNull((scroll as RoundEdgeHost).roundEdges)
                val scrollLocation = IntArray(2)
                val topLocation = IntArray(2)
                scroll.getLocationInWindow(scrollLocation)
                top.getLocationInWindow(topLocation)
                assertTrue("方屏曲率不应将滚动区改成满圆", scrollLocation[1] >= topLocation[1] + top.height)
                scroll.scrollBy(0, scroll.height / 3)
            }
            inst.waitForIdleSync()
            scene.onActivity { activity ->
                val cards = activity.findViewById<ViewGroup>(R.id.settings_container)
                assertTrue((0 until cards.childCount).any { cards.getChildAt(it).scaleY < 0.99f })
            }
        }
    }

    /**
     * 反馈 #928：点赞走 `notifyItemChanged`，RecyclerView 默认 change 动画会另建一个
     * ViewHolder 交叉淡入，圆屏列表再把同位置两行一起写变换并算进行距，于是“抽搐 + 两条评论”。
     * 开启圆屏列表后参与列表必须关掉 change 动画；关闭时保持默认，不误伤别的页面。
     */
    @Test fun listEffectDisablesChangeAnimationsOnParticipatingLists() = withPrefs {
        for (list in listOf(false, true)) {
            assertTrue(prefs.edit().putBoolean(roundKey, false).putBoolean(listKey, list).commit())
            ActivityScenario.launch(TodoListActivity::class.java).use { scene ->
                val deadline = SystemClock.uptimeMillis() + 5000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) {
                    inst.waitForIdleSync()
                    scene.onActivity { ready = it.findViewById<View>(R.id.scrollView) != null }
                }
                assertTrue(ready)
                scene.onActivity { activity ->
                    activity.setContentView(R.layout.activity_simple_main_refresh)
                    val rv = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    rv.layoutManager = LinearLayoutManager(activity)
                    rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                        override fun getItemCount() = 60
                        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
                        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                            object : RecyclerView.ViewHolder(View(activity).apply {
                                layoutParams = RecyclerView.LayoutParams(-1,
                                    (32 * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1))
                            }) {}
                    }
                    activity.setRound()
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val rv = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    val animator = rv.itemAnimator as? SimpleItemAnimator
                    assertNotNull("列表应保留 ItemAnimator 以承载增删动画", animator)
                    assertEquals(
                        "change 动画只应随圆屏列表开启而关闭：list=$list",
                        !list,
                        animator!!.supportsChangeAnimations
                    )
                    assertTrue("测试列表应有子项", rv.childCount > 0)
                    val holder = rv.getChildViewHolder(rv.getChildAt(0))
                    assertEquals(
                        "单条刷新应复用原 holder（不产生幽灵行）：list=$list",
                        !list,
                        animator.canReuseUpdatedViewHolder(holder, emptyList())
                    )
                }
            }
        }
    }

    /** 评论适配器自身必须兜底关闭 change 动画，不依赖圆屏列表开关。 */
    @Test fun replyAdapterAlwaysDisablesChangeAnimations() = withPrefs {
        for (list in listOf(false, true)) {
            assertTrue(prefs.edit().putBoolean(roundKey, false).putBoolean(listKey, list).commit())
            ActivityScenario.launch(TodoListActivity::class.java).use { scene ->
                val deadline = SystemClock.uptimeMillis() + 5000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) {
                    inst.waitForIdleSync()
                    scene.onActivity { ready = it.findViewById<View>(R.id.scrollView) != null }
                }
                assertTrue(ready)
                scene.onActivity { activity ->
                    activity.setContentView(R.layout.activity_simple_main_refresh)
                    val rv = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    rv.layoutManager = LinearLayoutManager(activity)
                    rv.adapter = ReplyAdapter(
                        activity,
                        ArrayList<Reply>(),
                        1L,
                        0L,
                        0L,
                        ReplyApi.REPLY_TYPE_VIDEO,
                        2,
                        ReplyApi.REPLY_TYPE_VIDEO
                    )
                    activity.setRound()
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val rv = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    val animator = rv.itemAnimator as? SimpleItemAnimator
                    assertNotNull(animator)
                    assertFalse(
                        "ReplyAdapter 不应做 change 交叉淡入：list=$list",
                        animator!!.supportsChangeAnimations
                    )
                }
            }
        }
    }

    @Test fun realScrollLayoutSeparatesGeometryAndRowEffectEvenInPowerSave() = withPrefs {
        // 省电开关两种状态均走真实 Activity 的 install 入口。
        for (round in listOf(false, true)) for (list in listOf(false, true)) for (power in listOf(false, true)) {
            assertTrue(prefs.edit().putBoolean(roundKey, round)
                .putBoolean(listKey, list).putBoolean(SettingsKeys.POWER_SAVE_MODE, power).commit())
            ActivityScenario.launch(TodoListActivity::class.java).use { scene ->
                val deadline = SystemClock.uptimeMillis() + 5000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) {
                    inst.waitForIdleSync()
                    scene.onActivity { ready = it.findViewById<View>(R.id.scrollView) != null }
                }
                assertTrue(ready)
                scene.onActivity { activity ->
                    // 与推荐页共用的真实页面布局；注入离线列表数据。
                    activity.setContentView(R.layout.activity_simple_main_refresh)
                    val rv = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    rv.layoutManager = LinearLayoutManager(activity)
                    rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                        override fun getItemCount() = 60
                        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
                        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                            object : RecyclerView.ViewHolder(View(activity).apply {
                                layoutParams = RecyclerView.LayoutParams(-1,
                                    (32 * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1))
                            }) {}
                    }
                    activity.setRound()
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val rv = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    assertEquals("真实列表开关", list, RoundListEffect.isEnabled(activity))
                    val parent = rv.parent.parent as View
                    val top = activity.findViewById<View>(R.id.top)
                    assertEquals("圆屏结构与列表开关无关：$round/$list/$power", round, !rv.clipToPadding)
                    if (round && list) {
                        assertTrue("省电仍留出顶栏滚动空间", rv.paddingTop > top.height)
                    } else {
                        val xy = IntArray(2)
                        top.getLocationInWindow(xy)
                        val below = xy[1] + top.height
                        rv.getLocationInWindow(xy)
                        assertTrue("没有满圆渐隐时不能叠印顶栏", xy[1] >= below)
                    }
                    assertTrue(parent.height > 0)
                    rv.scrollBy(0, rv.height / 3)
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val rv = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    assertTrue("测试列表应有子项", rv.childCount > 0)
                    val transformed = (0 until rv.childCount).any {
                        val row = rv.getChildAt(it)
                        row.scaleY < 0.99f && row.alpha < 0.99f
                    }
                    assertEquals("曲率效果应只听列表开关：$round/$list/$power", list, transformed)
                    // 给滚动宿主铺不透明底色，区分真正的上下遮罩与条目自身的透明度。
                    rv.setBackgroundColor(Color.WHITE)
                    val bitmap = Bitmap.createBitmap(rv.width, rv.height, Bitmap.Config.ARGB_8888)
                    try {
                        rv.draw(Canvas(bitmap))
                        fun alpha(y: Int) = Color.alpha(bitmap.getPixel(rv.width / 2, y))
                        assertEquals(255, alpha(rv.height / 2))
                        assertEquals("上沿渐隐：$round/$list/$power", list, alpha(0) < 180)
                        assertEquals("下沿渐隐：$round/$list/$power", list, alpha(rv.height - 1) < 220)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }
}
