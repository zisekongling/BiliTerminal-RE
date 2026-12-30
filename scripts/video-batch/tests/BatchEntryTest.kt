package com.RobinNotBad.BiliClient.adapter.video

import android.app.*
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import androidx.recyclerview.widget.LinearLayoutManager
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import android.os.*
import android.view.*
import android.widget.*
import com.RobinNotBad.BiliClient.*
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

// API 19 沙盒会把传入的滚轮轴读成零，模拟旧表 ROM 提供的单格滚轮轴。
@org.robolectric.annotation.Implements(MotionEvent::class, maxSdk = 19)
class WheelMotion : org.robolectric.shadows.ShadowMotionEvent() {
    @org.robolectric.annotation.Implementation
    fun getAxisValue(axis: Int): Float = if (axis == MotionEvent.AXIS_VSCROLL) -1f else 0f
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [19, 34], application = Application::class, qualifiers = "w240dp-h240dp-mdpi")
class BatchEntryTest {
    fun idle(ms: Long = 200) = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    fun views(v: View): List<View> = listOf(v) + (if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList())
    fun dialog() = ShadowDialog.getLatestDialog()!!
    fun row(s: String): View {
        val all = views(dialog().window!!.decorView).filterIsInstance<TextView>()
        val v = all.firstOrNull { it.text.toString().contains(s) } ?: error(all.map { it.text }.toString())
        return generateSequence<View>(v) { it.parent as? View }.first { it.isClickable }
    }
    fun click(s: String) { assertTrue(row(s).performClick()); idle() }
    fun touch(v: View, action: Int, x: Float = 5f, y: Float = 5f) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
    }
    @Test fun migration() {
        val app = RuntimeEnvironment.getApplication()
        val helper = com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper(app)
        val db = android.database.sqlite.SQLiteDatabase.create(null)
        db.execSQL("CREATE TABLE download(id INTEGER PRIMARY KEY, title TEXT)")
        db.execSQL("INSERT INTO download VALUES(1, '旧任务')")
        helper.onUpgrade(db, 7, 8)
        db.rawQuery("SELECT title, batch_owner FROM download", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("旧任务", it.getString(0))
            assertTrue(it.isNull(1))
        }
        db.close()
        helper.writableDatabase.execSQL("insert into download(type, state, aid, cid, qn, title, child, cover, download_type, audio_url) values('single', 'none', 1, 2, 64, '测试', '', '', 'video', '')")
        helper.writableDatabase.execSQL("UPDATE download SET batch_owner = 77 WHERE id = last_insert_rowid()")
        helper.writableDatabase.rawQuery("SELECT * FROM download", null).use {
            assertTrue(it.moveToFirst())
            assertEquals(77L, com.RobinNotBad.BiliClient.model.DownloadSection(it).batchOwner)
        }
        helper.close()
    }

    @Test @Config(sdk = [19], shadows = [WheelMotion::class]) fun wheel19() = runEntry(false, true)
    @Test fun entry() = runEntry(false)
    @Test fun roundEntry() = runEntry(true)
    @Test @Config(sdk = [34], qualifiers = "w180dp-h180dp-mdpi")
    fun smallRoundEntry() = runEntry(true)
    private fun runEntry(round: Boolean, wheel: Boolean = false) {
        val app = RuntimeEnvironment.getApplication()
        BiliTerminal.context = app
        SharedPreferencesUtil.sharedPreferences = app.getSharedPreferences("fixture", 0)
        SharedPreferencesUtil.sharedPreferences.edit().putBoolean(SettingsKeys.UI_ROUND, round).commit()
        val c = Robolectric.buildActivity(InstanceActivity::class.java)
        val a = c.get()
        a.setTheme(R.style.Theme_BiliClient)
        c.setup()
        val root = FrameLayout(a)
        a.setContentView(root)
        val cards = (1..12).map { n ->
            VideoCard().apply {
                aid = n.toLong()
                if (n == 11) favType = 12
                if (n == 12) type = "media_bangumi"
                title = "投稿$n"
                upName = "测试"
                view = "1"
                cover = ""
            }
        }
        val adapter = VideoCardAdapter(a, cards, true)
        var taps = 0
        adapter.onItemClickListener = { _, _ -> taps++ }
        val list = RotaryRecyclerView(a)
        list.layoutManager = LinearLayoutManager(a)
        list.itemAnimator = null
        list.adapter = adapter
        val pager = ViewPager(a)
        root.addView(pager)
        pager.adapter = object : PagerAdapter() {
            override fun getCount() = 2
            override fun isViewFromObject(view: View, item: Any) = view === item
            override fun instantiateItem(parent: ViewGroup, position: Int): Any {
                val page = if (position == 0) list else View(a)
                parent.addView(page)
                return page
            }
            override fun destroyItem(parent: ViewGroup, position: Int, item: Any) {
                parent.removeView(item as View)
            }
        }
        idle()

        fun card(index: Int) = list.findViewHolderForAdapterPosition(index)!!.itemView
        fun tap(index: Int, long: Boolean = false) {
            val y = card(index).top + 8f
            touch(pager, MotionEvent.ACTION_DOWN, 20f, y)
            if (long) idle(710)
            touch(pager, MotionEvent.ACTION_UP, 20f, y)
            idle()
        }
        fun action() = a.findViewById<TextView>(R.id.video_batch_apply)
        fun count(n: Int) = assertEquals(a.getString(R.string.batch_video_actions, n), action().text)
        tap(0)
        assertEquals(1, taps)
        tap(0, true)
        assertEquals(1, taps)
        click("多选")
        assertFalse(dialog().isShowing)
        assertSame(adapter, list.adapter)
        count(1)
        tap(1)
        count(2)
        tap(1)
        count(1)
        val from = card(0).top + 15f
        val to = card(1).top + 10f
        for (long in listOf(true, false)) {
            touch(pager, MotionEvent.ACTION_DOWN, 20f, from)
            if (long) idle(710)
            touch(pager, MotionEvent.ACTION_MOVE, 60f, from)
            touch(pager, MotionEvent.ACTION_MOVE, 60f, to)
            touch(pager, MotionEvent.ACTION_UP, 60f, to)
            idle()
            count(if (long) 2 else 1)
        }
        a.findViewById<View>(R.id.video_batch_all).performClick()
        count(10)
        idle()
        for (id in listOf(R.id.video_batch_exit, R.id.video_batch_all, R.id.video_batch_apply)) {
            val button = a.findViewById<TextView>(id)
            assertTrue(button.isShown && button.isClickable && button.height > 0 && button.width > 0)
            assertEquals(1, button.lineCount)
            assertEquals(0, button.layout.getEllipsisCount(0))
        }
        action().performClick()
        idle()
        row("批量点赞")
        row("批量收藏")
        click("批量下载")
        click("720P")
        row("确认执行")
        dialog().cancel()
        idle()
        count(10)
        if (Build.VERSION.SDK_INT >= 26 || wheel) {
            val coords = MotionEvent.PointerCoords().apply {
                setAxisValue(if (wheel) MotionEvent.AXIS_VSCROLL else MotionEvent.AXIS_SCROLL, -1f)
            }
            val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_SCROLL, 1,
                arrayOf(MotionEvent.PointerProperties().apply { id = 0 }), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_ROTARY_ENCODER, 0)
            c.windowFocusChanged(true)
            try {
                assertTrue(a.dispatchGenericMotionEvent(event))
            } finally {
                event.recycle()
            }
            idle(700)
            assertTrue("表冠应滚动原列表", list.computeVerticalScrollOffset() > 0)
            list.scrollToPosition(0)
            idle()
        }
        a.onBackPressed()
        idle()
        assertNull(action())
        assertEquals(0, list.paddingBottom)
        tap(0)
        assertEquals(2, taps)
        tap(0, true)
        click("多选")
        count(1)
        pager.setCurrentItem(1, false)
        idle()
        assertNull(action())
        pager.setCurrentItem(0, false)
        idle()
        adapter.showTopRow(VideoCardAdapter.TopRowSpec("上一批", true, false, {}, {}))
        idle()
        tap(1, true)
        click("多选")
        count(1)
        tap(1)
        count(0)
        adapter.notifyDataSetChanged()
        idle()
        assertNull(action())
        tap(1, true)
        click("多选")
        // 切换适配器后清空选择，UP 投稿的首行是系列入口。
        list.adapter = UserVideoAdapter(a, 100L, cards)
        idle()
        assertNull(action())
        tap(1, true)
        click("多选")
        count(1)
        tap(1)
        count(0)
        assertFalse(action().isEnabled)
        a.findViewById<View>(R.id.video_batch_exit).performClick()
        idle()
        assertNull(action())
        c.pause().stop().destroy()
    }
}
