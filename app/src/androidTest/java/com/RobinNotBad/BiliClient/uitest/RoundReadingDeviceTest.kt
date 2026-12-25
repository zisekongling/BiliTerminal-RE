package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ListChooseActivity
import com.RobinNotBad.BiliClient.activity.ShowTextActivity
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

/** Offline real-Activity geometry and touch; run on one round and one square clean emulator. */
class RoundReadingDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext

    private fun withProfile(block: (ScreenProfile) -> Unit) {
        assertEquals("clean device only", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val display = ScreenCalibration.screen(ctx)
        val round = Build.VERSION.SDK_INT >= 23 && ctx.resources.configuration.isScreenRound
        val args = InstrumentationRegistry.getArguments()
        assertEquals("wrong AVD shape", args.getString("watchShape"), if (round) "round" else "square")
        assertEquals("wrong width", args.getString("watchWidthPx"), display.width.toString())
        assertEquals("wrong height", args.getString("watchHeightPx"), display.height.toString())
        val p = if (round) display.copy(shape=ScreenProfile.Shape.CIRCLE) else display
        ScreenCalibration.previewWith(p)
        try { block(p) } finally { ScreenCalibration.previewWith(null) }
    }

    private fun settle() { repeat(3) { inst.waitForIdleSync(); SystemClock.sleep(32) }; inst.waitForIdleSync() }
    private fun position(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }

    /**
     * The watch system may put its own startup overlay over the app. PixelCopy(window)
     * still copies the actual app Window surface, unlike a full display screenshot.
     * Both are captured without cropping or drawing, and distinctly labelled.
     *
     * Capture is diagnostic: failures are logged separately and the geometry tests still
     * assert normally. The CI collector requires the announcement method's real pass.
     */
    private fun captureRoundAnnouncement(scene: ActivityScenario<ShowTextActivity>, p: ScreenProfile, name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureRoundAnnouncement") != "yes") return
        try {
            check(Build.VERSION.SDK_INT >= 34 && ctx.resources.configuration.isScreenRound)
            check(p.shape == ScreenProfile.Shape.CIRCLE && p.width == 466 && p.height == 466)
            val dir = File(ctx.filesDir, "watch-ui")
            check(dir.isDirectory || dir.mkdirs())
            val windowFile = File(dir, "round-announcement-$name-window.png")
            val screenFile = File(dir, "round-announcement-$name-screen.png")
            // Never allow an earlier invocation's stale proof to survive a new attempt.
            for (file in listOf(windowFile, screenFile)) check(!file.exists() || file.delete())
            val worker = HandlerThread("round-announcement-pixelcopy").apply { start() }
            val bmp = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
            val result = AtomicInteger(-1)
            val done = CountDownLatch(1)
            var requested = false
            try {
                scene.onActivity { page ->
                    val decor = page.window.decorView
                    check(page.resources.configuration.isScreenRound && ScreenCalibration.current(page) == p)
                    check(!page.isFinishing && decor.isAttachedToWindow && decor.isShown)
                    check(decor.width == p.width && decor.height == p.height) { "Window does not match physical screen" }
                    val scroll = page.findViewById<ScrollView>(R.id.readingViewport)
                    check(page.findViewById<TextView>(R.id.pageName).text.toString() == "测试公告")
                    check(page.findViewById<TextView>(R.id.textView).isShown &&
                        if (name == "first") scroll.scrollY == 0 else scroll.scrollY > 0 && !scroll.canScrollVertically(1))
                    // Request on main; callback on a separate thread; wait only on the
                    // instrument thread. No dependence on focus held by a system overlay.
                    PixelCopy.request(page.window, bmp, { code ->
                        result.set(code)
                        done.countDown()
                    }, Handler(worker.looper))
                    requested = true
                }
                check(done.await(8, TimeUnit.SECONDS)) { "PixelCopy callback timed out" }
                check(result.get() == PixelCopy.SUCCESS) { "PixelCopy result=${result.get()}" }
                // Reject a blank/uniform surface rather than presenting it as a screenshot.
                val colors = HashSet<Int>()
                for (y in 0 until bmp.height step 7) for (x in 0 until bmp.width step 7) {
                    if (colors.size < 8) colors.add(bmp.getPixel(x, y))
                }
                check(colors.size >= 4) { "PixelCopy returned an empty-looking surface" }
                writeCapture(windowFile, bmp)
                Log.i("RoundReadingProof", "window-$name: physical ${p.width}x${p.height}, isScreenRound=true")
            } finally {
                worker.quitSafely()
                // A timed-out copy may still access the bitmap. Leave that small buffer to
                // the isolated test process rather than recycling while a GPU copy is active.
                if (!requested || done.count == 0L) bmp.recycle()
            }
            // Optional display capture, distinct from the window copy. This may show a
            // system overlay, and must never be substituted for the Window proof.
            runCatching {
                val full = checkNotNull(inst.uiAutomation.takeScreenshot())
                try {
                    check(full.width == p.width && full.height == p.height)
                    writeCapture(screenFile, full)
                } finally { full.recycle() }
            }.onFailure { Log.w("RoundReadingProof", "display-$name capture failed", it) }
        } catch (e: Exception) {
            Log.w("RoundReadingProof", "window-$name capture failed", e)
        }
    }

    private fun writeCapture(file: File, bitmap: Bitmap) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        check(tmp.renameTo(file)) { "PNG publish failed" }
    }

    @Test fun longAnnouncementKeepsWidthAndReachesLastLine() = withProfile { p ->
        // Synthetic offline announcement. Long enough to force scrolling, with readable
        // first and final frames; no real account, server or announcement content.
        val content = "欢迎使用 RE：哔哩终端！\n\n这是圆屏适配的离线测试公告。\n" +
            "正文按屏幕可读区域自动换行，不应被左右弧边挡住。\n\n" +
            (1..24).joinToString("\n\n") { "第${it}段：滑动屏幕检查每一段文字，长公告也应完整可读。" } +
            "\n\n公告尾行：以上内容已全部显示。"
        val intent = Intent(ctx,ShowTextActivity::class.java).putExtra("title","测试公告")
            .putExtra("content",content).putExtra("relay_source",true)
        ActivityScenario.launch<ShowTextActivity>(intent).use { s ->
            settle()
            s.onActivity { it.findViewById<ScrollView>(R.id.readingViewport).scrollTo(0, 0) }
            settle()
            var w = 0
            s.onActivity {
                val text = it.findViewById<TextView>(R.id.textView)
                w = text.width
                assertTrue("old collapsed body", w >= p.w / 3)
                assertTrue(it.findViewById<TextView>(R.id.relaySource).isShown)
                val scroll = it.findViewById<ScrollView>(R.id.readingViewport)
                assertEquals("initial viewport", 0, scroll.scrollY)
                assertTrue("long sample must scroll", scroll.canScrollVertically(1))
            }
            captureRoundAnnouncement(s, p, "first")
            s.onActivity {
                val text = it.findViewById<TextView>(R.id.textView)
                it.findViewById<ScrollView>(R.id.readingViewport).scrollTo(0, text.height + p.height)
            }
            settle()
            s.onActivity {
                val text = it.findViewById<TextView>(R.id.textView)
                val scroll = it.findViewById<ScrollView>(R.id.readingViewport)
                assertEquals("stable wrapping",w,text.width)
                assertTrue(scroll.scrollY > 0 && !scroll.canScrollVertically(1))
                val last = text.layout.lineCount - 1
                val xy = position(text); val sy = position(scroll)[1]
                val top = xy[1] + text.totalPaddingTop + text.layout.getLineTop(last)
                val bottom = xy[1] + text.totalPaddingTop + text.layout.getLineBottom(last)
                assertTrue("final line inside scroll viewport", top >= sy && bottom <= sy+scroll.height)
                val band = p.band(top,bottom)
                val x = xy[0] + text.totalPaddingLeft
                assertTrue(x + text.layout.getLineLeft(last) >= band.left)
                assertTrue(x + ceil(text.layout.getLineRight(last).toDouble()).toInt() <= p.width-band.right)
            }
            captureRoundAnnouncement(s, p, "last")
        }
    }

    private fun withListEffect(round: Boolean, block: () -> Unit) {
        if (!round) { block(); return }
        val overrides = mapOf(SettingsKeys.UI_ROUND_LIST_EFFECT to true, SettingsKeys.UI_ROUND to true,
            SettingsKeys.UI_ROUND_BAND to true, SettingsKeys.POWER_SAVE_MODE to false)
        val before = overrides.keys.associateWith {
            if (SharedPreferencesUtil.contains(it)) SharedPreferencesUtil.getBoolean(it, false) else null
        }
        try {
            overrides.forEach { (key, value) -> SharedPreferencesUtil.putBoolean(key, value) }
            block()
        } finally {
            before.forEach { (key, value) -> if (value == null) SharedPreferencesUtil.removeValue(key)
                else SharedPreferencesUtil.putBoolean(key, value) }
        }
    }

    private fun assertBoundedHostPolicy(main: RecyclerView) {
        val policy = com.RobinNotBad.BiliClient.util.view.CalibratedFisheye
        val c = main.context
        assertTrue("主列表实际是独立、有界的", policy.bounded(main))
        val frame = android.widget.FrameLayout(c)
        val inner = RecyclerView(c)
        frame.addView(inner, android.widget.FrameLayout.LayoutParams(-1, -2))
        assertFalse("wrap_content 清单不能给自己加首尾余量", policy.bounded(inner))
        inner.layoutParams = android.widget.FrameLayout.LayoutParams(-1, 80)
        assertTrue(policy.bounded(inner))
        val outer = ScrollView(c)
        outer.addView(frame)
        assertFalse("有固定高度但处于另一纵向滚动区域内，也不装鱼眼", policy.bounded(inner))
    }

    private fun assertFisheyeDragHits(list: RecyclerView) {
        val selected = mutableListOf<Int>()
        val target = object : com.RobinNotBad.BiliClient.util.view.DragSelectTarget {
            override fun dragSelectAt(position: Int, anchor: Boolean): Boolean {
                selected.add(position)
                return true
            }
        }
        val touch = com.RobinNotBad.BiliClient.util.view.DragSelectTouch(list) { target }
        val scaled = (0 until list.childCount).map(list::getChildAt).firstOrNull { v ->
            val cy = v.top + v.height/2f
            v.scaleX < .95f && v.width > 100 && cy > list.paddingTop && cy < list.height-list.paddingBottom
        } ?: error("找不到落在可见区的鱼眼边缘行")
        val b = android.graphics.RectF(0f,0f,scaled.width.toFloat(),scaled.height.toFloat())
        scaled.matrix.mapRect(b)
        b.offset(scaled.left.toFloat(),scaled.top.toFloat())
        assertTrue(b.left > scaled.left)
        val y = b.centerY()
        val gap = (scaled.left + b.left)/2f
        val index = list.getChildAdapterPosition(scaled)
        assertSame("旧原始占位命中会误选",scaled,list.findChildViewUnder(gap,y))
        assertEquals("新命中忽略缩放留下的空白",RecyclerView.NO_POSITION,touch.positionUnder(gap,y))
        assertEquals("真实绘制中心仍可选",index,touch.positionUnder(b.centerX(),y))
        fun finger(action: Int, x: Float) {
            val stamp = SystemClock.uptimeMillis()
            val e = MotionEvent.obtain(stamp, stamp, action, x, y, 0)
            try { touch.onInterceptTouchEvent(list,e) } finally { e.recycle() }
        }
        try {
            finger(MotionEvent.ACTION_DOWN, gap)
            assertTrue("消费迟到长按，避免适配器退回勾选",touch.begin(index))
            assertTrue("视觉空白未选中任何条目", selected.isEmpty())
            finger(MotionEvent.ACTION_CANCEL, gap)
            finger(MotionEvent.ACTION_DOWN, b.centerX())
            assertTrue(touch.begin(index))
            assertEquals("真实卡片起手选中正确行", listOf(index), selected)
        } finally {
            finger(MotionEvent.ACTION_CANCEL, b.centerX())
            touch.cancel()
        }
    }

    @Test fun lastChoiceIsVisibleAndTouchable() = withProfile { p -> withListEffect(p.shape == ScreenProfile.Shape.CIRCLE) {
        val items = ArrayList((0..80).map { "选项 $it" })
        val intent = Intent(ctx,ListChooseActivity::class.java).putExtra("title","选择")
            .putExtra("items",items).putExtra("selectedIndex",1)
        ActivityScenario.launchActivityForResult<ListChooseActivity>(intent).use { s ->
            settle()
            if (p.shape == ScreenProfile.Shape.CIRCLE) s.onActivity {
                val list = it.findViewById<RecyclerView>(R.id.recyclerView)
                assertBoundedHostPolicy(list)
                assertTrue(com.RobinNotBad.BiliClient.util.view.CalibratedFisheye.owns(list))
                val first = checkNotNull(list.findViewHolderForAdapterPosition(0)).itemView
                val mid = position(list)[1] + first.top + first.height/2
                assertTrue("首项可以在可读中央显示", kotlin.math.abs(mid - (p.top+p.h/2)) <= first.height/2 + 4)
            }
            s.onActivity { it.findViewById<RecyclerView>(R.id.recyclerView).scrollToPosition(items.lastIndex) }
            settle()
            s.onActivity { it.findViewById<RecyclerView>(R.id.recyclerView).scrollBy(0, p.height) }
            settle()
            s.onActivity {
                val list = it.findViewById<RecyclerView>(R.id.recyclerView)
                val row = checkNotNull(list.findViewHolderForAdapterPosition(items.lastIndex)).itemView
                // 鱼眼保留行的测量尺寸；必须断言真实绘制与命中矩阵后的四角，而不是原始宽度。
                val drawn = android.graphics.RectF(0f,0f,row.width.toFloat(),row.height.toFloat())
                row.matrix.mapRect(drawn)
                val listXY = position(list)
                drawn.offset((listXY[0]+row.left).toFloat(),(listXY[1]+row.top).toFloat())
                assertTrue(drawn.centerY() >= listXY[1] && drawn.centerY() < listXY[1]+list.height)
                val band = p.band(maxOf(listXY[1],drawn.top.toInt()),
                    minOf(listXY[1]+list.height,ceil(drawn.bottom.toDouble()).toInt()))
                assertTrue("visible row inside band", drawn.left >= band.left-2 && drawn.right <= p.width-band.right+2)
                if (p.shape == ScreenProfile.Shape.CIRCLE && list.resources.configuration.fontScale < 1.3f) {
                    val scales = (0 until list.childCount).map { list.getChildAt(it).scaleX }
                    assertTrue("实际列表边缘比中央小", scales.maxOrNull()!! - scales.minOrNull()!! > .02f)
                    assertFisheyeDragHits(list)
                }
                val x = drawn.centerX()-listXY[0]; val y = drawn.centerY()-listXY[1]
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
                    val e=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,x,y,0)
                    try { assertTrue(list.dispatchTouchEvent(e)) } finally { e.recycle() }
                }
            }
            // Finishing animations can leave a real, successfully clicked Activity at
            // STARTED while the result is on its way. ActivityScenario.getResult() waits
            // for the actual onActivityResult broadcast (with a finite timeout), without
            // closing the Activity or synthesising a click. A missed/wrong tap still fails.
            val result = s.result
            assertEquals(Activity.RESULT_OK, result.resultCode)
            assertEquals(items.last(), result.resultData?.getStringExtra("item"))
            assertEquals(items.last(), result.resultData?.getStringExtra("value"))
        }
    } }
}
