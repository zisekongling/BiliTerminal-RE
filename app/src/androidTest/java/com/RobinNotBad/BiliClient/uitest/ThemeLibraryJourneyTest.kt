package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.ThemeLibraryPresentation
import com.RobinNotBad.BiliClient.activity.settings.ThemeLibraryPreviewActivity
import com.RobinNotBad.BiliClient.activity.settings.ThemeManagerActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.themeTrials
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Exercises the real picker, native preview and ActivityResult path. Never confirms a real theme. */
class ThemeLibraryJourneyTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun chooseRow(label: String) {
        val until = SystemClock.elapsedRealtime() + 5000
        while (SystemClock.elapsedRealtime() < until) {
            val root = inst.uiAutomation.rootInActiveWindow
            val row = root?.findAccessibilityNodeInfosByText(label)?.firstOrNull { it.text?.toString() == label }
            var target = row
            while (target != null && !target.isClickable) target = target.parent
            if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            // Inner text nodes are not all populated until a small watch has scrolled them onscreen.
            fun scroll(node: AccessibilityNodeInfo): Boolean {
                if (node.isScrollable && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true
                for (i in 0 until node.childCount) if (node.getChild(i)?.let(::scroll) == true) return true
                return false
            }
            if (root != null) scroll(root)
            SystemClock.sleep(80)
        }
        fail("Theme picker did not expose the requested row: " + label)
    }

    @Test fun choosePreviewTryCancelViaLibrary() {
        val context = inst.targetContext
        val store = AppThemeStore.get(context.filesDir)
        val before = store.currentConfig()
        assumeTrue("Do not disturb an existing trial", before.trial == null)
        val library = ThemeLibraryPresentation(store.registry.all(), before)
        val candidate = library.choices.first { it.manifest.id != before.activeThemeId }
        val name = if (library.choices.count { it.manifest.name == candidate.manifest.name } > 1)
            "${candidate.manifest.name} (${candidate.manifest.id})" else candidate.manifest.name
        val label = context.getString(R.string.text_theme_library_choice, name,
            context.getString(ThemeLibraryPresentation.sourceLabel(candidate)))
        val monitor = inst.addMonitor(ThemeLibraryPreviewActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(ThemeManagerActivity::class.java).use { scenario ->
                scenario.onActivity { it.findViewById<View>(R.id.btnChooseTheme).performClick() }
                chooseRow(label)
                val preview = inst.waitForMonitorWithTimeout(monitor, 5000) as? ThemeLibraryPreviewActivity
                assertNotNull(preview)
                inst.waitForIdleSync()
                inst.runOnMainSync {
                    checkNotNull(preview)
                    assertEquals(candidate.manifest.name, preview.findViewById<TextView>(R.id.previewThemeTitle).text)
                    assertTrue(preview.findViewById<View>(R.id.themeSampleCard).isShown)
                    assertEquals(before, store.currentConfig()) // just picking / previewing must not apply or start a timer
                    preview.findViewById<View>(R.id.btnTryTheme).performClick()
                }
                inst.waitForIdleSync()
                scenario.onActivity {
                    assertEquals(candidate.manifest.id, store.currentConfig().trial?.candidateThemeId)
                    assertEquals(before.activeThemeId, store.currentConfig().activeThemeId)
                    assertTrue(it.findViewById<View>(R.id.trialBannerCard).isShown)
                    assertTrue(it.findViewById<View>(R.id.btnSafeRecovery).isShown)
                    assertEquals(View.GONE, it.findViewById<View>(R.id.themeLibraryActions).visibility)
                    it.findViewById<View>(R.id.btnCancelTrial).performClick()
                }
                inst.waitForIdleSync()
                scenario.onActivity {
                    assertEquals(before.activeThemeId, store.currentConfig().activeThemeId)
                    assertNull(store.currentConfig().trial)
                    assertTrue(it.findViewById<View>(R.id.btnChooseTheme).isShown)
                }
            }
        } finally {
            inst.removeMonitor(monitor)
            inst.runOnMainSync {
                store.currentConfig().trial?.takeIf { it.candidateThemeId == candidate.manifest.id }?.let(themeTrials::cancel)
            }
        }
    }
}
