package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class MenuWheelV2Test {
    private val fixed = MenuWheelV2.Paging.FIXED_POLES_CYCLIC

    @Test fun fixedPolesDoNotMoveAcrossPartialPagesAndOldPackagesKeepTheirMath() {
        val examples = mapOf(0 to emptyList(), 3 to listOf(3), 8 to listOf(8), 9 to listOf(6,3),
            14 to listOf(6,6,2), 15 to listOf(6,6,3), 16 to listOf(6,6,4))
        for ((n, sizes) in examples) {
            val pages = MenuPages.plan(n, 4, fixed) // 旧布局的 pageSize 是旧宿主的退路，不改变新协议的八槽上限。
            assertEquals(sizes, pages.map { row -> row.count { it is MenuCell.Entry } })
            if (n == 9) assertEquals(listOf(MenuCell.Previous, MenuCell.Entry(6), MenuCell.Entry(7), MenuCell.Entry(8),
                MenuCell.Next, MenuCell.Empty, MenuCell.Empty, MenuCell.Empty), pages.last())
        }
        assertEquals(listOf(7,2), MenuPages.plan(9,8).map { p -> p.count { it is MenuCell.Entry } })
        assertEquals(MenuPages.plan(9,6), MenuPages.plan(9,6, MenuWheelV2.Paging.ADAPTIVE))
        for (n in 0..160) {
            val pages = MenuPages.plan(n, 8, fixed)
            assertEquals((0 until n).toList(), pages.flatten().filterIsInstance<MenuCell.Entry>().map { it.index })
            for ((i, row) in pages.withIndex()) {
                if (n <= 8) assertTrue(row.all { it is MenuCell.Entry })
                else {
                    assertEquals(8, row.size); assertSame(MenuCell.Previous,row[0]); assertSame(MenuCell.Next,row[4])
                    assertEquals((i + 1) % pages.size, MenuPages.turn(i,pages.size,MenuCell.Next,fixed))
                    assertEquals((i - 1 + pages.size) % pages.size, MenuPages.turn(i,pages.size,MenuCell.Previous,fixed))
                }
            }
        }
        assertEquals(0,MenuPages.turn(2,0,MenuCell.Previous,fixed))
        assertEquals(0,MenuPages.turn(300,3,MenuCell.Next,fixed))
        assertEquals(2,MenuPages.turn(-3,3,MenuCell.Previous,fixed))
        assertEquals(2,MenuPages.turn(2,3,MenuCell.Next,MenuWheelV2.Paging.ADAPTIVE))
    }

    @Test fun sameGeometryForDrawingAndHitsAndEmptySlotsHaveNoTargets() {
        // 375px 圆区与偏小的长方形可用区；中心、槽缝、环外均不可点。
        val page = MenuPages.plan(14,8,fixed).last()
        val mask = page.indices.filter { page[it] != MenuCell.Empty }.sumOf { 1 shl it }
        for ((w,h) in listOf(375 to 375, 378 to 302, 180 to 196)) {
            val r = minOf(w,h) / 2f
            val band = MenuFanBand(w/2f,h/2f,r*.40f,r*.92f,8,6f,mask)
            assertEquals(45f,band.step,0f)
            fun point(radius: Float, angle: Double) =
                band.cx + radius * sin(Math.toRadians(angle)).toFloat() to band.cy - radius * cos(Math.toRadians(angle)).toFloat()
            for (i in page.indices) {
                val (x,y) = point(r*.70f,i*45.0)
                assertEquals(i.takeUnless { page[it] == MenuCell.Empty }, band.hit(x,y))
                val (sx,sy) = point(r*.70f,(i+.5)*45.0)
                assertNull(band.hit(sx,sy))
            }
            assertNull(band.hit(band.cx,band.cy)); assertNull(band.hit(band.cx,band.cy-r))
            assertEquals(0,band.hit(band.cx,band.cy-r*.7f)); assertEquals(4,band.hit(band.cx,band.cy+r*.7f))
        }
    }

    @Test fun emptyStartCanPreviewButNeverArmsAnAction() {
        val press = MenuFanPress()
        press.down(null,0f,10f,100)
        press.move(4,0f,20f,5)
        assertEquals(4,press.preview)
        assertNull(press.up(4,0f,20f,5,130,500))
        press.down(0,5f,2f,140)
        press.move(null,30f,40f,5)
        assertNull(press.up(0,5f,2f,5,160,500))
    }

    @Test fun decodeStrictJsonAndRoundTripDefaultsAndBounds() {
        assertEquals(MenuWheelV2(), MenuWheelV2.decode(JSONObject()))
        for ((paging,preview) in listOf("adaptive" to "page", "fixedPolesCyclic" to "label")) {
            val rule = MenuWheelV2.decode(JSONObject().put("paging",paging).put("centerPreview",preview)
                .put("innerRadiusFraction",.65).put("outerRadiusFraction",.7).put("sectorGapDeg",12))
            assertEquals(rule,MenuWheelV2.decode(rule.toJson()))
            assertEquals(paging,rule.paging.wire); assertEquals(preview,rule.centerPreview.wire)
        }
        for (bad in listOf("""{"action":"anything"}""","""{"paging":false}""","""{"centerPreview":"custom"}""",
            """{"innerRadiusFraction":"0.32"}""","""{"innerRadiusFraction":0.650001}""","""{"outerRadiusFraction":1.1}""",
            """{"sectorGapDeg":null}""","""{"sectorGapDeg":13}""","""{"sectorGapDeg":-1}""")) {
            assertThrows(IllegalArgumentException::class.java) { MenuWheelV2.decode(JSONObject(bad)) }
        }
    }
}
