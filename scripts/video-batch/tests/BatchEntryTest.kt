package com.RobinNotBad.BiliClient.adapter.video

import android.app.*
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
    private fun runEntry(round: Boolean, wheel: Boolean = false) {
        val app = RuntimeEnvironment.getApplication()
        BiliTerminal.context = app
        SharedPreferencesUtil.sharedPreferences = app.getSharedPreferences("fixture", 0)
        SharedPreferencesUtil.sharedPreferences.edit().putBoolean(SettingsKeys.UI_ROUND, round).commit()
        val c = Robolectric.buildActivity(Activity::class.java)
        val a = c.get()
        a.setTheme(R.style.Theme_BiliClient)
        c.setup()
        val root = FrameLayout(a)
        a.setContentView(root)
        val cards = (1..3).map { n ->
            VideoCard().apply {
                aid = n.toLong()
                title = "投稿$n"
                upName = "测试"
                view = "1"
                cover = ""
            }
        }
        val adapter = VideoCardAdapter(a, cards, true)
        var taps = 0
        adapter.onItemClickListener = { _, _ -> taps++ }
        val h = adapter.onCreateViewHolder(root, adapter.getItemViewType(0))
        root.addView(h.itemView)
        adapter.onBindViewHolder(h, 0)
        idle()
        val v = h.itemView
        touch(v, MotionEvent.ACTION_DOWN)
        touch(v, MotionEvent.ACTION_UP)
        idle()
        assertEquals(1, taps)
        touch(v, MotionEvent.ACTION_DOWN)
        idle(710)
        touch(v, MotionEvent.ACTION_UP)
        idle()
        assertEquals(1, taps)
        click("多选")
        val scroll = dialog().findViewById<ScrollView>(R.id.terminal_dialog_scroll)
        assertTrue(scroll.height > 0)
        if (Build.VERSION.SDK_INT >= 26 || wheel) {
            val coords = MotionEvent.PointerCoords().apply { setAxisValue(if (Build.VERSION.SDK_INT < 26) MotionEvent.AXIS_VSCROLL else MotionEvent.AXIS_SCROLL, -1f) }
            val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_SCROLL, 1,
                arrayOf(MotionEvent.PointerProperties().apply { id = 0 }), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_ROTARY_ENCODER, 0)
            val handled = dialog().window!!.decorView.dispatchGenericMotionEvent(event)
            val trace = "handled=$handled src=${event.source} axis=${event.getAxisValue(9)} height=${scroll.height} content=${scroll.getChildAt(0).height}"
            event.recycle()
            idle()
            idle(500)
            scroll.computeScroll()
            assertTrue("表冠应当滚动弹窗 $trace", scroll.scrollY > 0)
        }
        click("投稿2")
        val r = row("投稿3")
        touch(r, MotionEvent.ACTION_DOWN)
        touch(r, MotionEvent.ACTION_MOVE, 45f)
        touch(r, MotionEvent.ACTION_UP, 45f)
        idle()
        click("选操作")
        row("批量点赞")
        row("批量收藏")
        assertTrue(views(dialog().window!!.decorView).filterIsInstance<TextView>().any { it.text.contains("已选 3") })
        click("批量下载")
        click("720P")
        row("确认执行")
        dialog().cancel()
        idle()
        touch(v, MotionEvent.ACTION_DOWN)
        touch(v, MotionEvent.ACTION_UP)
        idle()
        assertEquals(2, taps)
        // 切换到带系列标题行的 UP 投稿列表，验证索引和新一轮预选。
        root.removeAllViews()
        val user = UserVideoAdapter(a, 100L, cards)
        val second = user.onCreateViewHolder(root, user.getItemViewType(2))
        root.addView(second.itemView)
        user.onBindViewHolder(second, 2)
        idle()
        touch(second.itemView, MotionEvent.ACTION_DOWN)
        idle(710)
        touch(second.itemView, MotionEvent.ACTION_UP)
        idle()
        click("多选")
        click("选操作")
        assertTrue(views(dialog().window!!.decorView).filterIsInstance<TextView>().any { it.text.contains("已选 1") })
        dialog().cancel()
        c.pause().stop().destroy()
    }
}
