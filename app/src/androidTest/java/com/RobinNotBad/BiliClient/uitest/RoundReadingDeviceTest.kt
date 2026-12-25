package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ListChooseActivity
import com.RobinNotBad.BiliClient.activity.ShowTextActivity
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import org.junit.Assert.*
import org.junit.Test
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

    @Test fun longAnnouncementKeepsWidthAndReachesLastLine() = withProfile { p ->
        val content = "公告正文，测试自动换行。".repeat(400) + "\n公告尾行"
        val intent = Intent(ctx,ShowTextActivity::class.java).putExtra("title","公告")
            .putExtra("content",content).putExtra("relay_source",true)
        ActivityScenario.launch<ShowTextActivity>(intent).use { s ->
            settle()
            var w = 0
            s.onActivity {
                val text = it.findViewById<TextView>(R.id.textView)
                w = text.width
                assertTrue("old collapsed body", w >= p.w / 3)
                assertTrue(it.findViewById<TextView>(R.id.relaySource).isShown)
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
                val xy = position(row); val listXY = position(list)
                val center = xy[1] + row.height / 2
                assertTrue(center in listXY[1] until listXY[1]+list.height)
                val band = p.band(maxOf(listXY[1],xy[1]),minOf(listXY[1]+list.height,xy[1]+row.height))
                assertTrue("whole visible row inside band", xy[0] >= band.left-1 && xy[0]+row.width <= p.width-band.right+1)
                val x = xy[0]+row.width/2f-listXY[0]; val y = center.toFloat()-listXY[1]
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
