package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.collection.LruCache
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.reply.ReplyFragment
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter
import com.RobinNotBad.BiliClient.event.ReplyEvent
import com.RobinNotBad.BiliClient.model.ContentType
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.Stats
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.util.DisguiseGesture
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import okhttp3.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** 从实际视频详情页进入已有评论列表，验证点击而非调用回顶函数；全程离线。 */
class ReplyReturnTopDeviceTest {

    @Test fun squareAndDisguiseKeepIndependentTopAction() = verify(false)
    @Test fun roundKeepsSeparateTopAction() = verify(true)

    private fun verify(round: Boolean) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val oid = 99000957L
        val key = "${ContentType.Video.typeCode}_$oid"
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND_TOPBAR, SettingsKeys.DISGUISE_ENABLED)
        val saved = prefs.all.filterKeys { it in keys }

        @Suppress("UNCHECKED_CAST")
        val cache = TerminalContext::class.java.getDeclaredField("contentLruCache").run {
            isAccessible = true
            get(TerminalContext.getInstance()) as LruCache<String, Any>
        }
        val oldVideo = cache.put(key, VideoInfo().apply {
            aid = oid; bvid = "BV1fixture957"; title = "离线回顶"; description = ""; cover = ""
            stats = Stats(); timeDesc = ""; argueMsg = ""; duration = "00:01"
            cids.add(957); pagenames.add("测试"); pageDurations.add(1)
        })
        val client = NetWorkUtil::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val oldClient = client.get(null)
        val calls = AtomicInteger()
        try {
            assertTrue(prefs.edit().putBoolean(SettingsKeys.UI_ROUND_TOPBAR, round)
                .putBoolean(SettingsKeys.DISGUISE_ENABLED, true).commit())
            client.set(null, OkHttpClient.Builder().addInterceptor { chain ->
                val body = when (chain.request().url().encodedPath()) {
                    "/x/v2/reply/wbi/main" -> {
                        calls.incrementAndGet()
                        """{"code":0,"data":{"control":{"web_selection":false},"cursor":{"is_end":true},"replies":[]}}"""
                    }
                    "/x/v2/reply/count" -> """{"code":0,"data":{"count":0}}"""
                    "/x/web-interface/nav" -> """{"code":0,"data":{"wbi_img":{"img_url":"https://example.invalid/00000000000000000000000000000000.png","sub_url":"https://example.invalid/11111111111111111111111111111111.png"}}}"""
                    else -> """{"code":-404,"message":"离线夹具","data":null}"""
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK").body(ResponseBody.create(MediaType.parse("application/json"), body)).build()
            }.build())
            ActivityScenario.launch<VideoInfoActivity>(
                Intent(inst.targetContext, VideoInfoActivity::class.java).putExtra("aid", oid)
            ).use { scene ->
                fun await(label: String, ready: (VideoInfoActivity) -> Boolean) {
                    val end = SystemClock.uptimeMillis() + 8000
                    do {
                        var result = false
                        scene.onActivity { result = ready(it) }
                        if (result) return
                        SystemClock.sleep(40)
                    } while (SystemClock.uptimeMillis() < end)
                    fail(label)
                }
                fun pager(a: VideoInfoActivity) = a.findViewById<ViewPager>(R.id.viewPager)
                fun currentReply(a: VideoInfoActivity): ReplyFragment? =
                    (pager(a).adapter as? ViewPagerFragmentAdapter)?.getFragment(1) as? ReplyFragment
                await("评论初始化未完成") { a ->
                    currentReply(a)?.let { it.replyAdapter != null && !it.isRefreshing() } == true
                }
                scene.onActivity { a ->
                    assertEquals(View.GONE, a.findViewById<View>(R.id.topbarAction).visibility)
                    pager(a).setCurrentItem(1, false)
                    val f = requireNotNull(currentReply(a))
                    repeat(30) { n ->
                        val reply = Reply().apply {
                            rpid = n + 900L
                            this.oid = oid
                            message = "离线测试评论 $n"
                            pubTime = ""
                            voteId = -1
                            sender = UserInfo().apply { mid = 123; name = "测试用户"; avatar = "" }
                        }
                        f.notifyReplyInserted(ReplyEvent(1, reply, oid))
                    }
                }
                await("回顶按钮或列表未完成布局") { a ->
                    val button = a.findViewById<View>(R.id.btn_reply_return_top)
                    val f = currentReply(a) ?: return@await false
                    button?.isShown == true && button.width > 0 &&
                        !f.recyclerView.isLayoutRequested && f.recyclerView.adapter?.itemCount == 31
                }
                lateinit var list: RecyclerView
                scene.onActivity { a ->
                    list = requireNotNull(currentReply(a)).recyclerView
                    assertTrue(DisguiseGesture.isInstalled(a.findViewById(R.id.top)))
                    val slot = a.findViewById<View>(R.id.topbarAction)
                    val title = a.findViewById<View>(R.id.pageName)
                    val clock = a.findViewById<View>(R.id.timeText)
                    if (round) assertTrue(slot.top >= title.bottom)
                    else assertTrue(title.right <= slot.left && slot.right <= clock.left)
                    (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(20, 0)
                }
                await("列表未滚到中部") { !list.isLayoutRequested && list.canScrollVertically(-1) }
                val before = calls.get()
                val count = list.adapter!!.itemCount
                fun tap(a: VideoInfoActivity) {
                    val button = a.findViewById<View>(R.id.btn_reply_return_top)
                    val loc = IntArray(2).also(button::getLocationInWindow)
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(now, now, action,
                            loc[0] + button.width / 2f, loc[1] + button.height / 2f, 0)
                        try { assertTrue(a.dispatchTouchEvent(event)) } finally { event.recycle() }
                    }
                }
                scene.onActivity(::tap)
                await("点击后没有回到顶部") {
                    !list.isLayoutRequested && !list.canScrollVertically(-1) &&
                        (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition() == 0
                }
                scene.onActivity { a ->
                    assertFalse(a.isFinishing)
                    assertEquals(count, list.adapter!!.itemCount)
                    assertEquals(before, calls.get())
                    tap(a) // 已在顶部时仍不能触发刷新或退出页面。
                    assertFalse(a.isFinishing)
                    assertEquals(before, calls.get())
                    pager(a).setCurrentItem(0, false)
                    assertEquals(View.GONE, a.findViewById<View>(R.id.topbarAction).visibility)
                }
            }
        } finally {
            client.set(null, oldClient)
            if (oldVideo == null) cache.remove(key) else cache.put(key, oldVideo)
            val editor = prefs.edit()
            keys.forEach { keyName ->
                val value = saved[keyName]
                if (value is Boolean) editor.putBoolean(keyName, value) else editor.remove(keyName)
            }
            assertTrue(editor.commit())
        }
    }
}
