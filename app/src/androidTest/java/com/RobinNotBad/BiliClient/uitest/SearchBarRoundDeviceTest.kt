package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.search.SearchActivity
import com.RobinNotBad.BiliClient.activity.user.info.UserInfoActivity
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Actual search / author video pages: keep overlay actions and their text slot reachable. */
class SearchBarRoundDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    @Test fun searchAndUserVideoKeepActionsInsideScreen() = checkSearchBars(false)

    @Test fun spaceSearchWithGlassKeepsWallpaperClear() = checkSearchBars(true)

    private fun checkSearchBars(glass: Boolean) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val round = InstrumentationRegistry.getArguments().getString("watchShape") == "round"
        for (style in listOf(UiStyle.M3, UiStyle.STRICT)) {
            withFixture(round, style, glass) {
                ActivityScenario.launch(SearchActivity::class.java).use { scene ->
                    await(scene, R.id.searchbar)
                    // Only seed the post-search state; no real query or account is needed.
                    scene.onActivity { a ->
                        SearchActivity::class.java.getDeclaredField("hasSearched").apply { isAccessible = true }
                            .setBoolean(a, true)
                        SearchActivity::class.java.getDeclaredMethod("refreshSortBar").apply { isAccessible = true }
                            .invoke(a)
                    }
                    await(scene, R.id.searchSortButton)
                    scene.onActivity { a -> verify(a, R.id.searchSortButton, R.id.search, round) }
                }

                val input = Intent(inst.targetContext, UserInfoActivity::class.java).putExtra("mid", 123L)
                ActivityScenario.launch<UserInfoActivity>(input).use { scene ->
                    await(scene, R.id.viewPager)
                    // 两页预加载后有同名控件，必须从当前页的搜索栏开始查找。
                    for (page in listOf(1, 2, 1, 2)) {
                        val barId = if (page == 1) R.id.videoSearchAppBar else R.id.articleSearchAppBar
                        scene.onActivity { it.findViewById<ViewPager>(R.id.viewPager).setCurrentItem(page, false) }
                        await(scene, barId)
                        scene.onActivity { a ->
                            val bar = a.findViewById<View>(barId)
                            assertTrue(bar.getGlobalVisibleRect(Rect()))
                            if (glass) assertNull("玻璃搜索栏不应再叠加整行渐变", bar.background)
                            verify(a, R.id.sortButton, R.id.searchButton, round, bar)
                        }
                    }
                }
            }
        }
    }

    private fun <A : Activity> await(scene: ActivityScenario<A>, id: Int) {
        val deadline = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            scene.onActivity { a ->
                val view = a.findViewById<View>(id)
                ready = view != null && view.isShown && view.isLaidOut && !view.isLayoutRequested
            }
            if (ready) {
                inst.waitForIdleSync()
                return
            }
            SystemClock.sleep(40)
        }
        fail("Search fixture not ready: $id")
    }

    private fun verify(a: BaseActivity, sortId: Int, searchId: Int, round: Boolean, root: View = a.window.decorView) {
        val field = root.findViewById<EditText>(R.id.keywordInput)
        val sort = root.findViewById<View>(sortId)
        val search = root.findViewById<View>(searchId)
        fun bounds(v: View): Rect {
            val pos = IntArray(2)
            v.getLocationOnScreen(pos)
            return Rect(pos[0], pos[1], pos[0] + v.width, pos[1] + v.height)
        }
        val s = bounds(sort)
        val f = bounds(field)
        assertTrue("Sort action must be clickable", sort.isShown && sort.isClickable)
        assertTrue("Input text overlaps sort: $f / $s", f.left + field.compoundPaddingLeft >= s.right)
        assertTrue("Sort and search actions overlap", s.right <= bounds(search).left)
        if (!round) return
        val rx = a.screen_width / 2.0
        val ry = a.screen_height / 2.0
        for (v in listOf(sort, search)) {
            val b = bounds(v)
            for (x in listOf(b.left, b.right)) for (y in listOf(b.top, b.bottom)) {
                val dx = (x - rx) / rx
                val dy = (y - ry) / ry
                assertTrue("Search action at $b clipped by display", dx * dx + dy * dy <= 1.01)
            }
        }
    }

    private fun withFixture(round: Boolean, style: String, glass: Boolean, test: () -> Unit) {
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val flags = mapOf(
            SettingsKeys.UI_ROUND to round,
            SettingsKeys.UI_ROUND_TOPBAR to round,
            SettingsKeys.UI_ROUND_LIST_EFFECT to glass,
            SettingsKeys.UI_LIQUID_GLASS to glass,
            SettingsKeys.TOPBAR_ISLAND to false,
            SettingsKeys.SEARCH_SUGGESTIONS_ENABLE to false,
            SharedPreferencesUtil.SEARCH_DEFAULT_CONTENT_ENABLE to false,
            SharedPreferencesUtil.SEARCH_CATEGORY_BANGUMI_SHOW to false,
            SharedPreferencesUtil.SEARCH_CATEGORY_ARTICLE_SHOW to false,
            SharedPreferencesUtil.SEARCH_CATEGORY_USER_SHOW to false,
            SharedPreferencesUtil.SEARCH_CATEGORY_LIVE_SHOW to false,
            "show_search_header_segments" to false,
            "show_user_detail_header_segments" to false
        )
        val old = prefs.all
        val transport = NetWorkUtil::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val oldHttp = transport.get(null)
        try {
            transport.set(null, OkHttpClient.Builder().addInterceptor { chain ->
                val body = if (chain.request().url().encodedPath() == "/x/web-interface/nav") {
                    """{"code":0,"data":{"wbi_img":{"img_url":"https://example.invalid/00000000000000000000000000000000.png","sub_url":"https://example.invalid/11111111111111111111111111111111.png"}}}"""
                } else """{"code":-404,"message":"offline fixture"}"""
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK").body(ResponseBody.create(MediaType.parse("application/json"), body)).build()
            }.build())
            assertTrue(prefs.edit().apply {
                flags.forEach { (key, value) -> putBoolean(key, value) }
                putString(UiStyle.KEY, style)
            }.commit())
            test()
        } finally {
            inst.waitForIdleSync()
            transport.set(null, oldHttp)
            assertTrue(prefs.edit().apply {
                flags.keys.forEach { key ->
                    val value = old[key] as? Boolean
                    if (value == null) remove(key) else putBoolean(key, value)
                }
                val oldStyle = old[UiStyle.KEY] as? String
                if (oldStyle == null) remove(UiStyle.KEY) else putString(UiStyle.KEY, oldStyle)
            }.commit())
        }
    }
}
