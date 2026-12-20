package com.RobinNotBad.BiliClient.uitest

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** 用真实的目标 View 和 Android 的触摸拆分逻辑验证，而不是连调两次 performClick()。 */
class MenuSurfacePointerTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    @Test fun twoCellsDoNotNavigateOrFlipThePageOnRelease() {
        assertEquals("仅限专用测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val ctx = inst.targetContext
        assumeTrue("此回归测试需要圆屏配置", PlayerHudContract.roundSupported(ScreenProfileFactory.fromContext(ctx)))
        val id = "org.example.pointer_" + UUID.randomUUID().toString().replace("-", "")
        val path = "layouts/menu.json"
        val def = ThemeDefinition(
            manifest = ThemeManifest(id = id, name = "Menu input test", author = "Test", version = "1.0",
                requires = listOf("layout.dsl_v2", MenuSurfaceContract.CAPABILITY), supportedScopes = setOf("page"),
                source = ThemeSource.IMPORTED),
            layoutOverrides = mapOf(MenuSurfaceContract.TARGET to path)
        )
        val layout = """{"dslVersion":2,"target":"menu.surface","root":{"type":"radial","items":"menu.enabled",
            "radiusFraction":1,"pageSize":4,"activation":"tap","showIcons":false,
            "children":[{"type":"button","bind":"menu.label","width":"28dp","height":"26dp"}]}}"""
        val file = ctx.filesDir
        val bytes = ThemePackageCodec.encodeZip(def, mapOf(path to layout.toByteArray()))
        val imported = AppThemeStore.importAndPersist(file, bytes)
        assertTrue(imported.validation.errors.joinToString(), imported.isSuccess)
        try {
            val clicks = mutableListOf<Int>()
            var stock = false
            lateinit var surface: MenuSurfaceView
            ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { activity ->
                activity.onActivity { a ->
                    val look = AppThemeStore.get(file).preview(id, AppearanceScope.Page("menu.main"))
                    surface = checkNotNull(MenuSurfaceView.create(a, look, (1..7).map { n ->
                        SurfaceMenuEntry("item$n", "item$n", 0, { clicks.add(n) })
                    }, restore = { stock = true }, rebind = {}))
                    a.setContentView(surface)
                }
                inst.waitForIdleSync()
                fun center(label: String): Pair<Float, Float> {
                    val found = arrayListOf<View>()
                    surface.findViewsWithText(found, label, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                    val v = found.single { it.contentDescription == label }
                    val r = Rect(0, 0, v.width, v.height)
                    surface.offsetDescendantRectToMyCoords(v, r)
                    assertFalse("测试设备未完成布局", r.isEmpty)
                    return r.exactCenterX() to r.exactCenterY()
                }
                val next = ctx.getString(R.string.theme_menu_next)
                activity.onActivity {
                    assertFalse("测试设备空间不足，触发了原生回退", stock)
                    val first = center("item1")
                    val page = center(next)
                    val down = SystemClock.uptimeMillis()
                    dispatch(surface, down, MotionEvent.ACTION_DOWN, first)
                    dispatch(surface, down, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, page)
                    dispatch(surface, down, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), first, page)
                    dispatch(surface, down, MotionEvent.ACTION_UP, first)
                }
                inst.waitForIdleSync()
                activity.onActivity {
                    assertTrue("双指松开不应跳转", clicks.isEmpty())
                    // 首指落在不可点的中心页码上时，视图仍须认领 DOWN，父级才会把后续手指继续路由到本视图。
                    val centerLabel = surface.width / 2f to surface.height / 2f
                    val page = center(next)
                    val blankDown = SystemClock.uptimeMillis()
                    dispatch(surface, blankDown, MotionEvent.ACTION_DOWN, centerLabel)
                    dispatch(surface, blankDown, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), centerLabel, page)
                    dispatch(surface, blankDown, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), centerLabel, page)
                    dispatch(surface, blankDown, MotionEvent.ACTION_UP, centerLabel)
                    // 第二根手指点在“下一页”上也不能翻页。
                    center("item1")
                    fun tap(p: Pair<Float, Float>) {
                        val down = SystemClock.uptimeMillis()
                        dispatch(surface, down, MotionEvent.ACTION_DOWN, p)
                        dispatch(surface, down, MotionEvent.ACTION_UP, p)
                    }
                    tap(center(next))
                }
                inst.waitForIdleSync()
                activity.onActivity {
                    val nextPageItem = center("item4")
                    val down = SystemClock.uptimeMillis()
                    dispatch(surface, down, MotionEvent.ACTION_DOWN, nextPageItem)
                    dispatch(surface, down, MotionEvent.ACTION_UP, nextPageItem)
                }
                inst.waitForIdleSync()
                activity.onActivity { assertEquals(listOf(4), clicks); assertFalse(stock) }
            }
        } finally { AppThemeStore.uninstallAndPersist(file, id) }
    }

    @Test fun fanDragHoldCancelAndSecondFingerNeverActivateAnEntry() {
        assertEquals("仅限专用测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val ctx = inst.targetContext
        assumeTrue("需圆屏", PlayerHudContract.roundSupported(ScreenProfileFactory.fromContext(ctx)))
        val id = "org.example.fan_" + UUID.randomUUID().toString().replace("-", "")
        val path = "layouts/fan.json"
        val def = ThemeDefinition(
            manifest = ThemeManifest(id = id, name = "扇叶回归", author = "Test", version = "1.0",
                requires = listOf("layout.dsl_v2", MenuSurfaceContract.CAPABILITY, MenuSurfaceContract.FAN_CAPABILITY),
                supportedScopes = setOf("page"), source = ThemeSource.IMPORTED),
            layoutOverrides = mapOf(MenuSurfaceContract.TARGET to path)
        )
        val doc = """{"dslVersion":2,"target":"menu.surface","root":{"type":"radial","items":"menu.enabled",
            "menuGeometry":"fan","pageSize":4,"activation":"doubleTap",
            "children":[{"type":"button","bind":"menu.label","width":"28dp","height":"26dp"}]}}"""
        val file = ctx.filesDir
        val bytes = ThemePackageCodec.encodeZip(def, mapOf(path to doc.toByteArray()))
        val imported = AppThemeStore.importAndPersist(file, bytes)
        assertTrue(imported.validation.errors.joinToString(), imported.isSuccess)
        try {
            val clicks = mutableListOf<Int>()
            var stock = false
            lateinit var surface: MenuSurfaceView
            ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    val look = AppThemeStore.get(file).preview(id, AppearanceScope.Page("menu.main"))
                    surface = checkNotNull(MenuSurfaceView.create(a, look, (1..7).map { n ->
                        SurfaceMenuEntry("item$n", "item$n", 0, { clicks.add(n) })
                    }, restore = { stock = true }, rebind = {}))
                    a.setContentView(surface)
                }
                inst.waitForIdleSync()
                scenario.onActivity {
                    assertFalse(stock)
                    fun point(label: String): Pair<Float, Float> {
                        val views = arrayListOf<View>()
                        surface.findViewsWithText(views, label, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                        val v = views.single { it.contentDescription == label }
                        val r = Rect(0,0,v.width,v.height)
                        surface.offsetDescendantRectToMyCoords(v,r)
                        return r.exactCenterX() to r.exactCenterY()
                    }
                    val a = point("item1")
                    val b = point("item2")
                    val next = point(ctx.getString(R.string.theme_menu_next))
                    var time = SystemClock.uptimeMillis()
                    dispatch(surface,time,MotionEvent.ACTION_DOWN,a)
                    dispatch(surface,time,MotionEvent.ACTION_MOVE,b)
                    val reading = arrayListOf<View>()
                    surface.findViewsWithText(reading,"item2",View.FIND_VIEWS_WITH_TEXT)
                    assertTrue("中心显示划过项", reading.any { it.contentDescription == null })
                    dispatch(surface,time,MotionEvent.ACTION_MOVE,a)
                    dispatch(surface,time,MotionEvent.ACTION_UP,a)
                    time = SystemClock.uptimeMillis()
                    dispatch(surface,time,MotionEvent.ACTION_DOWN,a)
                    dispatch(surface,time,MotionEvent.ACTION_CANCEL,a)
                    time = SystemClock.uptimeMillis()
                    dispatch(surface,time,MotionEvent.ACTION_DOWN,a)
                    dispatch(surface,time,MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),a,next)
                    dispatch(surface,time,MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),a,next)
                    dispatch(surface,time,MotionEvent.ACTION_UP,a)
                    assertTrue(clicks.isEmpty())
                    point("item1") // 第二指未触发翻页。
                    // 真按住的定时边界另有 JVM 用例；模拟此 DOWN/UP 间隔，不阻塞 UI 线程。
                    time = SystemClock.uptimeMillis() - android.view.ViewConfiguration.getLongPressTimeout() - 10
                    dispatch(surface,time,MotionEvent.ACTION_DOWN,a,eventTime=time)
                    dispatch(surface,time,MotionEvent.ACTION_UP,a)
                    repeat(2) { index ->
                        time = SystemClock.uptimeMillis()
                        dispatch(surface,time,MotionEvent.ACTION_DOWN,a)
                        dispatch(surface,time,MotionEvent.ACTION_UP,a)
                        assertEquals(if (index == 0) emptyList<Int>() else listOf(1), clicks)
                    }
                }
            }
        } finally { AppThemeStore.uninstallAndPersist(file, id) }
    }

    private fun dispatch(view: View, down: Long, action: Int, vararg points: Pair<Float, Float>,
                         eventTime: Long = SystemClock.uptimeMillis()) {
        val props = Array(points.size) { i -> MotionEvent.PointerProperties().apply {
            id = i; toolType = MotionEvent.TOOL_TYPE_FINGER
        } }
        val coords = Array(points.size) { i -> MotionEvent.PointerCoords().apply {
            x = points[i].first; y = points[i].second; pressure = 1f; size = 1f
        } }
        val e = MotionEvent.obtain(down, eventTime, action, points.size, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { assertTrue("surface did not consume action=$action", view.dispatchTouchEvent(e)) } finally { e.recycle() }
    }
}
