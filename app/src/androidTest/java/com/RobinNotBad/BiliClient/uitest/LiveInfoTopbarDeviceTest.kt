package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.live.LiveInfoActivity
import com.RobinNotBad.BiliClient.model.ContentType
import com.RobinNotBad.BiliClient.model.LiveInfo
import com.RobinNotBad.BiliClient.model.LiveRoom
import com.RobinNotBad.BiliClient.ui.widget.IslandPolicy
import com.RobinNotBad.BiliClient.ui.widget.TextClock
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.RoundGeometry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 反馈 #924：走真实直播详情 asyncInflate 入口，预填本地缓存避免访问真实直播间。 */
class LiveInfoTopbarDeviceTest {
    @Test fun roundLiveInfoShareMovesBelowClockAndTitleHasRoom() = checkTopbar(round = true, island = false)

    @Test fun squareLiveInfoRetainsShareBesideClock() = checkTopbar(round = false, island = false)

    @Test fun roundLiveInfoWithIslandKeepsPillMarginAndAlpha() {
        // IslandPolicy.FEATURE_ENABLED 当前为 false（26.11.15 起总闸关闭），TopbarIsland.attach 会直接早退；
        // 恢复总闸后此用例会自动验证 setRound() 后补调 TopbarIsland.attach 未丢失胶囊 topMargin 与 alpha。
        assumeTrue("IslandPolicy.FEATURE_ENABLED 当前为 false，跳过灵动岛开启用例", IslandPolicy.FEATURE_ENABLED)
        checkTopbar(round = true, island = true)
    }

    private fun checkTopbar(round: Boolean, island: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND_TOPBAR, SettingsKeys.TOPBAR_ISLAND)
        val old = keys.associateWith { prefs.all[it] }
        prefs.edit().putBoolean(keys[0], round).putBoolean(keys[1], island).commit()
        val roomId = Long.MAX_VALUE - 924
        val key = "${ContentType.Live.typeCode}_$roomId"
        val room = LiveRoom().apply {
            roomid = roomId
            title = "离线直播详情"
            tags = ""
            description = ""
            user_cover = ""
            liveTime = ""
        }
        val context = TerminalContext.getInstance()
        @Suppress("UNCHECKED_CAST")
        val cache = TerminalContext::class.java.getDeclaredField("contentLruCache").let {
            it.isAccessible = true
            it.get(context) as LruCache<String, Any>
        }
        val previous = cache.put(key, LiveInfo(null, room, null))
        try {
            val intent = Intent(instrumentation.targetContext, LiveInfoActivity::class.java)
                .putExtra("room_id", roomId)
            ActivityScenario.launch<LiveInfoActivity>(intent).use { scenario ->
                val deadline = SystemClock.uptimeMillis() + 4000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) {
                    instrumentation.waitForIdleSync()
                    scenario.onActivity { activity ->
                        val top = activity.findViewById<View>(R.id.top)
                        val title = activity.findViewById<TextView>(R.id.pageName)
                        val share = activity.findViewById<View>(R.id.btn_share)
                        val clock = top?.findViewById<View>(R.id.timeText)
                        ready = top != null && title != null && share != null && clock != null &&
                            top.isLaidOut && title.isLaidOut && share.isLaidOut && clock.isLaidOut &&
                            title.layout != null && !top.isLayoutRequested &&
                            !title.isLayoutRequested && !share.isLayoutRequested && !clock.isLayoutRequested
                    }
                    if (!ready) SystemClock.sleep(50)
                }
                assertTrue("直播页顶栏未完成布局", ready)
                if (island) {
                    // 等灵动岛状态切换的 160ms 淡入动画（0.2f -> 1f）落稳；若被 setRound() 覆写成 0.85f 则超时后走下方精确断言。
                    val animDeadline = SystemClock.uptimeMillis() + 500
                    var settled = false
                    while (!settled && SystemClock.uptimeMillis() < animDeadline) {
                        instrumentation.waitForIdleSync()
                        scenario.onActivity { activity ->
                            val clock = activity.findViewById<View>(R.id.top)?.findViewById<View>(R.id.timeText)
                            settled = clock != null && clock.alpha >= 0.99f
                        }
                        if (!settled) SystemClock.sleep(50)
                    }
                }
                scenario.onActivity { activity ->
                    val top = activity.findViewById<View>(R.id.top)
                    val title = activity.findViewById<TextView>(R.id.pageName)
                    val share = activity.findViewById<View>(R.id.btn_share)
                    val clock = top.findViewById<View>(R.id.timeText)
                    assertEquals(activity.getString(R.string.pagename_live_info), title.text.toString())
                    assertTrue("返回箭头及标题正文没有足够宽度：${title.width}",
                        title.width > title.compoundPaddingLeft + title.compoundPaddingRight)
                    assertTrue("分享入口不可点击", share.isShown && share.isClickable)
                    assertTrue("标题越出顶栏左边界：title.left=${title.left}", title.left >= 0)
                    assertTrue("标题压住分享", title.right <= share.left)
                    assertTrue("分享越出顶栏右边界：share.right=${share.right}, top.width=${top.width}",
                        share.right <= top.width)
                    if (round) {
                        assertTrue("圆屏分享仍挤在时钟左侧", share.top >= clock.bottom)
                        assertTrue("圆屏标题仍与时钟重叠", title.top >= clock.bottom)
                    } else {
                        assertTrue("方屏分享未保留时钟左侧位置", share.right <= clock.left)
                    }
                    if (island) {
                        assertTrue("灵动岛未接管时钟", (clock as TextClock).externallyManaged)
                        val pillWidth = IslandPolicy.pillWidthPx(ToolsUtil.dp2px(72f), activity.window_width)
                        val expectedTopMargin = RoundGeometry.distanceForWidthPx(
                            activity.window_width,
                            pillWidth.toFloat()
                        ).toInt()
                        val clockLp = clock.layoutParams as? RelativeLayout.LayoutParams
                        assertNotNull("灵动岛模式下时钟 LayoutParams 缺失", clockLp)
                        assertEquals("灵动岛胶囊 topMargin 被 setRound() 覆写回默认值",
                            expectedTopMargin, clockLp!!.topMargin)
                        assertEquals("灵动岛胶囊 alpha 被 setRound() 覆写或未恢复",
                            1f, clock.alpha, 0.01f)
                    }
                }
            }
        } finally {
            if (previous == null) cache.remove(key) else cache.put(key, previous)
            prefs.edit().apply {
                old.forEach { (k, value) -> if (value is Boolean) putBoolean(k, value) else remove(k) }
            }.commit()
        }
    }
}
