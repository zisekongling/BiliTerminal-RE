package com.RobinNotBad.BiliClient.ui.crown

import android.content.SharedPreferences
import android.view.InputDevice
import com.RobinNotBad.BiliClient.ui.crown.CrownMotion.Action
import com.RobinNotBad.BiliClient.ui.crown.CrownMotion.Feedback
import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage
import com.RobinNotBad.BiliClient.util.SettingsKeys as Keys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil as Prefs
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CrownMotionTest {
    private var old: SharedPreferences? = null
    private val prefs = FakeSharedPreferences()
    private val state = CrownMotion()
    private val plan = CrownPlan()
    private val target = Any()
    private fun select(time: Long, settings: CrownPlan = plan, action: Action = Action.SCROLL,
                       device: Long = 1, view: Any = target, percent: Int = 100) =
        state.select(this, view, action, settings, device, time, percent)

    @Before fun setup() {
        old = Prefs.sharedPreferences
        Prefs.sharedPreferences = prefs
    }
    @After fun restore() { Prefs.sharedPreferences = old }

    @Test fun profilesAreNotDeviceIdentity() {
        fun wheel(name: String?, external: Boolean = false, known: Boolean = true,
                  model: String = "OWW211", sources: Int = InputDevice.SOURCE_MOUSE) =
            RotaryScrollHelper.isCrownWheel(name, sources, external, known, "OPPO", model)
        assertTrue(wheel("oplus_crown", known = false))
        assertTrue(wheel("internal wheel"))
        assertFalse(wheel("mouse", external = true))
        assertFalse(wheel("Bluetooth Crown Mouse", external = true))
        assertFalse(wheel("Bluetooth Crown Mouse", known = false))
        assertFalse(wheel("unknown", known = false))
        assertFalse(wheel("unknown", model = "OWW261"))
        assertFalse(wheel("unknown", model = "OWW251"))
        assertTrue(wheel("wheel", model = "other", sources = InputDevice.SOURCE_ROTARY_ENCODER))
        assertEquals(CrownProfile.GENERIC, CrownProfile.detect("Redmi", "Xiaomi", true))
        assertEquals(CrownProfile.GENERIC, CrownProfile.detect("Xiaomi", null, false))
        assertEquals(CrownProfile.SAMSUNG, CrownProfile.detect("unknown", "Samsung", true))
    }

    @Test fun migrationPreservesSelectionsWithoutWritingOrMultiplyingSensitivityTwice() {
        for (profile in CrownProfile.entries) {
            prefs.edit().clear().putString(Keys.CROWN_LEGACY_PROFILE, profile.key)
                .putFloat("ui_rotatory_general", .7f).putFloat("ui_rotatory_detail", 2.2f)
                .putFloat("ui_rotatory_comment", 0f).putBoolean(Keys.CROWN_HAPTICS, false)
                .putBoolean(Keys.CROWN_COMPAT, false).putBoolean(Keys.CROWN_ZOOM_REVERSE, true).apply()
            val before = prefs.all
            val loaded = CrownPreferences.load(CrownProfile.GENERIC)
            assertEquals(CrownMode.MANUAL, loaded.mode)
            assertEquals(profile, loaded.base)
            assertFalse(loaded.haptics)
            assertFalse(loaded.compat)
            assertEquals(profile.gain, loaded.scale, 0f)
            assertEquals(70, RotaryScrollHelper.sensitivityPercent(RotaryPage.GENERAL))
            assertEquals(220, RotaryScrollHelper.sensitivityPercent(RotaryPage.DETAIL))
            assertEquals(0, RotaryScrollHelper.sensitivityPercent(RotaryPage.COMMENT))
            assertEquals(before, prefs.all)
            Prefs.putInt(RotaryPage.COMMENT.prefKey(), 35)
            assertEquals(35, RotaryScrollHelper.sensitivityPercent(RotaryPage.COMMENT))
            assertEquals(1.15f, CrownPreferences.zoomFactor(true, 1), 0f)
            assertEquals(1f / 1.08f, CrownPreferences.zoomFactor(false, -1), 0f)
        }
    }

    @Test fun confirmationOnlyWritesPlanAndLeavesExplicitSwitchesAlone() {
        Prefs.putBoolean(Keys.CROWN_AUTO_ENABLE, false)
        assertFalse(CrownPreferences.enabled())
        Prefs.putBoolean(Keys.UI_ROTATORY_ENABLE, true)
        assertTrue(CrownPreferences.enabled())
        Prefs.putBoolean(Keys.UI_ROTATORY_ENABLE, false)
        Prefs.putBoolean(Keys.AUDIO_CROWN_VOLUME, false)
        Prefs.putFloat(Keys.CROWN_IMAGE_STEP, Float.NaN)
        Prefs.putFloat(Keys.CROWN_VIDEO_STEP, 60f)
        Prefs.putString(Keys.CROWN_LEGACY_PROFILE, "xiaomi")
        val draft = plan.copy(mode = CrownMode.CUSTOM, base = CrownProfile.OPPO, speed = 1,
            calibration = .25f, reverse = true, haptics = false)
        CrownPreferences.save(draft)
        assertEquals(draft, CrownPreferences.load(CrownProfile.SAMSUNG))
        assertFalse(CrownPreferences.enabled())
        assertFalse(Prefs.getBoolean(Keys.AUDIO_CROWN_VOLUME, true))
        assertEquals("xiaomi", Prefs.getString(Keys.CROWN_LEGACY_PROFILE, null))
        assertEquals(1.15f, CrownPreferences.zoomStep(true), 0f)
        assertEquals(3f, CrownPreferences.zoomStep(false), 0f)
        assertEquals(1f, draft.select(CrownMode.SYSTEM).calibration, 0f)
        assertEquals(.25f, draft.select(CrownMode.CUSTOM).calibration, 0f)
    }

    @Test fun zoomDirectionDefaultsToReversedAndRetainsAnExplicitOptOut() {
        for (image in listOf(true, false)) {
            prefs.edit().clear().apply()
            val step = CrownPreferences.zoomStep(image)
            assertEquals(step, CrownPreferences.zoomFactor(image, 1), 0f)
            assertEquals(1f / step, CrownPreferences.zoomFactor(image, -1), 0f)
            assertFalse(prefs.contains(Keys.CROWN_ZOOM_REVERSE))
            Prefs.putBoolean(Keys.CROWN_ZOOM_REVERSE, false)
            CrownPreferences.save(plan.copy(reverse = true, speed = 4))
            assertEquals(step, CrownPreferences.zoomFactor(image, -1), 0f)
            assertEquals(1f / step, CrownPreferences.zoomFactor(image, 1), 0f)
        }
    }

    @Test fun upgradingAnExplicitlyDisabledPresetNeverSelectsABrand() {
        Prefs.putString(Keys.CROWN_LEGACY_PROFILE, "off")
        assertEquals(CrownMode.SYSTEM, CrownPreferences.load(CrownProfile.OPPO).mode)
        Prefs.putBoolean(Keys.UI_ROTATORY_ENABLE, true)
        assertEquals(CrownProfile.GENERIC, CrownPreferences.load(CrownProfile.OPPO).base)
        assertFalse(CrownPreferences.zoomEnabled(true))
        CrownPreferences.save(plan.copy(speed = 4))
        assertFalse(CrownPreferences.zoomEnabled(true))
        assertFalse(CrownPreferences.zoomEnabled(false))
        Prefs.putString(Keys.CROWN_LEGACY_PROFILE, "oppo")
        Prefs.putBoolean(Keys.CROWN_IMAGE_ZOOM, false)
        assertFalse(CrownPreferences.zoomEnabled(true))
        assertTrue(CrownPreferences.zoomEnabled(false))
    }

    @Test fun pageCooldownOutlivesSubpixelCarryAndHasNoDeferredStep() {
        fun page(time: Long, axis: Float): Int {
            select(time, action = Action.PAGE)
            return state.step(axis)
        }
        assertEquals(1, page(0, -16f))
        assertEquals(0, page(210, -1f))
        assertEquals(0, page(350, -.3f))
        assertEquals(1, page(370, -.75f))
        assertEquals(-1, page(400, 1f))
        assertEquals(0, page(405, 1f))
        assertEquals(0, page(1000, .75f))
    }

    @Test fun wheelFollowsPagePercentageAndReversalWithoutOverflow() {
        for (profile in CrownProfile.entries) {
            val selected = plan.copy(mode = CrownMode.MANUAL, base = profile)
            select(0, selected, percent = 50)
            val slow = state.displacement(-1f, 100f, 300, true)
            select(20, selected, percent = 150)
            val fast = state.displacement(-1f, 100f, 300, true)
            assertTrue(slow > 0 && fast > slow)
            select(40, selected.copy(reverse = true))
            assertTrue(state.displacement(-16f, 100f, 72, true) in -72..-1)
            assertEquals(0, state.displacement(Float.NaN, 100f, 72, true))
        }
        select(50, plan.copy(mode = CrownMode.SYSTEM))
        assertEquals(0, state.displacement(-1f, 80f, 300, false))
    }

    @Test fun idleTouchDeviceTargetAndReversalNeverInheritAPulse() {
        fun pulse(axis: Float = -.003f) = state.displacement(axis, 100f, 200, false)
        select(0)
        assertEquals(0, pulse())
        select(200)
        assertEquals(0, pulse())
        select(210, device = 2)
        assertEquals(0, pulse())
        select(220, device = 2, view = Any())
        assertEquals(0, pulse())
        select(230)
        assertEquals(0, pulse())
        assertEquals(0, pulse(.003f))
        assertEquals(-1, pulse(.003f))
        state.reset()
        select(240)
        assertEquals(0, pulse(.003f))
        assertEquals(0, pulse())
        select(250, plan.copy(speed = 1))
        assertEquals(0, pulse())
    }

    @Test fun menuAccumulatesLimitsBurstsAndRespondsImmediatelyToReversal() {
        fun turn(time: Long, axis: Float): Int {
            select(time, action = Action.MENU)
            return state.step(axis)
        }
        assertEquals(0, turn(0, -.4f))
        assertEquals(0, turn(20, -.4f))
        assertEquals(1, turn(40, -.4f))
        assertEquals(0, turn(60, -16f))
        assertEquals(-1, turn(70, 1f))
        assertEquals(0, turn(90, 1f))
        assertEquals(-1, turn(275, 1f))
        assertEquals(0, turn(800, -.5f))
        assertEquals(0, turn(1100, -.5f))
        assertEquals(1, turn(1120, -16f))
    }

    @Test fun feedbackRequiresMotionAndLocksAtEdgeUntilActuallyMoved() {
        select(0)
        assertEquals(Feedback.NONE, state.feedback(0, false))
        assertEquals(Feedback.NONE, state.feedback(4, false, 10f))
        assertEquals(Feedback.TICK, state.feedback(6, false, 10f))
        select(100)
        assertEquals(Feedback.NONE, state.feedback(10, false, 10f))
        select(250)
        assertEquals(Feedback.EDGE, state.feedback(0, true))
        select(900)
        assertEquals(Feedback.NONE, state.feedback(0, true))
        assertEquals(Feedback.NONE, state.feedback(0, false))
        assertEquals(Feedback.NONE, state.feedback(0, true))
        assertEquals(Feedback.TICK, state.feedback(-1, false))
        select(1200)
        assertEquals(Feedback.EDGE, state.feedback(0, true))
        select(2000, plan.copy(haptics = false))
        assertEquals(Feedback.NONE, state.feedback(200, false))
        assertEquals(Feedback.NONE, state.feedback(0, true))
    }

    @Test fun calibrationRejectsWrongDirectionAndMixedDevicesAndSupportsRetry() {
        val cal = CrownCalibration()
        fun sample(axis: Float, time: Long, fast: Boolean = false, source: Long = 1L) =
            cal.sample(axis, time, source, fast)
        assertEquals(CrownCalibration.Result.WRONG_DIRECTION, sample(1f, 10))
        sample(-1f, 100)
        assertEquals(CrownCalibration.Result.SLOWER, sample(-1f, 140))
        assertEquals(CrownCalibration.Result.CHANGED, sample(-2f, 410, source = 2L))
        sample(-16f, 420)
        sample(-1f, 700)
        assertTrue(cal.slowReady)
        sample(-1f, 800, true)
        sample(-1f, 1100, true)
        assertFalse(cal.ready)
        assertEquals(plan, cal.applyTo(plan))
        sample(-1f, 1160, true)
        sample(-1f, 1200, true)
        assertEquals(1f, cal.applyTo(plan).calibration, 0f)
        cal.retryFast()
        assertFalse(cal.ready)
        assertTrue(cal.slowReady)
        sample(-12f, 1300, true)
        assertEquals(.5f, cal.applyTo(plan).calibration, .0001f)
        assertEquals(CrownMode.CUSTOM, cal.applyTo(plan).mode)
    }
}
