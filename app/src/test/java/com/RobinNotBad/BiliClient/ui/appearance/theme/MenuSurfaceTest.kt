package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.util.MenuPresentation
import org.junit.Assert.*
import org.junit.Test

class MenuSurfaceTest {
    private val menu = """{"dslVersion":2,"target":"menu.surface","root":{"type":"radial","items":"menu.enabled","children":[{"type":"button","bind":"menu.label"}]}}"""

    @Test fun useOnlyEligibleOrderedEntries() {
        val keys = listOf("search","message","resume","follow","history")
        val gated = setOf("message","follow")
        assertEquals(listOf("login","search","history"), MenuPresentation.primary(keys,false,false,"resume","login",gated))
        assertEquals(listOf("login","resume","search","history"), MenuPresentation.primary(keys,false,true,"resume","login",gated))
        assertEquals(listOf("resume","search","message","follow","history"), MenuPresentation.primary(keys,true,true,"resume","login",gated))
        assertEquals(listOf("history","search"), MenuPresentation.primary(listOf("history","search"),true,true,"resume","login",gated))
    }

    @Test fun pagesKeepEveryHostEntryOnceAndNavigationAtPoles() {
        for (capacity in setOf(4,6,8)) for (count in 0..160) {
            val pages = MenuPages.plan(count, capacity)
            assertEquals((0 until count).toList(), pages.flatten().filterIsInstance<MenuCell.Entry>().map { it.index })
            for ((i, cells) in pages.withIndex()) {
                assertTrue(cells.size in 1..capacity)
                assertEquals(i > 0, cells.first() == MenuCell.Previous)
                assertEquals(i < pages.lastIndex, MenuCell.Next in cells)
                if (MenuCell.Next in cells) {
                    assertEquals(0,cells.size % 2)
                    assertEquals(MenuCell.Next,cells[cells.size/2])
                    assertEquals(100 to 190, RadialGeometry.center(cells.size/2,cells.size,200,200,20.0,1f,0f,360f))
                }
            }
        }
        fun dataSizes(n: Int) = MenuPages.plan(n,8).map { p -> p.count { it is MenuCell.Entry } }
        assertEquals(listOf(8),dataSizes(8)); assertEquals(listOf(7,2),dataSizes(9))
        assertEquals(listOf(7,6,3),dataSizes(16))
    }

    @Test fun doubleTapNeverConfirmsDifferentCellsOrStalePages() {
        val a=MenuActivation()
        assertFalse(a.click(2,100,300,true,false))
        assertFalse(a.click(3,160,300,true,false))
        assertTrue(a.click(3,190,300,true,false))
        assertFalse(a.click(3,260,300,true,false))
        a.reset()
        assertFalse(a.click(3,270,300,true,false))
        assertFalse(a.click(3,900,300,true,false))
        assertTrue(a.click(3,910,300,true,true))
        assertTrue(a.click(3,920,300,false,false))
    }

    @Test fun onlyMenuHostCanFeedUntamperedTemplate() {
        val d=ThemeLayoutParser.parse(menu).document!!
        assertTrue(MenuSurfaceContract.validate(d,"menu.surface").isEmpty())
        assertTrue(MenuSurfaceContract.validate(d,"page.default").isNotEmpty())
        for (invalid in listOf(
            menu.replace("menu.enabled","video.list"), menu.replace("radial","column"), menu.replace("menu.label","player.title"),
            menu.replace("\"items\":", "\"pageSize\":5,\"items\":"), menu.replace("\"items\":", "\"sweepDeg\":180,\"items\":"),
            menu.replace("\"bind\":", "\"action\":\"@action/open_settings\",\"bind\":"),
            menu.replace("menu.surface","menu.main"))) assertFalse(ThemeLayoutParser.parse(invalid).isValid)
    }
}
