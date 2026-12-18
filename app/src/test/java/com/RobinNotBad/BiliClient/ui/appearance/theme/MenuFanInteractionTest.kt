package com.RobinNotBad.BiliClient.ui.appearance.theme

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class MenuFanInteractionTest {
    @Test fun fanOptInSurvivesHostPackageAndIsScopedToMenuRootOnly() {
        val path = "layouts/fan.json"
        val base = ThemeDefinition(manifest = ThemeManifest(id="org.test.fan_menu",name="扇叶",author="Test",
            version="1",requires=listOf("layout.dsl_v2",MenuSurfaceContract.CAPABILITY),
            supportedScopes=setOf("page"),source=ThemeSource.IMPORTED),layoutOverrides=mapOf("menu.surface" to path))
        val layout = """{"dslVersion":2,"target":"menu.surface","root":{"type":"radial","items":"menu.enabled",
            "menuGeometry":"fan","children":[{"type":"button","bind":"menu.label"}]}}"""
        fun pack(def: ThemeDefinition, json: String): ThemeImportResult =
            ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(def,mapOf(path to json.toByteArray())))
        val capable = base.copy(manifest=base.manifest.copy(requires=base.manifest.requires+MenuSurfaceContract.FAN_CAPABILITY))
        assertTrue(pack(capable,layout).isSuccess)
        assertTrue(pack(base,layout.replace("\"fan\"", "\"wheel\"")).isSuccess)
        assertFalse(pack(base,layout).isSuccess)
        assertFalse(pack(capable,layout.replace("\"fan\"", "\"anything\"")).isSuccess)
        assertFalse(pack(capable,layout.replace("\"bind\":", "\"menuGeometry\":\"fan\",\"bind\":")).isSuccess)
        assertFalse(ThemeLayoutParser.parse("""{"target":"menu.main","root":{"type":"text","menuGeometry":"fan"}}""").isValid)
    }

    @Test fun everyPageUsesEqualAnglesAndPagingStaysAtPoles() {
        for (size in listOf(4, 6, 8)) for (count in 1..70) {
            val pages = MenuPages.plan(count, size)
            assertEquals((0 until count).toList(), pages.flatten().filterIsInstance<MenuCell.Entry>().map { it.index })
            for (page in pages) {
                val g = MenuFanBand(120f, 120f, 42f, 116f, page.size)
                page.forEachIndexed { i, cell ->
                    val a = Math.toRadians((360.0 * i / page.size))
                    val x = 120f + (80 * sin(a)).toFloat()
                    val y = 120f - (80 * cos(a)).toFloat()
                    assertEquals(i, g.hit(x, y))
                    if (cell == MenuCell.Previous) { assertEquals(120f,x,.01f); assertEquals(40f,y,.01f) }
                    if (cell == MenuCell.Next) { assertEquals(120f,x,.01f); assertEquals(200f,y,.01f) }
                }
            }
        }
    }

    @Test fun centerOutsideAndBladeSeparatorsAreNotClickTargets() {
        val g = MenuFanBand(100f, 100f, 40f, 96f, 4)
        assertNull(g.hit(110f,110f)); assertNull(g.hit(100f,0f))
        assertNull(g.hit(150f,50f)); assertNull(g.hit(50f,50f))
        assertEquals(0,g.hit(99f,30f)); assertEquals(0,g.hit(101f,30f))
        assertNull(g.copy(outer=32f).hit(100f,60f))
    }
    @Test fun fastTapAndHoldAreDistinctEvenWithoutMoveEvents() {
        val p = MenuFanPress()
        p.down(4,20f,48f,100)
        assertEquals(4,p.up(4,20f,48f,5,160,500))
        p.down(4,20f,48f,100)
        assertNull(p.up(4,20f,48f,5,600,500))
        assertFalse(p.tracking)
    }
    @Test fun dragPreviewsEveryBladeButReturnToOriginCannotNavigate() {
        val p = MenuFanPress()
        p.down(0,2f,4f,1)
        p.move(1,65f,20f,6)
        assertTrue(p.previewOnly); assertEquals(1,p.preview)
        p.move(null,80f,77f,6); assertNull(p.preview)
        p.move(0,2f,4f,6)
        assertEquals(0,p.preview); assertNull(p.up(0,2f,4f,6,16,500))
        p.down(0,2f,4f,0)
        assertNull(p.up(0,10f,4f,6,10,500)) // 无 MOVE 的抬手位移也不能误触
    }
    @Test fun secondPointerOrCancelDisarmsNextUpAndOldDoubleTap() {
        val guard = MenuTouchSequence()
        val press = MenuFanPress()
        val activate = MenuActivation()
        assertFalse(activate.click(0,100,300,true,false))
        assertEquals(MenuTouchSequence.Dispatch.FORWARD,guard.route(0,1))
        press.down(0,2f,2f,110)
        assertEquals(MenuTouchSequence.Dispatch.CANCEL_CHILDREN,guard.route(5,2))
        press.cancel(); activate.reset()
        assertEquals(MenuTouchSequence.Dispatch.CONSUME,guard.route(1,1))
        assertNull(press.up(0,2f,2f,4,120,500))
        assertFalse(activate.click(0,200,300,true,false))
        assertTrue(activate.click(0,300,300,true,false))
        assertTrue(activate.click(2,320,300,true,true))
    }
}
