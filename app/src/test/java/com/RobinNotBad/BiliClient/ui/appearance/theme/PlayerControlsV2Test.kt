package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

class PlayerControlsV2Test {
    private fun parse(text: String) = PlayerControlsV2.decode(JSONObject(text))
    private fun fixture() = javaClass.getResourceAsStream("/theme-player-v2/reference-player.json")!!
        .bufferedReader().use { JSONObject(it.readText()) }

    @Test fun decodeIsStrictTypedBoundedAndRoundtrips() {
        for (s in listOf("{}", """{"playHold":"sleep_timer"}""",
            """{"buttonAngles":{"native_key":-78.1},"radiusPermille":900,"moreArc":{"id":"actions","slotAngles":[1,30,90,180]}}""",
            """{"playHold":"velocity_seek","dial":{"slowSecondsPerTurn":7,"fastSecondsPerTurn":102,"slowDegPerSec":11,"fastDegPerSec":150}}""")) {
            val value = parse(s)
            assertEquals(value, PlayerControlsV2.decode(value.toJson()))
        }
        val invalid = listOf("""{"url":"https://example.invalid"}""","""{"dial":{}}""",
            """{"playHold":"sleep_timer","dial":{}}""","""{"playHold":["sleep_timer","velocity_seek"]}""",
            """{"buttonAngles":{"play":"90"}}""","""{"buttonAngles":{"x":361}}""","""{"buttonAngles":{"x/y":0}}""",
            """{"buttonAngles":null}""","""{"moreArc":{"id":"menu","slotAngles":[1,9]}}""",
            """{"moreArc":{"id":"menu","slotAngles":[-180,180]}}""","""{"moreArc":{"id":"menu","slotAngles":[90,10]}}""",
            """{"moreArc":{"id":"menu","slotAngles":[0,30],"action":"intent"}}""",
            """{"radiusPermille":99}""","""{"radiusPermille":120.5}""","""{"playHold":"@player/back"}""",
            """{"playHold":"velocity_seek","dial":{"slowDegPerSec":100,"fastDegPerSec":99}}""",
            """{"playHold":"velocity_seek","dial":{"slowSecondsPerTurn":21,"fastSecondsPerTurn":20}}""")
        for (s in invalid) assertTrue(s, runCatching { parse(s) }.isFailure)
        assertTrue(runCatching { parse("""{"buttonAngles":{${(0..24).joinToString(",") { "\"k$it\":2" }}}}""") }.isFailure)
    }
    @Test fun goldenCentersUseRealJavaOrientationAndOnePaintAndTouchRectangle() {
        val data = fixture()
        val m = PlayerControlsV2.decode(data.getJSONObject("module"))
        val ids = data.getJSONArray("ids")
        val reference = data.getJSONArray("referenceAngles")
        val centers = data.getJSONArray("centers")
        val side = data.getInt("side"); val btn = data.getInt("diameter")
        val boxes = (0 until ids.length()).map { i ->
            val angle = m.buttonAngles.getValue(ids.getString(i))
            assertEquals(reference.getDouble(i)+90.0, angle, 0.001)
            PlayerArcGeometry.box(side,side,btn,btn,hypot(btn.toDouble(),btn.toDouble()),m.radiusPermille,1f,angle)
        }
        assertTrue(PlayerArcGeometry.canPlace(boxes))
        for ((i, box) in boxes.withIndex()) {
            val x = centers.getJSONArray(i).getInt(0); val y = centers.getJSONArray(i).getInt(1)
            assertEquals(x,(box.l+box.r)/2); assertEquals(y,(box.t+box.b)/2)
            assertEquals(listOf(box), boxes.filter { it.hit(x,y) })
            assertFalse(box.hit(box.r, y))
        }
        assertFalse(PlayerArcGeometry.canPlace(listOf(boxes[0], boxes[0])))
    }
    @Test fun compactOrbitKeepsTopLockAndHostEscapeIndependent() {
        for (density in listOf(1f, 1.25f, 2f, 2.75f)) {
            val side = (240 * density).toInt()
            val buttonW = (40 * density).toInt()
            val buttonH = (32 * density).toInt()
            val diag = hypot(buttonW.toDouble(), buttonH.toDouble())
            val legacy = PlayerHudEscapeLane.forDensity(density, reserve = false)
            val lane = PlayerHudEscapeLane.forDensity(density, reserve = true)
            val left = (side-lane.buttonWidth)/2
            val escape = PlayerArcGeometry.Box(left,lane.buttonTop,left+lane.buttonWidth,lane.buttonTop+lane.buttonHeight)
            fun lock(l: PlayerHudEscapeLane): PlayerArcGeometry.Box {
                val b = PlayerArcGeometry.box(side,side-l.authorTop,buttonW,buttonH,diag,771,0.78f,0.0)
                return b.copy(t=b.t+l.authorTop,b=b.b+l.authorTop)
            }
            assertEquals("v1 retains its original viewport",0,legacy.authorTop)
            val oldLock = lock(legacy)
            assertTrue("prior overlay hid the actual 0° lock hit", escape.hit(side/2,(oldLock.t+oldLock.b)/2))
            assertTrue("a legal compact viewport remains themed", lane.fits(side,side))
            assertFalse("tiny windows must stay native",lane.fits(side,lane.authorTop+lane.buttonHeight-1))
            assertTrue(lane.authorTop >= escape.b)
            val lock = lock(lane)
            assertTrue(lock.t >= lane.authorTop)
            assertTrue(lock.hit(side/2,(lock.t+lock.b)/2))
            assertFalse(escape.overlaps(lock))
        }
    }
    @Test fun moreArcWindowsDoNotExposeAnotherItemsTouchOrFocus() {
        val slots = listOf(78.5,101.5)
        fun positions(offset: Double) = (0..4).map { PlayerArcGeometry.arcAngle(it,offset,slots) }
        assertEquals(listOf(78.5,101.5,null,null,null),positions(0.0))
        assertEquals(listOf(null,90.0,null,null,null),positions(0.5))
        assertEquals(listOf(null,null,null,78.5,101.5),positions(3.0))
        assertEquals(1.0,PlayerArcGeometry.slotPitch(emptyList(),0),0.0)
    }
    private fun router() = HudPressRouter(PlayerControlsV2.decode(fixture().getJSONObject("alternativeSketch")).dial)
    @Test fun slowThirtyDegreesFiveSecondsFastThirtyDegreesThirtySecondsNoRetroactiveJump() {
        val r = router()
        r.down(); assertTrue(r.arm(0.0,50_000,200_000,1_000))
        assertEquals(55_000L,r.move(30.0,true,2_000))
        assertEquals(85_000L,r.move(60.0,true,2_050))
        assertEquals(85_000L,r.move(60.0,true,3_000))
        assertEquals(HudPressResult.Seek(85_000),r.up(60.0,3_000))
        assertEquals(HudPressResult.None,r.up(60.0,3_001))
    }
    @Test fun rotationAcrossWrapAndHubReanchorsAndCancelNeverSeeks() {
        val r = router()
        r.down(); r.arm(359.0,10_000,200_000,1_000)
        assertEquals(10_333L,r.move(1.0,true,1_100))
        assertEquals(10_333L,r.move(null,true,1_120))
        assertEquals(10_333L,r.move(178.0,true,1_130))
        assertEquals(10_333L,r.move(0.0,true,1_110)) // stale batched sample
        assertEquals(10_333L,r.move(-2.0,true,1_200)) // ambiguous half-turn
        assertEquals(10_000L,r.move(-4.0,true,1_300))
        assertEquals(10_000L,r.move(155.0,true,1_310)) // a sparse sample crossing the hub cannot cause a jump
        r.cancel(); assertEquals(HudPressResult.None,r.up(-8.0,1_400))
    }
    @Test fun endpointsReverseImmediatelyAndFrequencyDoesNotChangeConstantVelocity() {
        val r = router()
        r.down(); r.arm(0.0,0,50_000,1_000)
        assertEquals(0L,r.move(-30.0,true,1_050)); assertEquals(30_000L,r.move(0.0,true,1_100))
        assertEquals(50_000L,r.move(30.0,true,1_150)); assertEquals(20_000L,r.move(0.0,true,1_200))
        for (n in listOf(1,2,5,10)) {
            r.down(); r.arm(null,2_000,100_000,0); r.move(0.0,true,50)
            for (i in 1..n) r.move(i * 30.0 / n,true,50 + i * 50L / n)
            assertEquals(HudPressResult.Seek(32_000),r.up(30.0,101))
        }
    }
    @Test fun timerIsSingleShotCannotToggleOnReleaseOrRunAfterCancel() {
        val r = HudPressRouter()
        r.down(); assertTrue(r.consumeHold()); assertFalse(r.consumeHold())
        assertFalse(r.arm(0.0,100,1000)); assertEquals(HudPressResult.None,r.up(90.0))
        r.down(); r.cancel(); assertFalse(r.consumeHold()); assertEquals(HudPressResult.None,r.up(null))
        r.down(); assertEquals(HudPressResult.Toggle,r.up(null)); assertEquals(HudPressResult.None,r.up(null))
        r.down(); r.move(0.0,true); assertFalse(r.consumeHold())
    }
}
