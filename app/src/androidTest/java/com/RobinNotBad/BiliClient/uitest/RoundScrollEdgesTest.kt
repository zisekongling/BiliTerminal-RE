package com.RobinNotBad.BiliClient.uitest

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.PagerAdapter
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.settings.TodoListActivity
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.ui.widget.SafeViewPager
import com.RobinNotBad.BiliClient.ui.widget.RotaryEncoderSupport
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 用真实布局和本地内容检查视口、遮罩与首末留白，不依赖视频接口。 */
class RoundScrollEdgesTest {
    /** 在 API 19 上实际绘制，防止误用 API 21 新增的 saveLayer 重载。 */
    @Test fun maskDrawsOnLegacyCanvas() {
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val before = canvas.saveCount
            val mask = RoundChoiceListOverlay.EdgeMask()
            mask.update(100, 30, 20)
            mask.draw(canvas, 100, 0) { canvas.drawColor(Color.WHITE) }
            assertEquals(before, canvas.saveCount)
            assertTrue(Color.alpha(bitmap.getPixel(50, 0)) < 10)
            assertEquals(255, Color.alpha(bitmap.getPixel(50, 50)))
            assertTrue(Color.alpha(bitmap.getPixel(50, 99)) in 110..160)
        } finally {
            bitmap.recycle()
        }
    }

    private fun checkBounds(top: View, view: ViewGroup) {
        val xy = IntArray(2)
        top.getLocationInWindow(xy)
        val y = xy[1]
        view.getLocationInWindow(xy)
        assertEquals("滚动区应与顶栏顶边齐平", y, xy[1])
        assertFalse(view.clipToPadding)
        assertTrue(view.paddingTop > top.height)
        assertTrue(view.paddingBottom >= view.height / 5)
    }

    @Test fun menuAndDetailPagesExtendBehindClock() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND, SettingsKeys.POWER_SAVE_MODE)
        val old = keys.associateWith { prefs.all[it] as? Boolean }
        try {
            assertTrue(prefs.edit().putBoolean(keys[0], true).putBoolean(keys[1], false).commit())
            ActivityScenario.launch(MenuActivity::class.java).use { scene ->
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    checkBounds(activity.findViewById(R.id.top), activity.findViewById(R.id.menu_scroll))
                    activity.setContentView(R.layout.activity_simple_viewpager)
                    val pager = activity.findViewById<SafeViewPager>(R.id.viewPager)
                    pager.roundScrollingPages = true
                    pager.adapter = object : PagerAdapter() {
                        override fun getCount() = 2
                        override fun isViewFromObject(view: View, item: Any) = view === item
                        override fun instantiateItem(container: ViewGroup, position: Int): Any {
                            val layout = if (position == 0) R.layout.fragment_video_info else R.layout.fragment_simple_refresh
                            val page = activity.layoutInflater.inflate(layout, container, false)
                            if (position == 1) {
                                val list = page.findViewById<RecyclerView>(R.id.recyclerView)
                                list.layoutManager = LinearLayoutManager(activity)
                                list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                                    override fun getItemCount() = 4
                                    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
                                    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                                        val row = View(activity)
                                        row.setBackgroundColor(Color.WHITE)
                                        row.layoutParams = RecyclerView.LayoutParams(-1, activity.resources.displayMetrics.heightPixels * 2)
                                        return object : RecyclerView.ViewHolder(row) {}
                                    }
                                }
                            } else {
                                val content = page.findViewById<ViewGroup>(R.id.video_actions)
                                content.setBackgroundColor(Color.WHITE)
                                content.minimumHeight = activity.resources.displayMetrics.heightPixels * 3
                            }
                            container.addView(page)
                            return page
                        }
                        override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
                            container.removeView(item as View)
                        }
                    }
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val top = activity.findViewById<View>(R.id.top)
                    val scroll = activity.findViewById<ViewGroup>(R.id.scrollView)
                    checkBounds(top, scroll)
                    val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    checkBounds(top, list)
                    // 翻页尚未完全停止时，旧简介仍露出一条边，表冠应只交给评论页。
                    val pager = activity.findViewById<SafeViewPager>(R.id.viewPager)
                    pager.scrollTo(pager.width * 3 / 4, 0)
                    assertTrue(RotaryEncoderSupport.isOffscreenPageWidget(scroll))
                    assertFalse(RotaryEncoderSupport.isOffscreenPageWidget(list))
                    pager.scrollTo(0, 0)
                    assertFalse(RotaryEncoderSupport.isOffscreenPageWidget(scroll))
                    list.scrollBy(0, list.height / 2)
                    assertTrue("长评论应延伸至标题背后", list.getChildAt(0).top < 0)
                    assertTrue("顶栏必须位于翻页器上层", (top.parent as ViewGroup).let {
                        it.indexOfChild(top) > it.indexOfChild(activity.findViewById(R.id.viewPager))
                    })
                    scroll.scrollTo(0, scroll.height)
                    assertTrue(scroll.scrollY > top.height)
                    val bitmap = Bitmap.createBitmap(scroll.width, scroll.height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.translate(0f, -scroll.scrollY.toFloat())
                    // 宿主有背景时也应整层透明渐隐，不能在条目下留下实色或玻璃块。
                    scroll.setBackgroundColor(Color.BLUE)
                    scroll.draw(canvas)
                    fun alpha(y: Int) = Color.alpha(bitmap.getPixel(scroll.width / 2, y))
                    assertTrue(alpha(0) < 10)
                    assertTrue(alpha(top.height / 2) in 10..180)
                    assertEquals(255, alpha(scroll.height / 2))
                    assertTrue(alpha(scroll.height - 1) < 16)
                    bitmap.recycle()
                    // 让正文里的同名 timeText 明显低于时钟，再模拟多次离开和返回。
                    val date = scroll.findViewById<View>(R.id.timeText)
                    assertNotSame(top.findViewById<View>(R.id.timeText), date)
                    date.layout(date.left, scroll.height, date.right, scroll.height + 40)
                    activity.setRound()
                }
                inst.waitForIdleSync()
                repeat(2) {
                    // 第二次 launch 会带 CLEAR_TASK 销毁被测页。直接让原实例经历停止和恢复。
                    scene.moveToState(Lifecycle.State.CREATED)
                    scene.moveToState(Lifecycle.State.RESUMED)
                    inst.waitForIdleSync()
                    scene.onActivity { activity ->
                        val top = activity.findViewById<View>(R.id.top)
                        val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
                        assertTrue("顶栏点击区域不得覆盖正文", top.bottom in 1..(list.height * 2 / 5))
                        assertTrue("标题下方应保留可滚动区域", list.paddingTop < list.height / 2)
                        checkBounds(top, list)
                    }
                }
            }
        } finally {
            val edit = prefs.edit()
            old.forEach { (key, value) -> if (value == null) edit.remove(key) else edit.putBoolean(key, value) }
            edit.commit()
        }
    }

    /** 不发起账号或收藏夹请求，用页面原布局检查搜索栏、页签与固定底栏的相对位置。 */
    @Test fun userTabsAndFavoriteToolbarDoNotCoverContent() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND, SettingsKeys.POWER_SAVE_MODE)
        val old = keys.associateWith { prefs.all[it] as? Boolean }
        try {
            assertTrue(prefs.edit().putBoolean(keys[0], true).putBoolean(keys[1], false).commit())
            ActivityScenario.launch(MenuActivity::class.java).use { scene ->
                scene.onActivity { activity ->
                    activity.setContentView(R.layout.activity_user_detail_pager)
                    activity.setRound()
                    val pager = activity.findViewById<SafeViewPager>(R.id.viewPager)
                    pager.roundScrollingPages = true
                    pager.adapter = object : PagerAdapter() {
                        override fun getCount() = 2
                        override fun isViewFromObject(view: View, item: Any) = view === item
                        override fun instantiateItem(container: ViewGroup, position: Int): Any {
                            val layout = if (position == 0) R.layout.fragment_simple_refresh else R.layout.fragment_user_video
                            val page = activity.layoutInflater.inflate(layout, container, false)
                            page.findViewById<RecyclerView>(R.id.recyclerView).layoutManager = LinearLayoutManager(activity)
                            container.addView(page)
                            return page
                        }
                        override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
                            container.removeView(item as View)
                        }
                    }
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val top = activity.findViewById<View>(R.id.top)
                    val pager = activity.findViewById<SafeViewPager>(R.id.viewPager)
                    assertEquals(0, pager.top)
                    val search = activity.findViewById<View>(R.id.videoSearchAppBar)
                    assertTrue("搜索栏须避让顶栏", search.top >= top.bottom)
                    val strip = activity.findViewById<View>(R.id.headerPageSegments)
                    strip.minimumHeight = 40
                    strip.visibility = View.VISIBLE
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val strip = activity.findViewById<View>(R.id.headerPageSegments)
                    assertEquals(strip.bottom, activity.findViewById<View>(R.id.viewPager).top)
                    assertEquals(0, activity.findViewById<View>(R.id.videoSearchAppBar).top)
                    activity.setContentView(R.layout.activity_simple_refresh)
                    activity.findViewById<TextView>(R.id.pageName).text = "收藏夹".repeat(15)
                    activity.findViewById<View>(R.id.btn_share).visibility = View.VISIBLE
                    activity.findViewById<RecyclerView>(R.id.recyclerView).layoutManager = LinearLayoutManager(activity)
                    val footer = activity.findViewById<ViewStub>(R.id.multiEntryBarStub).inflate()
                    footer.visibility = View.VISIBLE
                    RoundBottomBar.inset(activity, footer)
                    activity.setRound()
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val title = activity.findViewById<View>(R.id.pageName)
                    val share = activity.findViewById<View>(R.id.btn_share)
                    val clock = activity.findViewById<View>(R.id.timeText)
                    assertTrue(title.width > 0 && share.width > 0)
                    assertTrue("标题不能占用分享按钮的宽度", title.right < share.left)
                    assertTrue("标题行不能与时钟重叠", minOf(title.top, share.top) >= clock.bottom)
                    val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    assertFalse(list.clipToPadding)
                    assertTrue("末项要能完整滚出固定底栏", list.paddingBottom >= list.height / 10)
                }
            }
        } finally {
            val edit = prefs.edit()
            old.forEach { (key, value) -> if (value == null) edit.remove(key) else edit.putBoolean(key, value) }
            edit.commit()
        }
    }

    @Test fun recommendationFillsWindowWithCustomInsets() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND, SettingsKeys.POWER_SAVE_MODE, SettingsKeys.PADDING_TOP, SettingsKeys.PADDING_BOTTOM)
        val old = keys.associateWith { prefs.all[it] }
        try {
            assertTrue(prefs.edit().putBoolean(keys[0], true).putBoolean(keys[1], false)
                .putInt(keys[2], 3).putInt(keys[3], 4).commit())
            ActivityScenario.launch(TodoListActivity::class.java).use { scene ->
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                var ready = false
                while (!ready && android.os.SystemClock.uptimeMillis() < deadline) {
                    inst.waitForIdleSync()
                    scene.onActivity { ready = it.findViewById<View>(R.id.scrollView) != null }
                }
                assertTrue(ready)
                scene.onActivity { activity ->
                    activity.setContentView(R.layout.activity_simple_main_refresh)
                    activity.findViewById<RecyclerView>(R.id.recyclerView).layoutManager = LinearLayoutManager(activity)
                    activity.setRound()
                }
                inst.waitForIdleSync()
                scene.onActivity { activity ->
                    val content = activity.findViewById<View>(android.R.id.content)
                    val top = activity.findViewById<View>(R.id.top)
                    val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
                    val xy = IntArray(2)
                    content.getLocationInWindow(xy)
                    val start = xy[1]
                    list.getLocationInWindow(xy)
                    assertEquals("上沿", start, xy[1])
                    assertEquals("下沿", start + content.height, xy[1] + list.height)
                    assertTrue("用户设置仍应下移时钟", top.top > 0)
                    assertTrue(list.paddingTop > top.bottom)
                }
            }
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
}
