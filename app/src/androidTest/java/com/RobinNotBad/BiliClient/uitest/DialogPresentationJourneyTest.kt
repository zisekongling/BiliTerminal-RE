package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import com.RobinNotBad.BiliClient.util.TerminalDialog
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class DialogPresentationJourneyTest {
    @Test fun actualShareAndAlertKeepNativeSemanticsWhileConfirmStaysUnstyled() {
        assumeTrue("仅空白测试设备", InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "org.test.dialog_journey"
        val store = AppThemeStore.get(ctx.filesDir)
        assumeTrue(store.currentConfig().trial == null && store.registry.get(id) == null)
        val def = ThemeDefinition(ThemeManifest(id = id, name = "Dialog sample", author = "test",
            version = "1", requires = listOf(DialogPresentation.CAPABILITY), source = ThemeSource.IMPORTED),
            dialogPresentation = DialogPresentation(mapOf(
                "notice" to DialogLayout(titleAlign = "center", closeLabel = "close"),
                "share" to DialogLayout(layout = "cards", icons = "host")
            )))
        try {
            assertTrue(AppThemeStore.importAndPersist(ctx.filesDir, ThemePackageCodec.encodeZip(def)).isSuccess)
            assertTrue(store.startTrial(id, SystemClock.elapsedRealtime(), 120_000L))
            AppThemeStore.persistCurrent(ctx.filesDir)
            ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scenario ->
                scenario.onActivity { host ->
                    val info = TerminalDialog.alert(host, "Host title", "Host message")
                    info.show()
                    assertEquals(Gravity.CENTER_HORIZONTAL,
                        info.findViewById<TextView>(R.id.terminal_dialog_title)!!.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
                    val close = info.findViewById<LinearLayout>(R.id.terminal_dialog_buttons)!!.getChildAt(1) as TextView
                    assertEquals(host.getString(R.string.btn_theme_safe_close), close.text)
                    close.performClick()
                    assertFalse(info.isShowing)

                    var picked = -1
                    val share = TerminalDialog.shareMenu(host, "Share", listOf("Native item"),
                        listOf(R.drawable.icon_menu_message)) { picked = it }
                    share.show()
                    val row = share.findViewById<LinearLayout>(R.id.terminal_dialog_list)!!.getChildAt(0)
                    val text = row.findViewById<TextView>(R.id.terminal_item_text)
                    assertEquals("Native item", text.text)
                    assertNotNull(text.compoundDrawablesRelative[0])
                    row.performClick()
                    assertEquals(0, picked)
                    assertFalse(share.isShowing)

                    var confirmed = false
                    val guard = TerminalDialog.confirm(host, "Guard", "Native confirmation") { confirmed = true }
                    guard.show()
                    val title = guard.findViewById<TextView>(R.id.terminal_dialog_title)!!
                    assertFalse(title.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.CENTER_HORIZONTAL)
                    guard.cancel()
                    assertFalse(confirmed)
                }
            }
        } finally {
            if (store.currentConfig().trial?.candidateThemeId == id) store.cancelTrial()
            AppThemeStore.uninstallAndPersist(ctx.filesDir, id)
        }
    }
}
