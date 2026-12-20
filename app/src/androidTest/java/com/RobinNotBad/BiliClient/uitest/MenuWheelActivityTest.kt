package com.RobinNotBad.BiliClient.uitest

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 从磁盘导入作者包、选择菜单模块，再从真正的主菜单入口翻页；不造一套平行导航。 */
class MenuWheelActivityTest {
    @Test fun installedWheelWrapsAtBothPolesAndRestoresOriginalMenu() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("仅在专用测试设备运行","yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val ctx = inst.targetContext
        assumeTrue(PlayerHudContract.roundSupported(ScreenProfileFactory.fromContext(ctx)))
        assumeTrue(!(ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled)
        val files = ctx.filesDir
        val previous = AppThemeStore.get(files).currentConfig().moduleChoices[ThemeModuleSlot.MENU]
        val id = "org.test.wheel_" + UUID.randomUUID().toString().replace("-", "")
        val path = "layouts/menu.json"
        val m = ThemeManifest(id=id, name="原生菜单验收", author="Test", version="1",
            source=ThemeSource.IMPORTED, requires=listOf("layout.dsl_v2",MenuSurfaceContract.CAPABILITY,MenuWheelV2.CAPABILITY),
            supportedScopes=setOf("page"))
        val def = ThemeDefinition(manifest=m, layoutOverrides=mapOf(MenuSurfaceContract.TARGET to path))
        val json = ThemePackageCodec.encodeTheme(def).put("nativeModules",
            JSONObject().put(MenuWheelV2.CAPABILITY,JSONObject().put("paging","fixedPolesCyclic")))
        val layout = """{"dslVersion":2,"target":"menu.surface","root":{"type":"radial","items":"menu.enabled",
            "menuGeometry":"wheel","pageSize":4,"activation":"doubleTap","radiusFraction":1,"showIcons":false,
            "children":[{"type":"button","bind":"menu.label","width":"28dp","height":"26dp"}]}}"""
        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { z ->
                for ((name, text) in mapOf("manifest.json" to ThemePackageCodec.encodeManifest(m).toString(),
                        "theme.json" to json.toString(),path to layout)) {
                    z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry()
                }
            }
        }.toByteArray()
        val imported = AppThemeStore.importAndPersist(files,bytes)
        assertTrue(imported.validation.errors.joinToString(), imported.isSuccess)
        try {
            assertTrue(AppThemeStore.selectModule(files,ThemeModuleSlot.MENU,id))
            ActivityScenario.launch(MenuActivity::class.java).use { scenario ->
                val next = ctx.getString(R.string.theme_menu_next)
                val prev = ctx.getString(R.string.theme_menu_prev)
                lateinit var surface: MenuSurfaceView
                var first = emptyList<String>()
                lateinit var up: Pair<Float,Float>
                lateinit var down: Pair<Float,Float>
                fun buttons(v: View): List<View> = if (v is ViewGroup)
                    (0 until v.childCount).flatMap { buttons(v.getChildAt(it)) }
                else if (v.isShown && v.isClickable && v.contentDescription != null) listOf(v) else emptyList()
                fun entries() = buttons(surface).map { it.contentDescription.toString() }
                fun find(name: String) = buttons(surface).single { it.contentDescription == name }
                fun point(v: View): Pair<Float,Float> {
                    val rect = Rect(0,0,v.width,v.height)
                    surface.offsetDescendantRectToMyCoords(v,rect)
                    assertFalse("按键尚未完成布局",rect.isEmpty)
                    return rect.exactCenterX() to rect.exactCenterY()
                }
                fun tap(v: View) {
                    val (x,y) = point(v)
                    val t = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val e = MotionEvent.obtain(t,t,action,x,y,0)
                        try { assertTrue(surface.dispatchTouchEvent(e)) } finally { e.recycle() }
                    }
                }
                inst.waitForIdleSync()
                scenario.onActivity { activity ->
                    val slot = activity.findViewById<FrameLayout>(R.id.menu_surface_slot)
                    surface = (0 until slot.childCount).map(slot::getChildAt).filterIsInstance<MenuSurfaceView>().single()
                    assertEquals(View.GONE,activity.findViewById<View>(R.id.menu_scroll).visibility)
                    first = entries()
                    assertEquals(8,first.size)
                    assertEquals(prev,first[0]); assertEquals(next,first[4])
                    up = point(find(prev)); down = point(find(next))
                    assertEquals(up.first,down.first,2f); assertTrue(up.second < down.second)
                    tap(find(prev)) // 第一页向上回到末页。
                }
                inst.waitForIdleSync()
                scenario.onActivity {
                    assertNotEquals(first,entries()); assertEquals(up,point(find(prev))); assertEquals(down,point(find(next)))
                    // 屏幕阅读器/键盘的原生 ACTION_CLICK 不需要再双击。
                    assertTrue(find(next).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null))
                }
                inst.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals(first,entries())
                    val stock = arrayListOf<View>()
                    surface.findViewsWithText(stock,ctx.getString(R.string.theme_menu_stock),View.FIND_VIEWS_WITH_TEXT)
                    assertTrue(stock.single { it.isClickable }.performClick())
                    assertEquals(View.VISIBLE,activity.findViewById<View>(R.id.menu_scroll).visibility)
                    assertNull(surface.parent)
                }
            }
        } finally {
            AppThemeStore.selectModule(files,ThemeModuleSlot.MENU,previous)
            AppThemeStore.uninstallAndPersist(files,id)
        }
    }
}
