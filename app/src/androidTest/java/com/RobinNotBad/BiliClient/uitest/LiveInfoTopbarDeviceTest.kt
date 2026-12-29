package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.live.LiveInfoActivity
import com.RobinNotBad.BiliClient.model.ContentType
import com.RobinNotBad.BiliClient.model.LiveInfo
import com.RobinNotBad.BiliClient.model.LiveRoom
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import org.junit.Assert.*
import org.junit.Test

/** 反馈 #924：走真实直播详情 asyncInflate 入口，预填本地缓存避免访问真实直播间。 */
class LiveInfoTopbarDeviceTest {
    @Test fun roundLiveInfoShareMovesBelowClockAndTitleHasRoom() = checkTopbar(true)

    @Test fun squareLiveInfoRetainsShareBesideClock() = checkTopbar(false)

    private fun checkTopbar(round: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND_TOPBAR, SettingsKeys.TOPBAR_ISLAND)
        val old = keys.associateWith { prefs.all[it] }
        prefs.edit().putBoolean(keys[0], round).putBoolean(keys[1], false).commit()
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
                        val title = activity.findViewById<TextView>(R.id.pageName)
                        val share = activity.findViewById<View>(R.id.btn_share)
                        ready = title != null && share != null && title.isLaidOut && share.isLaidOut &&
                            title.layout != null && !title.isLayoutRequested && !share.isLayoutRequested
                    }
                    if (!ready) SystemClock.sleep(50)
                }
                assertTrue("直播页顶栏未完成布局", ready)
                scenario.onActivity { activity ->
                    val title = activity.findViewById<TextView>(R.id.pageName)
                    val share = activity.findViewById<View>(R.id.btn_share)
                    val clock = activity.findViewById<View>(R.id.timeText)
                    assertEquals(activity.getString(R.string.pagename_live_info), title.text.toString())
                    assertTrue("返回箭头及标题正文没有足够宽度：${title.width}",
                        title.width > title.compoundPaddingLeft + title.compoundPaddingRight)
                    assertTrue("分享入口不可点击", share.isShown && share.isClickable)
                    assertTrue("标题压住分享", title.right <= share.left)
                    if (round) {
                        assertTrue("圆屏分享仍挤在时钟左侧", share.top >= clock.bottom)
                        assertTrue("圆屏标题仍与时钟重叠", title.top >= clock.bottom)
                    } else {
                        assertTrue("方屏分享未保留时钟左侧位置", share.right <= clock.left)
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
