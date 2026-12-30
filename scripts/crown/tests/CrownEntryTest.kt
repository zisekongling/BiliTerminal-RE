package com.RobinNotBad.BiliClient.ui.crown

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import androidx.viewpager2.widget.ViewPager2
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshMainActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity
import com.RobinNotBad.BiliClient.activity.player.AudioPlayerActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerLockPolicy
import com.RobinNotBad.BiliClient.activity.player.setVideoGestures
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.video.ShortVideoFeedSource
import com.RobinNotBad.BiliClient.activity.video.ShortVideoPlayerActivity
import com.RobinNotBad.BiliClient.activity.video.ShortVideoShellAdapter
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.tutorial.TutorialPagerActivity
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.ui.widget.RotaryScrollView
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import com.RobinNotBad.BiliClient.util.SettingsKeys as Keys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil as Prefs
import com.github.chrisbanes.photoview.PhotoView
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowInputDevice
import org.robolectric.shadows.ShadowInputEvent
import org.robolectric.shadows.ShadowViewRootImpl
import org.robolectric.util.ReflectionHelpers

/** 真实 Activity 分发、视图布局与分页回调。只向窗口注入事件，不替应用选择或滚动控件。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [19, 27, 30, 34], application = Application::class, qualifiers = "w240dp-h240dp-mdpi")
class CrownEntryTest {
    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        BiliTerminal.context = app
        Prefs.sharedPreferences = app.getSharedPreferences("crown", 0)
        Prefs.sharedPreferences.edit().clear().putBoolean(Keys.UI_ROTATORY_ENABLE, true)
            .putBoolean(Keys.UI_ROUND, false).commit()
    }

    private fun idle(ms: Long = 220) = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun withPage(check: (RefreshMainActivity) -> Unit) {
        val controller = Robolectric.buildActivity(RefreshMainActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BiliClient)
        controller.setup()
        controller.windowFocusChanged(true)
        idle()
        try {
            check(activity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun turn(host: android.view.Window.Callback, value: Float,
                     source: Int = InputDevice.SOURCE_ROTARY_ENCODER, device: Int = 0,
                     axis: Int = MotionEvent.AXIS_SCROLL): Boolean {
        val now = SystemClock.uptimeMillis()
        val coords = MotionEvent.PointerCoords().apply {
            x = 90f
            y = 90f
            setAxisValue(axis, value)
            // 4.4 的 PointerCoords 使用低位起算，Robolectric 的本地事件桥按新系统从高位读取。
            // 只适配测试注入的打包位，下面仍会校验窗口收到的真实轴值。
            if (Build.VERSION.SDK_INT == 19) {
                ReflectionHelpers.setField(this, "mPackedAxisBits", Long.MIN_VALUE ushr axis)
            }
        }
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }), arrayOf(coords),
            0, 0, 1f, 1f, device, 0, source, 0)
        return try {
            assertEquals("注入的轴值", value, event.getAxisValue(axis), 0f)
            if (source == InputDevice.SOURCE_MOUSE) {
                // Robolectric 的 InputEvent 直接持有设备，不会按编号查询系统设备表。
                val name = when (device) {
                    12 -> "wheel"
                    13 -> "Bluetooth Mouse"
                    14, 15 -> "oplus_crown"
                    else -> error("未知测试设备")
                }
                val supplied = ShadowInputDevice.makeInputDeviceNamed(name).apply {
                    ReflectionHelpers.setField(this, "mId", device)
                    ReflectionHelpers.setField(this, "mSources", InputDevice.SOURCE_MOUSE)
                    ReflectionHelpers.setField(this, "mIsExternal", device == 13 || device == 15)
                }
                Shadow.extract<ShadowInputEvent>(event).setDevice(supplied)
                val dev = event.device
                assertEquals("注入的鼠标设备编号", device, event.deviceId)
                assertSame("应从事件拿到注入的输入设备", supplied, dev)
                assertEquals("设备编号", device, dev!!.id)
                assertEquals(InputDevice.SOURCE_MOUSE, dev.sources)
                assertEquals("外接状态", device == 13 || device == 15, dev.isExternal)
            }
            host.dispatchGenericMotionEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun rows(size: Int) = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            object : RecyclerView.ViewHolder(View(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 40)
            }) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    @Test fun onlyVisibleReadyListsLoadOnceThroughActivity() = withPage { activity ->
        Prefs.putString(Keys.CROWN_LEGACY_PROFILE, "oppo")
        val list = activity.findViewById<RotaryRecyclerView>(R.id.recyclerView)
        val requests = mutableListOf<Int>()
        activity.setOnLoadMoreListener { requests.add(it) }
        activity.setAdapter(rows(1))
        activity.setRefreshing(false)
        idle()
        assertTrue("列表有焦点且布局稳定", list.canRequestRotaryPage())
        list.alpha = 0f
        assertTrue(turn(activity, -1f))
        list.alpha = 1f
        assertTrue(turn(activity, 1f))
        assertTrue(requests.isEmpty())
        assertTrue(turn(activity, -1f))
        assertTrue(turn(activity, -1f))
        assertEquals(listOf(2), requests)
        activity.bottom = true
        activity.setRefreshing(false)
        idle()
        turn(activity, -1f)
        assertEquals(listOf(2), requests)
    }

    private fun reading(activity: Activity): ScrollView {
        val scroll = RotaryScrollView(activity)
        scroll.addView(View(activity).apply { minimumHeight = 2400 }, FrameLayout.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        idle()
        assertTrue(scroll.hasWindowFocus())
        assertTrue(scroll.canScrollVertically(1))
        return scroll
    }

    @Test fun oneTurnOneMoveAndNoTailAfterReversal() = withPage { activity ->
        val scroll = reading(activity)
        val key = RotaryScrollHelper.RotaryPage.GENERAL.prefKey()
        Prefs.putInt(key, 50)
        assertTrue(turn(activity, -1f))
        val half = scroll.scrollY
        assertTrue(half > 0)
        Prefs.putInt(key, 100)
        assertTrue(turn(activity, -1f))
        val full = scroll.scrollY - half
        assertEquals((half * 2).toFloat(), full.toFloat(), 1f)
        assertTrue(turn(activity, 1f))
        assertEquals(half, scroll.scrollY)
        idle(1200)
        assertEquals(half, scroll.scrollY)
        Prefs.putInt(key, 0)
        assertTrue(turn(activity, -1f))
        assertEquals(half, scroll.scrollY)
    }

    @Test fun edgeTicksOnceAndMutedTurnsStillScroll() = withPage { activity ->
        val feedback = mutableListOf<Int>()
        val list = object : ScrollView(activity) {
            override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                feedback += feedbackConstant
                return true
            }
        }
        list.isHapticFeedbackEnabled = true
        list.addView(View(activity).apply { minimumHeight = 2400 }, FrameLayout.LayoutParams(-1, -2))
        activity.setContentView(list)
        idle()
        assertTrue(turn(activity, 1f))
        idle(700)
        assertTrue(turn(activity, 1f))
        val edge = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT
            else HapticFeedbackConstants.VIRTUAL_KEY
        assertEquals(listOf(edge), feedback)
        assertTrue(turn(activity, -1f))
        val tick = when {
            Build.VERSION.SDK_INT >= 34 -> HapticFeedbackConstants.SEGMENT_TICK
            Build.VERSION.SDK_INT >= 21 -> HapticFeedbackConstants.CLOCK_TICK
            else -> HapticFeedbackConstants.VIRTUAL_KEY
        }
        assertEquals(listOf(edge, tick), feedback)
        val previous = list.scrollY
        idle(800)
        Prefs.putBoolean(Keys.CROWN_HAPTICS, false)
        assertTrue(turn(activity, -2f))
        assertTrue(list.scrollY > previous)
        assertEquals(2, feedback.size)
    }

    @Test @Config(sdk = [30, 34])
    fun oww211MouseAxisRespectsSensitivityAndLeavesExternalMouseAlone() = withPage { activity ->
        ShadowBuild.setBrand("OPPO")
        ShadowBuild.setModel("OWW211")
        val scroll = object : ScrollView(activity) {
            var nativeEvents = 0
            override fun onGenericMotionEvent(event: MotionEvent): Boolean {
                nativeEvents++
                return true
            }
        }
        scroll.addView(View(activity).apply { minimumHeight = 2400 }, FrameLayout.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        idle()
        fun wheel(device: Int, value: Float = -1f) =
            turn(activity, value, InputDevice.SOURCE_MOUSE, device, MotionEvent.AXIS_VSCROLL)
        val key = RotaryScrollHelper.RotaryPage.GENERAL.prefKey()
        Prefs.putInt(key, 25)
        assertTrue(wheel(12))
        val low = scroll.scrollY
        assertTrue("内置轮没有滚动，系统分发次数 ${scroll.nativeEvents}", low > 0)
        Prefs.putInt(key, 100)
        assertTrue(wheel(12))
        val high = scroll.scrollY - low
        println("API ${Build.VERSION.SDK_INT} OWW211 模拟输入，25% 为 ${low}px，100% 为 ${high}px")
        assertEquals((low * 4).toFloat(), high.toFloat(), 3f)
        // 合并上报的大幅度也必须先限幅后乘灵敏度，不能让各档都跳满一屏。
        val start = scroll.scrollY
        Prefs.putInt(key, 25)
        assertTrue(wheel(12, -16f))
        val coarse = scroll.scrollY - start
        Prefs.putInt(key, 100)
        assertTrue(wheel(12, -16f))
        val fast = scroll.scrollY - start - coarse
        assertTrue(coarse > low && fast < scroll.height)
        assertEquals((coarse * 4).toFloat(), fast.toFloat(), 3f)
        assertEquals(0, scroll.nativeEvents)
        val before = scroll.scrollY
        assertTrue(wheel(13))
        assertEquals("普通鼠标只进入系统分发一次", 1, scroll.nativeEvents)
        ShadowBuild.setModel("OWW261")
        assertTrue(wheel(12))
        assertEquals("未验证的设备名交还系统", 2, scroll.nativeEvents)
        assertEquals(before, scroll.scrollY)
        assertTrue(wheel(14))
        assertTrue(scroll.scrollY > before)
        assertEquals(2, scroll.nativeEvents)
        Prefs.putString(Keys.CROWN_MODE, "SYSTEM")
        assertTrue(wheel(14))
        assertEquals("系统优先时仍然只有一次", 3, scroll.nativeEvents)

        // #953 同为鼠标式 VSCROLL，OWW251 的型号本身不能证明滚轮来自表冠。
        ShadowBuild.setModel("OWW251")
        Prefs.putString(Keys.CROWN_MODE, "MANUAL")
        Prefs.putString(Keys.CROWN_BASE, "oppo")
        val start251 = scroll.scrollY
        for (device in listOf(12, 13, 15)) assertTrue(wheel(device))
        assertEquals("普通内置轮和两种外设均只走系统一次", 6, scroll.nativeEvents)
        assertEquals(start251, scroll.scrollY)
        assertTrue(wheel(14))
        assertTrue("明确命名的内置表冠应生效", scroll.scrollY > start251)
        assertEquals(6, scroll.nativeEvents)
    }

    @Test @Config(sdk = [27, 34])
    fun commentsNeverReverseOrMoveOnFocusAndRespectZero() = checkComments()

    @Test @Config(sdk = [34], qualifiers = "w240dp-h240dp-round-mdpi")
    fun roundSamsungCommentsWithCompatibilityOff() {
        Prefs.putBoolean(Keys.UI_ROUND, true)
        Prefs.putString(Keys.CROWN_MODE, "MANUAL")
        Prefs.putString(Keys.CROWN_BASE, "samsung")
        Prefs.putBoolean(Keys.CROWN_COMPAT, false)
        checkComments()
    }

    @Test @Config(sdk = [27, 34])
    fun nativeCommentsHaveNoExtraScrollAfterFocus() {
        Prefs.putString(Keys.CROWN_MODE, "SYSTEM")
        checkComments(system = true)
    }

    private fun checkComments(system: Boolean = false) = withPage { activity ->
        val list = activity.findViewById<RotaryRecyclerView>(R.id.recyclerView)
        val replies = ArrayList((0 until 32).map { n -> Reply().apply {
            rpid = n + 1L
            oid = 1L
            message = if (n % 3 == 0) "短评论 $n" else "不同高度的评论 ".repeat(if (n % 3 == 1) 18 else 6)
            pubTime = "刚刚"
            sender = UserInfo(n + 1L, "用户 $n", "", "", 0, 0, 1, false, "", 0, "", 0)
            voteId = -1
        } })
        list.preserveReadingPositionOnRotary = true
        list.layoutManager = CustomLinearManager(activity)
        list.itemAnimator = null
        list.isFocusableInTouchMode = true
        activity.setAdapter(ReplyAdapter(activity, replies, 1L, 0L, 0L, 1, 3, 1))
        activity.setRefreshing(false)
        idle()
        if (system) {
            assertTrue(list.requestPageReadingFocus())
            idle()
        }
        val moves = mutableListOf<Int>()
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0) moves.add(dy)
            }
        })
        Prefs.putInt(Keys.UI_ROTATORY_SENSITIVITY_GENERAL, 0)
        Prefs.putInt(Keys.UI_ROTATORY_SENSITIVITY_COMMENT, 50)
        // RecyclerView 的原生滚动可能移动后仍返回 false，按 onScrolled 验证实际次数。
        fun rotate(axis: Float) {
            val handled = turn(activity, axis)
            if (!system) assertTrue(handled)
        }
        repeat(8) { rotate(-1f); idle(30) }
        assertEquals(8, moves.size)
        assertTrue(moves.all { it > 0 })
        moves.clear()
        assertTrue(list.requestPageReadingFocus())
        idle(600)
        assertTrue("补焦不应滚动 $moves", moves.isEmpty())
        repeat(4) { rotate(1f); idle(60) }
        assertEquals(4, moves.size)
        assertTrue(moves.all { it < 0 })
        moves.clear()
        if (system) {
            idle(600)
            assertTrue("系统滚动后不应再由控件补滚", moves.isEmpty())
            return@withPage
        }
        Prefs.putInt(Keys.UI_ROTATORY_SENSITIVITY_COMMENT, 0)
        assertTrue(turn(activity, -1f))
        idle(600)
        assertTrue(moves.isEmpty())
    }

    @Test @Config(sdk = [27, 34])
    fun menuTakesOneStepAndTouchClearsCarry() = withPage { activity ->
        val menu = reading(activity) as RotaryScrollView
        var steps = 0
        menu.rotaryStepHandler = { direction ->
            steps += direction
            menu.scrollBy(0, direction * 30)
            true
        }
        fun touch(action: Int) {
            val t = SystemClock.uptimeMillis()
            val e = MotionEvent.obtain(t, t, action, 60f, 65f, 0)
            try { activity.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        assertTrue(turn(activity, -.6f))
        touch(MotionEvent.ACTION_DOWN)
        assertTrue(turn(activity, -2f))
        touch(MotionEvent.ACTION_CANCEL)
        assertTrue(turn(activity, -.6f))
        assertEquals(0, steps)
        assertTrue(turn(activity, -.45f))
        assertEquals(1, steps)
        assertTrue(turn(activity, -16f))
        assertEquals(1, steps)
        assertTrue(turn(activity, 1f))
        assertEquals(0, steps)
        assertEquals(0, menu.scrollY)
    }

    @Test @Config(sdk = [34], qualifiers = "w240dp-h240dp-round-mdpi")
    fun roundMenuCentersOneRealRowAndHonoursReversal() {
        Prefs.putString(Keys.UI_STYLE, UiStyle.M3)
        Prefs.putString(Keys.MENU_STYLE, MenuStyle.FOCUS)
        Prefs.putBoolean(Keys.UI_ROUND, true)
        val controller = Robolectric.buildActivity(MenuActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BiliClient)
        controller.setup()
        controller.windowFocusChanged(true)
        val menu = activity.findViewById<RotaryScrollView>(R.id.menu_scroll)
        val rows = activity.findViewById<ViewGroup>(R.id.menu_layout)
        fun centeredRow(): Int {
            val center = menu.scrollY + menu.height / 2 - menu.paddingTop
            return (0 until rows.childCount).single {
                val row = rows.getChildAt(it)
                row.isShown && kotlin.math.abs(row.top + row.height / 2 - center) <= 1
            }
        }
        try {
            idle()
            assertNotNull(menu.rotaryStepHandler)
            val first = centeredRow()
            assertTrue(turn(activity, -16f))
            assertEquals(first + 1, centeredRow())
            assertTrue(turn(activity, -1f))
            assertEquals("同一串输入不应连续跳行", first + 1, centeredRow())
            Prefs.putBoolean(Keys.CROWN_REVERSE, true)
            assertTrue(turn(activity, -1f))
            assertEquals(first, centeredRow())
            idle(250)
            assertTrue(turn(activity, -1f))
            assertEquals("首项不能往回绕到末项", first, centeredRow())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test @Config(sdk = [27, 34])
    fun blurAndLockDiscardPartialSteps() = withPage { activity ->
        val menu = reading(activity) as RotaryScrollView
        menu.rotaryStepHandler = { direction -> menu.scrollBy(0, 30 * direction); true }
        val root = Shadow.extract<ShadowViewRootImpl>(menu.rootView.parent)
        val lock = Shadows.shadowOf(activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager)
        try {
            val start = SystemClock.uptimeMillis()
            assertTrue(turn(activity, -.6f))
            root.callWindowFocusChanged(false)
            idle(15)
            assertFalse(menu.hasWindowFocus())
            root.callWindowFocusChanged(true)
            idle(15)
            assertTrue(menu.hasWindowFocus())
            assertTrue("不能用静默超时替代失焦重置", SystemClock.uptimeMillis() - start < CrownMotion.IDLE_MS)
            assertTrue(turn(activity, -.6f))
            assertEquals("失焦前的余量不能带到恢复后的第一格", 0, menu.scrollY)
            lock.setKeyguardLocked(true)
            assertTrue(turn(activity, -2f))
            assertEquals(0, menu.scrollY)
            lock.setKeyguardLocked(false)
            assertTrue(turn(activity, -.6f))
            assertEquals("锁屏前的半格不能累积", 0, menu.scrollY)
            assertTrue(turn(activity, -.45f))
            assertEquals(30, menu.scrollY)
        } finally {
            lock.setKeyguardLocked(false)
        }
    }

    @Test @Config(sdk = [34], shadows = [OfflineCrownFeed::class],
        instrumentedPackages = ["com.RobinNotBad.BiliClient.api"])
    fun dynamicActivityLoadsOnePageThenStopsAtEnd() {
        assertTrue("必须先挂载离线数据源", Shadow.extract<Any>(DynamicApi()) is OfflineCrownFeed)
        Prefs.putString(Keys.CROWN_LEGACY_PROFILE, "xiaomi")
        val controller = Robolectric.buildActivity(DynamicActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BiliClient)
        controller.setup()
        controller.windowFocusChanged(true)
        val list = activity.findViewById<RotaryRecyclerView>(R.id.recyclerView)
        fun waitForCount(count: Int) {
            repeat(300) {
                idle(30)
                if (list.adapter?.itemCount == count && !list.hasPendingAdapterUpdates()) return
                Thread.sleep(10)
            }
            fail("未等到 $count 行，实际 ${list.adapter?.itemCount}，请求 ${OfflineCrownFeed.offsets}")
        }
        try {
            waitForCount(6)
            assertFalse(activity.bottom)
            repeat(30) { assertTrue(turn(activity, -1f)); idle(20) }
            assertFalse(list.canScrollVertically(1))
            assertTrue("未请求第二页", OfflineCrownFeed.loading.await(3, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(listOf(0L, 42L), OfflineCrownFeed.offsets.toList())
            assertEquals(6, list.adapter!!.itemCount)
            OfflineCrownFeed.nextPage.countDown()
            waitForCount(11)
            assertTrue(activity.bottom)
            repeat(30) { assertTrue(turn(activity, -1f)); idle(20) }
            assertFalse(list.canScrollVertically(1))
            assertEquals("加载中和末页都不能重复请求", listOf(0L, 42L), OfflineCrownFeed.offsets.toList())
        } finally {
            OfflineCrownFeed.nextPage.countDown()
            controller.pause().stop().destroy()
        }
    }

    @Test @Config(sdk = [27, 34])
    fun longListUsesExistingLoadGateForAllPresets() = withPage { activity ->
        val list = activity.findViewById<RotaryRecyclerView>(R.id.recyclerView)
        val loads = mutableListOf<Int>()
        activity.setOnLoadMoreListener { loads.add(it) }
        activity.setAdapter(rows(25))
        activity.setRefreshing(false)
        idle()
        for ((i, profile) in CrownProfile.entries.withIndex()) {
            Prefs.putString(Keys.CROWN_LEGACY_PROFILE, profile.key)
            list.scrollToPosition(0)
            idle()
            val expected = i + 1
            repeat(35) {
                assertTrue(turn(activity, -1f))
                idle(20)
            }
            assertFalse(list.canScrollVertically(1))
            assertEquals(profile.key, expected, loads.size)
            assertEquals(expected + 1, loads.last())
            activity.setRefreshing(false)
            idle()
        }
    }

    @Test @Config(sdk = [27, 34])
    fun editorAndAdjacentPagerStayStillAtBoundary() = withPage { activity ->
        val pages = listOf(RotaryScrollView(activity), RotaryScrollView(activity))
        val field = EditText(activity).apply { setSingleLine(true) }
        pages[0].addView(View(activity).apply { minimumHeight = 1600 }, FrameLayout.LayoutParams(-1, -2))
        pages[1].addView(field, FrameLayout.LayoutParams(-1, 90))
        val pager = ViewPager(activity)
        pager.adapter = object : PagerAdapter() {
            override fun getCount() = pages.size
            override fun isViewFromObject(view: View, item: Any) = view === item
            override fun instantiateItem(container: ViewGroup, position: Int): Any =
                pages[position].also { container.addView(it) }
            override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
                container.removeView(item as View)
            }
        }
        activity.setContentView(pager)
        idle()
        assertTrue(turn(activity, -1f))
        val offset = pages[0].scrollY
        assertTrue(offset > 0)
        pager.setCurrentItem(1, false)
        idle()
        assertTrue(field.requestFocus())
        turn(activity, -1f)
        assertTrue(field.hasFocus())
        assertEquals(offset, pages[0].scrollY)
        field.isFocusable = false
        idle()
        assertTrue(turn(activity, -1f))
        assertEquals(offset, pages[0].scrollY)
        pager.setCurrentItem(0, false)
        idle()
        assertTrue(turn(activity, 1f))
        assertEquals(0, pages[0].scrollY)
    }

    /** 空卡片不解析播放地址。保留外壳、竖向换条、预加载页面和切页动画。 */
    @Test @Config(sdk = [34])
    fun shortVideoStaysOnTheCurrentSettledPage() {
        val controller = Robolectric.buildActivity(ShortVideoPlayerActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BiliClient)
        controller.create()
        val shell = activity.findViewById<ViewPager>(R.id.pager)
        val adapter = shell.adapter as ShortVideoShellAdapter
        val feed = adapter.getItem(0)
        val type = ShortVideoFeedSource::class.java
        val offline = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            when {
                method.name == "getItemCount" -> 3
                method.returnType == Boolean::class.javaPrimitiveType -> false
                method.returnType == Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }
        ReflectionHelpers.setField(feed, "feedSource", offline)
        controller.start().resume().visible()
        controller.windowFocusChanged(true)
        idle(500)
        val videos = feed.requireView().findViewById<ViewPager2>(R.id.viewPager)
        try {
            assertEquals(0, videos.currentItem)
            assertTrue(turn(activity, -8f))
            assertTrue(turn(activity, -8f))
            idle(900)
            assertEquals(1, videos.currentItem)
            Prefs.putBoolean(Keys.CROWN_SHORT_VIDEO, false)
            assertTrue(turn(activity, -1f))
            assertEquals(1, videos.currentItem)
            Prefs.putBoolean(Keys.CROWN_SHORT_VIDEO, true)
            val panels = (1..2).map { page ->
                val root = adapter.pageView(page) as ViewGroup
                RotaryScrollView(activity).apply {
                    addView(View(activity).apply { minimumHeight = 1800 })
                    root.addView(this, ViewGroup.LayoutParams(-1, -1))
                }
            }
            shell.setCurrentItem(1, true)
            assertTrue(turn(activity, -1f))
            // 经典 ViewPager 在绘制阶段推进动画，离线环境要显式驱动绘制时钟。
            repeat(45) { idle(20); shell.computeScroll() }
            idle()
            assertEquals("横向详情页未到位", shell.width, shell.scrollX)
            assertTrue(panels.all { it.scrollY == 0 })
            assertTrue("详情内容不可见", CrownTargets.visible(panels[0]))
            assertTrue("详情页没有滚动空间", panels[0].canScrollVertically(1))
            assertTrue(turn(activity, -1f))
            val detail = panels[0].scrollY
            assertTrue("已到位的详情页应滚动", detail > 0)
            assertEquals(0, panels[1].scrollY)
            shell.setCurrentItem(2, false)
            idle()
            Prefs.putInt(Keys.UI_ROTATORY_SENSITIVITY_COMMENT, 0)
            assertTrue(turn(activity, -1f))
            assertEquals(0, panels[1].scrollY)
            Prefs.putInt(Keys.UI_ROTATORY_SENSITIVITY_COMMENT, 100)
            assertTrue(turn(activity, -1f))
            assertTrue(panels[1].scrollY > 0)
            assertEquals(detail, panels[0].scrollY)
            assertEquals(1, videos.currentItem)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** 挂载真实播放窗口和缩放控件，跳过解码器启动。此处测输入和几何，不测媒体播放。 */
    @Test @Config(sdk = [34])
    fun videoZoomRespectsLockCardDirectionAndPreference() {
        ShadowBuild.setBrand("Xiaomi")
        ShadowBuild.setDevice("axolotlte")
        Prefs.putString(Keys.CROWN_LEGACY_PROFILE, "xiaomi")
        Prefs.putBoolean(Keys.CROWN_VIDEO_ZOOM, false)
        val controller = Robolectric.buildActivity(PlayerActivity::class.java)
        val player = controller.get()
        player.setTheme(R.style.Theme_BiliClient)
        player.layout_video = RelativeLayout(player)
        player.layout_card_bg = RelativeLayout(player).apply { visibility = View.GONE }
        val card = RotaryScrollView(player).apply {
            addView(View(player).apply { minimumHeight = 1600 }, FrameLayout.LayoutParams(-1, -2))
        }
        player.layout_card_bg.addView(card, RelativeLayout.LayoutParams(-1, -1))
        player.setContentView(FrameLayout(player).apply {
            addView(player.layout_video)
            addView(player.layout_card_bg)
        })
        controller.visible()
        controller.windowFocusChanged(true)
        idle()
        Prefs.putBoolean(Keys.PLAYER_SCALE, true)
        Prefs.putFloat(Keys.CROWN_VIDEO_STEP, 1.25f)
        try {
            // #958 旧小米预设的默认值不能盖过用户显式关闭的表冠视频缩放。
            assertEquals(CrownProfile.XIAOMI, CrownPreferences.load(CrownProfile.GENERIC).base)
            assertTrue(turn(player, -1f))
            assertEquals("旧设置关闭时第一格也不得缩放", 1f, player.layout_video.scaleX, .001f)
            Prefs.putBoolean(Keys.CROWN_VIDEO_ZOOM, true)
            idle(300)
            assertTrue(turn(player, -1f))
            assertEquals(1.25f, player.layout_video.scaleX, .001f)
            player.lockPhase = PlayerLockPolicy.Phase.LOCKED_HIDDEN
            idle(300)
            assertTrue(turn(player, -1f))
            assertEquals(1.25f, player.layout_video.scaleX, .001f)
            player.lockPhase = PlayerLockPolicy.Phase.UNLOCKED
            player.layout_card_bg.visibility = View.VISIBLE
            idle()
            assertTrue(turn(player, -1f))
            assertTrue(card.scrollY > 0)
            assertEquals(1.25f, player.layout_video.scaleX, .001f)
            player.layout_card_bg.visibility = View.GONE
            Prefs.putBoolean(Keys.CROWN_ZOOM_REVERSE, false)
            assertTrue(turn(player, -1f))
            assertEquals(1f, player.layout_video.scaleX, .001f)
            Prefs.putBoolean(Keys.CROWN_VIDEO_ZOOM, false)
            idle(300)
            assertTrue(turn(player, 1f))
            assertEquals(1f, player.layout_video.scaleX, .001f)
            player.layout_control = RelativeLayout(player)
            player.setVideoGestures()
            pinchVideo(player)
            val manual = player.layout_video.scaleX
            assertTrue("只关闭表冠缩放时，双指仍能放大", manual > 1f)
            idle(300)
            assertTrue(turn(player, -1f))
            assertEquals("表冠不得改动手动倍率", manual, player.layout_video.scaleX, .001f)
        } finally {
            player.windowManager.removeViewImmediate(player.window.decorView)
        }
    }

    /** 将双指按下、拉开和松手交给播放器窗口，由手势层计算缩放比例。 */
    private fun pinchVideo(player: PlayerActivity) {
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, vararg xs: Float) {
            idle(16)
            val ev = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, xs.size,
                Array(xs.size) { i -> MotionEvent.PointerProperties().apply {
                    id = i
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                } },
                Array(xs.size) { i -> MotionEvent.PointerCoords().apply {
                    x = xs[i]
                    y = 100f
                    pressure = 1f
                } }, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { player.dispatchTouchEvent(ev) } finally { ev.recycle() }
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        touch(MotionEvent.ACTION_DOWN, 80f)
        touch(MotionEvent.ACTION_POINTER_DOWN or second, 80f, 120f)
        touch(MotionEvent.ACTION_MOVE, 60f, 140f)
        touch(MotionEvent.ACTION_MOVE, 40f, 160f)
        touch(MotionEvent.ACTION_POINTER_UP or second, 40f, 160f)
        touch(MotionEvent.ACTION_UP, 40f)
    }

    @Test @Config(sdk = [34])
    fun audioOnlyAdjustsVolumeOnUnlockedConsole() {
        val controller = Robolectric.buildActivity(AudioPlayerActivity::class.java)
        val audio = controller.get()
        audio.setTheme(R.style.Theme_BiliClient)
        controller.setup()
        controller.windowFocusChanged(true)
        val pager = audio.findViewById<ViewPager2>(R.id.audio_pager)
        val service = audio.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        service.setStreamVolume(stream, 4, 0)
        val initial = service.getStreamVolume(stream)
        try {
            for (page in listOf(0, 2)) {
                pager.setCurrentItem(page, false)
                idle()
                assertTrue(turn(audio, -1f))
                assertEquals(initial, service.getStreamVolume(stream))
                val id = if (page == 0) R.id.audio_queue_recycler else R.id.audio_lyric_recycler
                val list = audio.findViewById<RotaryRecyclerView>(id)
                list.visibility = View.VISIBLE
                list.adapter = rows(30)
                idle()
                assertTrue(turn(audio, -1f))
                assertTrue("第 $page 页应滚动当前列表", list.computeVerticalScrollOffset() > 0)
                assertEquals(initial, service.getStreamVolume(stream))
                if (page == 2) {
                    val lyrics = ReflectionHelpers.getField<Any>(audio, "lyricHolder")
                    fun following() = ReflectionHelpers.callInstanceMethod<Boolean>(lyrics, "isFollowingActiveLine")
                    assertFalse("手动翻词后不能被下一句拉回", following())
                    idle(1600)
                    assertTrue(turn(audio, -1f))
                    idle(550)
                    assertFalse("继续转动应重新计算两秒", following())
                    idle(1500)
                    assertTrue(following())
                    list.scrollToPosition(0)
                    idle()
                    assertTrue(turn(audio, 1f))
                    assertTrue("在首行没移动时仍应跟行", following())
                    Prefs.putString(Keys.CROWN_MODE, CrownMode.SYSTEM.name)
                    assertTrue(turn(audio, -1f))
                    assertTrue(list.computeVerticalScrollOffset() > 0)
                    assertFalse("系统原生滚动歌词也应暂停跟行", following())
                    Prefs.putString(Keys.CROWN_MODE, CrownMode.AUTO.name)
                    assertEquals(initial, service.getStreamVolume(stream))
                }
            }
            pager.setCurrentItem(1, false)
            idle()
            Prefs.putBoolean(Keys.AUDIO_CROWN_VOLUME, false)
            assertTrue(turn(audio, 1f))
            assertEquals(initial, service.getStreamVolume(stream))
            Prefs.putBoolean(Keys.AUDIO_CROWN_VOLUME, true)
            assertTrue(turn(audio, 1f))
            assertEquals(initial + 1, service.getStreamVolume(stream))
            ReflectionHelpers.setField(audio, "touchLocked", true)
            assertTrue(turn(audio, -1f))
            assertEquals(initial + 1, service.getStreamVolume(stream))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test @Config(sdk = [34])
    fun tutorialStepsAreCappedAndNeverWrapAround() {
        val intent = Intent(RuntimeEnvironment.getApplication(), TutorialPagerActivity::class.java)
            .putStringArrayListExtra("ids", arrayListOf("video_main"))
        val controller = Robolectric.buildActivity(TutorialPagerActivity::class.java, intent)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BiliClient)
        controller.setup()
        controller.windowFocusChanged(true)
        idle()
        try {
            val pager = activity.findViewById<ViewPager2>(R.id.tutorial_pager)
            assertTrue(turn(activity, 1f))
            assertEquals(0, pager.currentItem)
            assertTrue(turn(activity, -.4f))
            assertEquals(0, pager.currentItem)
            assertTrue(turn(activity, -.7f))
            assertEquals(1, pager.currentItem)
            idle(800)
            assertTrue(turn(activity, -16f))
            assertEquals(2, pager.currentItem)
            idle(800)
            assertTrue(turn(activity, 1f))
            assertEquals(1, pager.currentItem)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test @Config(sdk = [34])
    fun imageWindowScalesOnceAndHonoursReversal() {
        val app = RuntimeEnvironment.getApplication()
        val local = File.createTempFile("rotary", ".png", app.cacheDir)
        // 使用项目内已有的 PNG，避免旧图形模拟层的压缩占位数据。
        app.resources.openRawResource(R.mipmap.article_placeholder).use { input ->
            local.outputStream().use { input.copyTo(it) }
        }
        val intent = Intent(app, ImageViewerActivity::class.java)
            .putStringArrayListExtra("imageList", arrayListOf(local.absolutePath))
        val controller = Robolectric.buildActivity(ImageViewerActivity::class.java, intent)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BiliClient)
        controller.setup()
        controller.windowFocusChanged(true)
        fun photo(view: View): PhotoView? {
            if (view is PhotoView && view.isShown && view.drawable != null && view.width > 0) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) photo(view.getChildAt(i))?.let { return it }
            return null
        }
        try {
            Prefs.putBoolean(Keys.CROWN_IMAGE_ZOOM, true)
            Prefs.putFloat(Keys.CROWN_IMAGE_STEP, 1.25f)
            val decor = activity.window.decorView
            for (n in 1..500) {
                idle(50)
                if (photo(decor) != null) break
                // Glide 在实际工作线程探测文件，单独推进主线程的虚拟时钟不会等待解码。
                Thread.sleep(10)
            }
            val view = requireNotNull(photo(decor)) {
                "本地图片未加载 " + org.robolectric.shadows.ShadowLog.getLogs()
                    .filter { it.tag.contains("Glide") || it.tag.contains("image-viewer") }.takeLast(3)
            }
            val initial = view.scale
            assertTrue(turn(activity, -1f))
            assertEquals(initial * 1.25f, view.scale, .001f)
            idle(300)
            Prefs.putBoolean(Keys.CROWN_ZOOM_REVERSE, false)
            assertTrue(turn(activity, -1f))
            assertEquals(initial, view.scale, .001f)
            Prefs.putBoolean(Keys.CROWN_IMAGE_ZOOM, false)
            idle(300)
            assertTrue(turn(activity, 1f))
            assertEquals(initial, view.scale, .001f)
        } finally {
            controller.pause().stop().destroy()
            local.delete()
        }
    }

    // 小圆屏需要按 Android 的实际中文字体度量验证读数和操作栏。旧绘制替身使用固定字高。
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test @Config(sdk = [34], qualifiers = "w180dp-h180dp-round-mdpi")
    fun tinyRoundStrictGuide() = guide(round = true)

    @Test @Config(sdk = [27])
    fun rectangularGuide() = guide(round = false)

    private fun guide(round: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        Prefs.sharedPreferences.edit().putBoolean(Keys.UI_ROUND, round)
            .putString(Keys.UI_STYLE, if (round) UiStyle.STRICT else UiStyle.M3)
            .putFloat("ui_rotatory_comment", .7f)
            .putString(Keys.CROWN_LEGACY_PROFILE, "samsung").commit()
        if (!round) Prefs.putBoolean(Keys.CROWN_ZOOM_REVERSE, false)
        val intent = Intent(app, SettingGroupActivity::class.java).putExtra("group_type", "watch_input")
        val controller = Robolectric.buildActivity(SettingGroupActivity::class.java, intent)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BiliClient)
        controller.setup()
        controller.windowFocusChanged(true)
        idle()
        val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
        val rows = (list.adapter as SettingsAdapter).list
        fun clickSetting(key: String) {
            val position = rows.indexOfFirst { it.id == key }
            assertTrue(key, position >= 0)
            list.scrollToPosition(position)
            idle()
            val row = requireNotNull(list.findViewHolderForAdapterPosition(position)) { key }.itemView
            assertTrue(row.isShown && row.width > 0 && row.height > 0)
            assertTrue(row.performClick())
            idle()
        }
        fun dialog(): Dialog {
            val dialog = requireNotNull(ShadowDialog.getLatestDialog())
            assertTrue(dialog.isShowing)
            val root = dialog.window!!.decorView
            if (!root.hasWindowFocus()) {
                Shadow.extract<ShadowViewRootImpl>(root.parent).callWindowFocusChanged(true)
                idle(20)
            }
            assertTrue("弹窗应该有焦点", root.hasWindowFocus())
            return dialog
        }
        fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup)
            (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
        fun texts() = views(dialog().window!!.decorView).filterIsInstance<TextView>().filter { it.isShown }
        fun click(id: Int) {
            val label = activity.getString(id)
            val text = texts().firstOrNull { it.text.toString() == label }
                ?: error("找不到 $label，现有 " + texts().map { it.text })
            val view = generateSequence<View>(text) { it.parent as? View }.first { it.isClickable }
            assertTrue("$label 无点击区域", view.width > 0 && view.height > 0)
            text.requestRectangleOnScreen(Rect(0, 0, text.width, text.height), true)
            idle(50)
            assertTrue("$label 被弹窗裁掉", text.getGlobalVisibleRect(Rect()))
            assertTrue(view.performClick())
            idle()
        }
        try {
            assertEquals(1, rows.count { it.id == Keys.CROWN_MODE })
            assertEquals(1, rows.count { it.id == Keys.CROWN_HAPTICS })
            assertEquals(1, rows.count { it.id == Keys.CROWN_ZOOM_REVERSE })
            val position = rows.indexOfFirst { it.id == Keys.CROWN_ZOOM_REVERSE }
            list.scrollToPosition(position)
            idle()
            val option = requireNotNull(list.findViewHolderForAdapterPosition(position))
                .itemView.findViewById<CompoundButton>(R.id.setting_switch)
            assertEquals("新安装默认反转，已关闭的设置应保留", round, option.isChecked)
            if (round) {
                assertTrue(option.isEnabled && option.isClickable)
                // CompoundButton 在调用 View.performClick() 前切换选中状态，只有 checked 监听时返回值可以为 false。
                option.performClick()
                assertFalse(option.isChecked)
            }
            assertFalse(Prefs.getBoolean(Keys.CROWN_ZOOM_REVERSE, true))
            val before = Prefs.sharedPreferences.all.filterKeys { it.startsWith("ui_rotatory_") }
            clickSetting(Keys.CROWN_MODE)
            click(R.string.rotary_plan_manual)
            click(R.string.rotary_profile_xiaomi)
            val trial = dialog()
            val scroll = requireNotNull(trial.findViewById<ScrollView>(R.id.terminal_dialog_scroll))
            val background = list.computeVerticalScrollOffset()
            assertTrue(turn(trial, -1f))
            assertTrue("试滚列表未移动", scroll.scrollY > 0)
            val measured = activity.getString(R.string.rotary_trial_px, scroll.scrollY)
            assertTrue("试滚应报告实际位移", texts().any { it.text.contains(measured) })
            val status = requireNotNull(trial.findViewById<TextView>(R.id.terminal_dialog_title))
            val visible = Rect()
            assertTrue("位移应固定可见，标题高 ${status.height}，滚动区高 ${scroll.height}",
                status.getGlobalVisibleRect(visible))
            assertEquals(status.height, visible.height())
            assertEquals(measured, status.text.toString())
            if (round) {
                for (label in listOf(R.string.rotary_trial_speed, R.string.rotary_next)) {
                    val action = texts().single { it.text.toString() == activity.getString(label) }
                    assertEquals(1, action.lineCount)
                    assertTrue(action.getGlobalVisibleRect(visible))
                    assertTrue("按钮触控区应完整保留", visible.height() >=
                        activity.resources.getDimensionPixelSize(R.dimen.touch_min))
                }
            }
            assertEquals(background, list.computeVerticalScrollOffset())
            trial.cancel()
            idle()
            assertEquals(before, Prefs.sharedPreferences.all.filterKeys { it.startsWith("ui_rotatory_") })
            controller.windowFocusChanged(true)
            assertTrue(turn(activity, -1f))
            assertTrue("弹窗退出后设置列表应重新接收表冠", list.computeVerticalScrollOffset() > background)
            clickSetting(Keys.CROWN_CALIBRATION)
            click(R.string.rotary_calibrate_start)
            assertTrue(turn(dialog(), -8f))
            click(R.string.rotary_retry)
            val slow = dialog()
            assertTrue(texts().any { it.text.contains(activity.getString(R.string.rotary_progress, 0)) })
            if (round) {
                val guide = texts().single { it.text.contains(activity.getString(R.string.rotary_slow_help)) }
                assertTrue(guide.getGlobalVisibleRect(visible))
                assertEquals("慢转说明应完整可见", guide.height, visible.height())
            }
            click(R.string.rotary_next)
            assertSame(slow, dialog())
            repeat(3) {
                assertTrue(turn(slow, -2f))
                idle(180)
            }
            assertTrue(texts().any { it.text.contains(activity.getString(R.string.rotary_ready)) })
            click(R.string.rotary_next)
            assertTrue(turn(dialog(), -2f, device = 7))
            assertTrue(texts().any { it.text.contains(activity.getString(R.string.rotary_changed)) })
            click(R.string.rotary_retry)
            assertTrue("更换来源后应重新慢转", texts().any {
                it.text.contains(activity.getString(R.string.rotary_slow_title))
            })
            repeat(3) { assertTrue(turn(dialog(), -2f)); idle(180) }
            click(R.string.rotary_next)
            assertTrue(turn(dialog(), -8f))
            click(R.string.rotary_retry)
            val fast = dialog()
            assertTrue(texts().any { it.text.contains(activity.getString(R.string.rotary_progress, 0)) })
            repeat(3) { assertTrue(turn(fast, -2f)); idle(40) }
            click(R.string.rotary_next)
            assertEquals(before, Prefs.sharedPreferences.all.filterKeys { it.startsWith("ui_rotatory_") })
            click(R.string.rotary_next)
            click(R.string.rotary_apply)
            val applied = CrownPreferences.load(CrownProfile.GENERIC)
            assertEquals(CrownMode.CUSTOM, applied.mode)
            assertEquals(CrownProfile.SAMSUNG, applied.base)
            assertEquals(.5f, applied.calibration, .001f)
            assertEquals(70, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.COMMENT))
            assertFalse(Prefs.getBoolean(Keys.CROWN_ZOOM_REVERSE, true))
        } finally {
            ShadowDialog.getLatestDialog()?.dismiss()
            controller.pause().stop().destroy()
        }
    }
}
