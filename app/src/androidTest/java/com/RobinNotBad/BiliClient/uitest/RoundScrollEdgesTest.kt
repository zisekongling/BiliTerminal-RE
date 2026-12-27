package com.RobinNotBad.BiliClient.uitest

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.PagerAdapter
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.ui.widget.SafeViewPager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 用真实布局和本地内容检查视口、遮罩与首末留白，不依赖视频接口。 */
class RoundScrollEdgesTest {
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
                    scroll.draw(canvas)
                    fun alpha(y: Int) = Color.alpha(bitmap.getPixel(scroll.width / 2, y))
                    assertTrue(alpha(0) < 10)
                    assertTrue(alpha(top.height / 2) in 10..180)
                    assertEquals(255, alpha(scroll.height / 2))
                    assertTrue(alpha(scroll.height - 1) in 115..160)
                    bitmap.recycle()
                }
            }
        } finally {
            val edit = prefs.edit()
            old.forEach { (key, value) -> if (value == null) edit.remove(key) else edit.putBoolean(key, value) }
            edit.commit()
        }
    }
}
