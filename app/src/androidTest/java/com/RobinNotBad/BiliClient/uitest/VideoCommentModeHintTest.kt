package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.collection.LruCache
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.model.ContentType
import com.RobinNotBad.BiliClient.model.Stats
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import okhttp3.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** 从普通视频简介进入，离线返回主楼首页；不滑到评论页也必须看到提示。 */
class VideoCommentModeHintTest {
    @Test fun firstPageUpdatesVisibleIntroductionWithoutSecondLookup() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val oid = 99000781L
        val key = "${ContentType.Video.typeCode}_$oid"
        @Suppress("UNCHECKED_CAST")
        val cache = TerminalContext::class.java.getDeclaredField("contentLruCache").run {
            isAccessible = true
            get(TerminalContext.getInstance()) as LruCache<String, Any>
        }
        val oldVideo = cache.put(key, VideoInfo().apply {
            aid = oid; bvid = "BV1fixture781"; title = "离线评论状态"; description = ""; cover = ""
            stats = Stats(); timeDesc = ""; argueMsg = ""; duration = "00:01"
            cids.add(781); pagenames.add("测试"); pageDurations.add(1)
        })
        val client = NetWorkUtil::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val oldClient = client.get(null)
        val calls = AtomicInteger()
        val normal = """{"code":0,"data":{"control":{"web_selection":false},"cursor":{"is_end":true},"replies":[]}}"""
        val sample = AtomicReference(normal.replace("false", "true"))
        try {
            client.set(null, OkHttpClient.Builder().addInterceptor { chain ->
                val url = chain.request().url()
                val body = when (url.encodedPath()) {
                    "/x/v2/reply/wbi/main" -> {
                        assertEquals(oid.toString(), url.queryParameter("oid"))
                        calls.incrementAndGet()
                        sample.get()
                    }
                    "/x/v2/reply/count" -> """{"code":0,"data":{"count":0}}"""
                    "/x/web-interface/nav" -> """{"code":0,"data":{"wbi_img":{"img_url":"https://example.invalid/00000000000000000000000000000000.png","sub_url":"https://example.invalid/11111111111111111111111111111111.png"}}}"""
                    else -> """{"code":-404,"message":"离线夹具","data":null}"""
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK").body(ResponseBody.create(MediaType.parse("application/json"), body)).build()
            }.build())
            val input = Intent(inst.targetContext, VideoInfoActivity::class.java).putExtra("aid", oid)
            ActivityScenario.launch<VideoInfoActivity>(input).use { scene ->
                fun awaitHint(expected: Int?, completedCalls: Int) {
                    val end = SystemClock.uptimeMillis() + 8000
                    do {
                        var ready = false
                        scene.onActivity { activity ->
                            val hint = activity.findViewById<TextView>(R.id.comment_mode_hint)
                            if (hint != null && calls.get() == completedCalls) {
                                ready = if (expected == null) hint.visibility == View.GONE
                                    else hint.isShown && hint.text == activity.getString(expected)
                                assertEquals("尚未切到评论页", 0, activity.findViewById<ViewPager>(R.id.viewPager).currentItem)
                            }
                        }
                        if (ready) return
                        SystemClock.sleep(40)
                    } while (SystemClock.uptimeMillis() < end)
                    fail("简介提示未到达：期望=$expected，主楼请求次数=${calls.get()}")
                }
                awaitHint(R.string.text_reply_mode_curated, 1)
                sample.set("""{"code":12002,"data":null}""")
                scene.onActivity { it.replyFragment!!.refresh(oid) }
                awaitHint(R.string.text_reply_mode_closed, 2)
                sample.set("""{"code":12061,"data":null}""")
                scene.onActivity { it.replyFragment!!.refresh(oid) }
                awaitHint(R.string.text_reply_mode_up_closed, 3)
                sample.set(normal)
                scene.onActivity { it.replyFragment!!.refresh(oid) }
                awaitHint(null, 4)
            }
        } finally {
            client.set(null, oldClient)
            if (oldVideo == null) cache.remove(key) else cache.put(key, oldVideo)
        }
    }
}
