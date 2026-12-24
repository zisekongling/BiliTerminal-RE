package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.collection.LruCache
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.article.OpusInfoActivity
import com.RobinNotBad.BiliClient.model.ContentType
import com.RobinNotBad.BiliClient.model.Opus
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.*
import org.junit.Test

/** 合成已缓存的详情，所有其他 HTTP 请求均在进程内回答。既断言真实文案，也断言实际布局。 */
class OpusHeaderTest {
    @Test fun roundDynamicKeepsReadablePageNameBesideShare() =
        checkHeader(true, Opus.TYPE_DYNAMIC, "正文标题不应挤占圆屏顶栏")
    @Test fun squareDynamicWithoutTitleStillHasPageName() =
        checkHeader(false, Opus.TYPE_DYNAMIC, "")
    @Test fun squareArticleStillUsesItsTitle() =
        checkHeader(false, Opus.TYPE_ARTICLE, "<b>专栏标题</b>")
    @Test fun untitledArticleKeepsArticleFallback() =
        checkHeader(true, Opus.TYPE_ARTICLE, "")

    private fun checkHeader(round: Boolean, type: Int, contentTitle: String) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val old = prefs.all
        val id = if (type == Opus.TYPE_DYNAMIC) 966000000766L else 96600766L
        val key = "${ContentType.Opus.typeCode}_$id"
        @Suppress("UNCHECKED_CAST")
        val cache = TerminalContext::class.java.getDeclaredField("contentLruCache").run {
            isAccessible = true
            get(TerminalContext.getInstance()) as LruCache<String, Any>
        }
        val http = NetWorkUtil::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val oldHttp = http.get(null)
        val oldValue = cache.put(key, Opus().apply {
            this.type = type; this.id = id; title = contentTitle; paragraphs = emptyArray()
            pubTime = ""; commentId = id
        })
        try {
            http.set(null, OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK").body(ResponseBody.create(MediaType.parse("application/json"),
                        """{"code":0,"data":{"replies":[],"cursor":{"is_end":true}}}""")).build()
            }.build())
            check(prefs.edit().putBoolean(SettingsKeys.UI_ROUND, round)
                .putBoolean(SettingsKeys.TOPBAR_ISLAND, false).commit())
            val input = Intent(inst.targetContext, OpusInfoActivity::class.java).putExtra("id", id)
            if (round && type == Opus.TYPE_DYNAMIC) input.putExtra("position", 0)
            ActivityScenario.launch<OpusInfoActivity>(input).use { scene ->
                inst.waitForIdleSync()
                scene.onActivity { a ->
                    val page = a.findViewById<TextView>(R.id.pageName)
                    val share = a.findViewById<View>(R.id.btn_share)
                    val clock = a.findViewById<View>(R.id.timeText)
                    val expected = when {
                        type == Opus.TYPE_DYNAMIC -> a.getString(R.string.uitext_dynamicinfoactivity_001)
                        contentTitle.isBlank() -> a.getString(R.string.uitext_opusinfoactivity_001)
                        else -> "专栏标题"
                    }
                    assertEquals(expected, page.text.toString())
                    assertTrue("顶栏不能退化为只有返回箭头", page.layout.getEllipsisCount(0) == 0)
                    assertTrue("标题与分享不能相撞", page.right <= share.left)
                    assertTrue("分享可见可点击", share.isShown && share.isClickable)
                    if (round) assertTrue("圆屏分享不能挤到时钟左边", share.top >= clock.bottom)
                    else assertTrue("方屏仍在时钟左侧", share.right <= clock.left)
                }
            }
        } finally {
            http.set(null, oldHttp)
            if (oldValue == null) cache.remove(key) else cache.put(key, oldValue)
            val edit = prefs.edit()
            for (name in listOf(SettingsKeys.UI_ROUND, SettingsKeys.TOPBAR_ISLAND)) {
                val value = old[name] as? Boolean
                if (value == null) edit.remove(name) else edit.putBoolean(name, value)
            }
            edit.commit()
        }
    }
}
