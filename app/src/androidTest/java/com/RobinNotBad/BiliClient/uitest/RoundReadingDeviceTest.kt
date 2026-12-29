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
import com.RobinNotBad.BiliClient.util.view.ReadingContour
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
        val display = ReadingContour.display(ctx)
        val round = Build.VERSION.SDK_INT >= 23 && ctx.resources.configuration.isScreenRound
        val args = InstrumentationRegistry.getArguments()
        assertEquals("wrong AVD shape", args.getString("watchShape"), if (round) "round" else "square")
        assertEquals("wrong width", args.getString("watchWidthPx"), display.width.toString())
        assertEquals("wrong height", args.getString("watchHeightPx"), display.height.toString())
        // 不注入模拟轮廓：从真实系统走生产的判定，方屏必须没有圆形覆盖。
        val p = ReadingContour.current(ctx)
        if (round) assertEquals(ScreenProfile.Shape.CIRCLE, p?.shape) else assertNull(p)
        block(p ?: display)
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
                    check(page.resources.configuration.isScreenRound && ReadingContour.current(page) == p)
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

    @Test fun lastChoiceIsVisibleAndTouchable() = withProfile { p ->
        val items = ArrayList((0..80).map { "选项 $it" })
        val intent = Intent(ctx,ListChooseActivity::class.java).putExtra("title","选择")
            .putExtra("items",items).putExtra("selectedIndex",1)
        ActivityScenario.launchActivityForResult<ListChooseActivity>(intent).use { s ->
            settle()
            s.onActivity { it.findViewById<RecyclerView>(R.id.recyclerView).scrollToPosition(items.lastIndex) }
            settle()
            s.onActivity {
                val list = it.findViewById<RecyclerView>(R.id.recyclerView)
                val row = checkNotNull(list.findViewHolderForAdapterPosition(items.lastIndex)).itemView
                val listXY = position(list)
                val rect = android.graphics.RectF(0f, 0f, row.width.toFloat(), row.height.toFloat())
                row.matrix.mapRect(rect)
                val visLeft = listXY[0] + row.left + rect.left
                val visTop = listXY[1] + row.top + rect.top
                val visW = rect.width()
                val visH = rect.height()
                val center = (visTop + visH / 2f).toInt()
                assertTrue(center in listXY[1] until listXY[1]+list.height)
                if (p.shape == ScreenProfile.Shape.CIRCLE) {
                    // 26.12.26 满圆滚动（RoundChoiceListOverlay）去掉了整页 14.64% 内接方框留白，
                    // 卡片铺到 6dp 边距并按中心距离平滑缩放（100%→72%），外框下角会按设计略探出弧线；
                    // 这里校验末项实际文字行框（经 row.matrix 变换）完整落在圆弧安全带内。
                    val label = checkNotNull(row.findViewById<TextView>(R.id.text))
                    val layout = checkNotNull(label.layout)
                    var lx = 0f
                    var ly = 0f
                    var cur: View = label
                    while (cur !== row && cur.parent is View) {
                        lx += cur.left
                        ly += cur.top
                        cur = cur.parent as View
                    }
                    val lastLine = layout.lineCount - 1
                    val textRect = android.graphics.RectF(
                        lx + label.totalPaddingLeft - label.scrollX + layout.getLineLeft(0),
                        ly + label.totalPaddingTop - label.scrollY + layout.getLineTop(0),
                        lx + label.totalPaddingLeft - label.scrollX + ceil(layout.getLineRight(lastLine).toDouble()).toFloat(),
                        ly + label.totalPaddingTop - label.scrollY + layout.getLineBottom(lastLine)
                    )
                    row.matrix.mapRect(textRect)
                    val screenTextLeft = listXY[0] + row.left + textRect.left
                    val screenTextRight = listXY[0] + row.left + textRect.right
                    val screenTextTop = listXY[1] + row.top + textRect.top
                    val screenTextBottom = listXY[1] + row.top + textRect.bottom
                    assertTrue(
                        "last choice text inside viewport: $screenTextTop..$screenTextBottom",
                        screenTextTop >= listXY[1] && screenTextBottom <= listXY[1] + list.height
                    )
                    val textBand = p.band(
                        maxOf(listXY[1], screenTextTop.toInt()),
                        minOf(listXY[1] + list.height, ceil(screenTextBottom.toDouble()).toInt())
                    )
                    assertTrue(
                        "last choice text inside band: left=$screenTextLeft right=$screenTextRight band=$textBand",
                        screenTextLeft >= textBand.left - 1 && screenTextRight <= p.width - textBand.right + 1
                    )
                } else {
                    val band = p.band(maxOf(listXY[1], visTop.toInt()), minOf(listXY[1]+list.height, (visTop + visH).toInt()))
                    assertTrue("whole visible row inside band", visLeft >= band.left-1 && visLeft+visW <= p.width-band.right+1)
                }
                val x = visLeft + visW/2f - listXY[0]; val y = center.toFloat() - listXY[1]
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
    }
}
