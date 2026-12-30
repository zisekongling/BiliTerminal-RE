package com.RobinNotBad.BiliClient.uitest

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager2.widget.ViewPager2
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.AudioPlayerActivity
import com.RobinNotBad.BiliClient.player.audio.AudioUiSpec
import com.RobinNotBad.BiliClient.ui.audio.AudioArcProgressView
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.roundToInt

/** #764：真实听歌 Activity 的空队列夹具，验证背景边界、原安全区域及半程横滑。 */
class AudioPagerViewportTest {

    @Test
    fun roundPageFillsViewportWithDefaultAndCustomInsets() {
        withFixture(round = true, h = 0, top = 0, bottom = 0)
        withFixture(round = true, h = 4, top = 3, bottom = 6)
    }

    @Test
    fun squarePageRetainsContainerInsets() {
        withFixture(round = false, h = 4, top = 3, bottom = 6)
    }

    /** #961：采样真 View 画出的滑块，不在测试里重写一套圆心/半径公式。 */
    @Test
    fun roundSeekThumbClearsButtonsAndStillSeeksOnTallViewport() {
        withFixture(round = true, h = 0, top = 0, bottom = 0, scale = 0.87f) { main ->
            val density = main.resources.displayMetrics.density
            for ((w, h) in listOf(200 to 250, 200 to 200)) {
                val width = (w * density / 0.87f).roundToInt()
                val height = (h * density / 0.87f).roundToInt()
                main.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                main.layout(0, 0, width, height)
                assertSeekGeometry(main)
            }
        }
    }

    private fun assertSeekGeometry(main: View) {
        val arc = main.findViewById<AudioArcProgressView>(R.id.audio_arc_progress)
        val origin = bounds(arc)
        val controls = listOf(R.id.audio_btn_mode, R.id.audio_btn_like, R.id.audio_btn_sleep,
            R.id.audio_btn_more, R.id.audio_btn_prev, R.id.audio_btn_next, R.id.audio_btn_vol_down,
            R.id.audio_btn_vol_up, R.id.audio_play_container).map { bounds(main.findViewById(it)) }
        val canvas = object : Canvas() {
            var x = 0f
            var y = 0f
            var thumbRadius = 0f
            override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
                if (paint.color == Color.WHITE) { x = cx; y = cy; thumbRadius = radius }
            }
        }
        val points = (0..100).map {
            arc.progress = it / 100f
            arc.draw(canvas)
            assertTrue(canvas.thumbRadius > 0f)
            canvas.x to canvas.y
        }
        fun touch(action: Int, x: Float, y: Float): Boolean {
            val e = MotionEvent.obtain(0L, 0L, action, x, y, 0)
            return try { arc.onTouchEvent(e) } finally { e.recycle() }
        }
        // 不向播放服务提交真实 seek；测试替身只记录 View 报出的比例。
        var committed = -1f
        val previousCommit = arc.onSeekCommit
        val previousPreview = arc.onSeekPreview
        try {
            arc.onSeekPreview = null
            arc.onSeekCommit = { committed = it }
            assertTrue(touch(MotionEvent.ACTION_DOWN, points.first().first, points.first().second))
            points.forEach { (x, y) ->
                assertTrue(touch(MotionEvent.ACTION_MOVE, x, y))
                arc.draw(canvas) // 拖动态使用更大的白色滑块
                val tx = origin.left + canvas.x
                val ty = origin.top + canvas.y
                for (r in controls) {
                    assertTrue("触点被按钮矩形截获",
                        tx < r.left || tx >= r.right || ty < r.top || ty >= r.bottom)
                    val distance = hypot(tx - r.exactCenterX(), ty - r.exactCenterY())
                    assertTrue("滑块遮盖圆形按钮", distance >= r.width() / 2f + canvas.thumbRadius)
                }
            }
            val (x, y) = points[80]
            assertTrue(touch(MotionEvent.ACTION_MOVE, x, y))
            assertTrue(touch(MotionEvent.ACTION_UP, x, y))
            assertEquals(0.8f, committed, 0.01f)
            assertTrue(!touch(MotionEvent.ACTION_DOWN, arc.width / 2f, arc.height / 2f))
        } finally {
            arc.onSeekPreview = previousPreview
            arc.onSeekCommit = previousCommit
        }
    }

    private fun withFixture(round: Boolean, h: Int, top: Int, bottom: Int,
                            scale: Float? = null, checkMain: ((View) -> Unit)? = null) {
        require(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes") {
            "本用例仅在干净测试设备运行，不读取或修改真实队列"
        }
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(
            SettingsKeys.UI_ROUND, SettingsKeys.PADDING_H, SettingsKeys.PADDING_TOP,
            SettingsKeys.PADDING_BOTTOM, SettingsKeys.POWER_SAVE_MODE, SettingsKeys.FONT_SIZE_SCALE
        ) + if (scale != null) listOf(SettingsKeys.DPI) else emptyList()
        val previous = prefs.all.filterKeys { it in keys }
        try {
            assertTrue(prefs.edit()
                .putBoolean(SettingsKeys.UI_ROUND, round)
                .putInt(SettingsKeys.PADDING_H, h)
                .putInt(SettingsKeys.PADDING_TOP, top)
                .putInt(SettingsKeys.PADDING_BOTTOM, bottom)
                .putBoolean(SettingsKeys.POWER_SAVE_MODE, true)
                .putFloat(SettingsKeys.FONT_SIZE_SCALE, 1f)
                .apply { if (scale != null) putFloat(SettingsKeys.DPI, scale) }
                .commit())
            ActivityScenario.launch(AudioPlayerActivity::class.java).use { scene ->
                scene.onActivity { activity ->
                    activity.findViewById<ViewPager2>(R.id.audio_pager).setCurrentItem(1, false)
                }
                val deadline = SystemClock.uptimeMillis() + 5000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) {
                    scene.onActivity { activity ->
                        val pager = activity.findViewById<ViewPager2>(R.id.audio_pager)
                        val rv = pager.getChildAt(0) as RecyclerView
                        ready = pager.currentItem == 1 &&
                            pager.scrollState == ViewPager2.SCROLL_STATE_IDLE &&
                            (rv.findViewHolderForAdapterPosition(1)?.itemView?.width ?: 0) > 0
                    }
                    if (!ready) SystemClock.sleep(40)
                }
                assertTrue("主控页已完成布局", ready)

                scene.onActivity { activity ->
                    val content = activity.findViewById<View>(android.R.id.content)
                    val pager = activity.findViewById<ViewPager2>(R.id.audio_pager)
                    val rv = pager.getChildAt(0) as RecyclerView
                    val main = requireNotNull(rv.findViewHolderForAdapterPosition(1)).itemView
                    if (checkMain != null) { checkMain(main); return@onActivity }
                    val backdrop = main.findViewById<View>(R.id.audio_bg)
                    val insets = RoundInsets.compute(activity.screen_width, activity.screen_height, h, top, bottom, round)
                    val safeBounds = bounds(content).apply {
                        set(left + insets.left, this.top + insets.top, right - insets.right, this.bottom - insets.bottom)
                    }
                    val expectedViewport = if (round) bounds(content) else safeBounds
                    assertEquals("横滑区铺满实际视口", expectedViewport, bounds(pager))
                    assertEquals("主控页与横滑区一致", expectedViewport, bounds(main))
                    assertEquals("主控氛围背景铺满主控页", bounds(main), bounds(backdrop))

                    if (round) {
                        assertEquals("原进度弧安全区没有被扩张或位移", safeBounds,
                            bounds(main.findViewById(R.id.audio_arc_progress)))
                        val controls = main.findViewById<View>(R.id.audio_round_content)
                        val density = activity.resources.displayMetrics.density
                        assertEquals(insets.left, controls.paddingLeft)
                        assertEquals((12 * density).roundToInt() + insets.top, controls.paddingTop)
                        assertEquals((16 * density).roundToInt() + insets.bottom, controls.paddingBottom)
                        val play = main.findViewById<View>(R.id.audio_play_container)
                        assertTrue(play.isClickable && safeBounds.contains(bounds(play)))
                        val lock = activity.findViewById<View>(R.id.audio_lock_overlay)
                        assertEquals((20 * density).roundToInt() + insets.bottom, lock.paddingBottom)
                    } else {
                        assertEquals(insets.bottom, content.paddingBottom)
                        assertNotNull(main.findViewById<View>(R.id.audio_capsule_progress))
                    }

                    // 用醒目的测试底色显示漏底区域，省电模式的主控背景应全黑。
                    content.setBackgroundColor(Color.MAGENTA)
                    val bitmap = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
                    try {
                        content.draw(Canvas(bitmap))
                        assertEquals("底部中点不应露出窗口底色（方屏保留显式边距）",
                            if (round) Color.BLACK else Color.MAGENTA,
                            bitmap.getPixel(bitmap.width / 2, bitmap.height - 1))
                    } finally {
                        bitmap.recycle()
                    }

                    // 半程手动拖向歌词页：两个等宽页面紧邻、不出现额外窗口边距。
                    assertTrue(pager.beginFakeDrag())
                    try {
                        assertTrue(pager.fakeDragBy(-pager.width * 0.5f))
                        val lyrics = requireNotNull(rv.findViewHolderForAdapterPosition(2)).itemView
                        assertEquals(pager.width, main.width)
                        assertEquals(pager.width, lyrics.width)
                        assertEquals(bounds(main).right, bounds(lyrics).left)
                        assertTrue(bounds(main).right in
                            (expectedViewport.left + 1) until expectedViewport.right)
                        assertEquals(bounds(main), bounds(backdrop))
                        if (round) {
                            val dm = activity.resources.displayMetrics
                            val widthDp = dm.widthPixels / dm.density
                            val heightDp = dm.heightPixels / dm.density
                            val horizontal = (AudioUiSpec.roundListHorizontalPaddingDp(widthDp) * dm.density).toInt()
                            val vertical = (AudioUiSpec.roundListVerticalPaddingDp(heightDp) * dm.density).toInt()
                            assertEquals(horizontal + insets.left, lyrics.paddingLeft)
                            assertEquals(vertical + insets.bottom, lyrics.paddingBottom)
                        }
                    } finally {
                        pager.endFakeDrag()
                    }
                }
            }
        } finally {
            val editor = prefs.edit()
            keys.forEach { key ->
                when (val value = previous[key]) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Float -> editor.putFloat(key, value)
                    else -> editor.remove(key)
                }
            }
            assertTrue(editor.commit())
        }
    }

    private fun bounds(view: View): Rect {
        val position = IntArray(2)
        view.getLocationOnScreen(position)
        return Rect(position[0], position[1], position[0] + view.width, position[1] + view.height)
    }
}
