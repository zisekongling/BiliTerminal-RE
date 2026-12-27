package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.LiquidGlassRecovery
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicitly opt in on an isolated unlocked device. Phase 2 is a separate process after force-stop. */
class LiquidGlassRecoveryDeviceTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private fun visualSettings(): ActivityScenario<SettingGroupActivity> =
        ActivityScenario.launch(Intent(inst.targetContext, SettingGroupActivity::class.java)
            .putExtra("group_type", "visual").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    @Test fun foregroundGlassHang() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("glassRecoveryPhase") == "stall")
        val prefs = SharedPreferencesUtil.sharedPreferences
        // This is the same preference write made by the confirmed visual-settings switch.
        inst.runOnMainSync { AppearanceManager.setLiquidGlass(true) }
        visualSettings().use {
            SystemClock.sleep(12_000)
            assertTrue("Responsive foreground must keep its glass", UiStyle.isLiquid())
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post {
                started.countDown()
                release.await(35, TimeUnit.SECONDS)
            }
            try {
                assertTrue(started.await(10, TimeUnit.SECONDS))
                val end = SystemClock.elapsedRealtime() + 27_000
                while (UiStyle.isLiquid() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100)
                assertFalse("Main thread did not respond; persist fallback before releasing it", UiStyle.isLiquid())
                assertTrue(prefs.getBoolean(LiquidGlassRecovery.NOTICE, false))
            } finally { release.countDown() }
        }
    }

    @Test fun newProcessUsesOrdinaryAppearanceWithoutClearingData() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("glassRecoveryPhase") == "restart")
        val prefs = SharedPreferencesUtil.sharedPreferences
        assertTrue("Run stall phase then force-stop app before this launch", prefs.getBoolean(LiquidGlassRecovery.NOTICE, false))
        assertTrue(prefs.contains(SettingsKeys.UI_LIQUID_GLASS))
        assertFalse(UiStyle.isLiquid())
        visualSettings().use {
            inst.waitForIdleSync()
            assertFalse(UiStyle.isLiquid())
            assertFalse("Notice consumed on responsive restart", prefs.getBoolean(LiquidGlassRecovery.NOTICE, false))
        }
    }
}
