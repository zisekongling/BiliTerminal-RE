package com.RobinNotBad.BiliClient.activity.video.local

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

/** 缓存页原底栏 XML，真实 RecyclerView 的 SETTLING → IDLE 回调与父容器坐标点击。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27, 28, 34], application = Application::class, qualifiers = "w240dp-h240dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class LocalCacheSelectionBarMotionTest {
    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    private class Screen {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get().apply {
            setTheme(R.style.Theme_BiliClient)
        }
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val list = RecyclerView(activity)
        val bar = activity.layoutInflater.inflate(R.layout.list_multi_select_bar, root, false) as ViewGroup
        val button = bar.findViewById<TextView>(R.id.btnMultiSelect)
        val motion = LocalCacheSelectionBarMotion(bar, list)
        var clicks = 0
        var idleEvents = 0

        init {
            val swipe = SwipeRefreshLayout(activity)
            swipe.addView(list)
            root.addView(swipe, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(bar)
            bar.visibility = View.VISIBLE
            button.setOnClickListener { clicks++ }
            list.layoutManager = LinearLayoutManager(activity)
            list.adapter = object : RecyclerView.Adapter<Holder>() {
                override fun getItemCount() = 90
                override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(TextView(activity).apply {
                    layoutParams = RecyclerView.LayoutParams(-1, 32)
                })
                override fun onBindViewHolder(holder: Holder, position: Int) {
                    (holder.itemView as TextView).text = "缓存 $position"
                }
            }
            motion.attachOverlay()
            list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) =
                    motion.handleScroll(dy) { rv.canScrollVertically(-1) }
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_IDLE) idleEvents++
                    motion.handleScrollStateChanged(state) { rv.canScrollVertically(-1) }
                }
            })
            activity.setContentView(root)
            idle(300)
            assertTrue(list.height > 0 && bar.height > 0 && button.width > 0)
            assertEquals(bar.height, list.paddingBottom)
        }

        fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

        fun collapse() {
            list.scrollBy(0, 128)
            assertTrue(list.canScrollVertically(-1))
            assertTrue(motion.isCollapsed)
        }

        fun stopScrolling(atTop: Boolean) {
            list.smoothScrollBy(0, 24, null, 400)
            assertEquals(RecyclerView.SCROLL_STATE_SETTLING, list.scrollState)
            if (atTop) list.scrollBy(0, -1000)
            assertEquals(!atTop, list.canScrollVertically(-1))
            val before = idleEvents
            list.stopScroll()
            assertEquals(before + 1, idleEvents)
        }

        fun touchButton(x: Float, y: Float) {
            val down = SystemClock.uptimeMillis()
            for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).also {
                    root.dispatchTouchEvent(it)
                    it.recycle()
                }
            }
            idle(40)
        }

        fun verifyReturn(afterMs: Long) {
            val where = IntArray(2)
            val origin = IntArray(2)
            button.getLocationInWindow(where)
            root.getLocationInWindow(origin)
            val x = (where[0] - origin[0] + button.width / 2).toFloat()
            val y = (where[1] - origin[1] + button.height / 2).toFloat()
            val viewport = list.height
            val padding = list.paddingBottom
            touchButton(x, y)
            assertEquals(1, clicks)
            collapse()
            idle(afterMs)
            val previousTranslation = bar.translationY
            stopScrolling(atTop = true)
            // 同帧折返，不允许从半收起突然跳到全收起。
            if (afterMs == 40L) assertEquals(previousTranslation, bar.translationY, 0.02f)
            // 此后不再滚动，不能依靠另一个滑动事件或页面刷新救回底栏。
            idle(800)
            touchButton(x, y)
            assertEquals("到顶且停稳后，原位置仍应能点击", 2, clicks)
            assertFalse(motion.isCollapsed)
            assertEquals(View.VISIBLE, bar.visibility)
            assertEquals(1f, bar.alpha, 0f)
            assertEquals(0f, bar.translationY, 0f)
            assertEquals(viewport, list.height)
            assertEquals(padding, list.paddingBottom)
        }
    }

    @Test fun returnDuringCollapse() = Screen().verifyReturn(40)
    @Test fun returnDuringCooldown() = Screen().verifyReturn(245)
    @Test fun returnAfterCooldown() = Screen().verifyReturn(550)

    @Test fun stopAwayFromTopDoesNotOpen() {
        val s = Screen()
        s.collapse()
        s.idle(40)
        s.stopScrolling(atTop = false)
        s.idle(800)
        assertTrue(s.motion.isCollapsed)
        assertEquals(View.INVISIBLE, s.bar.visibility)
    }
}
