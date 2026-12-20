package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RelativeLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.message.InlinePrivateComposer
import com.RobinNotBad.BiliClient.activity.message.NativeToolSlots
import com.RobinNotBad.BiliClient.adapter.message.PrivateMsgAdapter
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import com.RobinNotBad.BiliClient.util.TerminalDialog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.roundToInt

/** Real production views with an empty adapter and a test receiver: no account, chat access or sending. */
class NativeMessagePresentationJourneyTest {
    @Test fun bubbleAndToolSlotsKeepHostActionsAndDraft() {
        ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scenario -> scenario.onActivity { host ->
            fun dp(size: Int) = (size * host.resources.displayMetrics.density).roundToInt()
            val spec = MessagePresentationV2.decode(JSONObject("""{"bubbleRadiusDp":17,"bubbleInsetDp":12,"rowGapDp":3,"toolColumns":2}"""))
            val rv = RecyclerView(host)
            val native = PrivateMsgAdapter(emptyList(), JSONArray(), host).createViewHolder(rv, 0)
            val themed = PrivateMsgAdapter(emptyList(), JSONArray(), host, spec).createViewHolder(rv, 0)
            assertEquals(dp(17).toFloat(), themed.textContentCard.radius, 1f)
            val margin = themed.textContentTv.layoutParams as ViewGroup.MarginLayoutParams
            assertEquals(dp(12), margin.leftMargin)
            assertEquals(dp(12), margin.rightMargin)
            assertEquals((native.textContentTv.layoutParams as ViewGroup.MarginLayoutParams).topMargin, margin.topMargin)
            MessagePresentationViews.spaceRows(rv, null)
            assertEquals(0, rv.itemDecorationCount)
            MessagePresentationViews.spaceRows(rv, spec.rowGapDp)
            assertEquals(1, rv.itemDecorationCount)

            val root = RelativeLayout(host)
            val launcher = Button(host)
            root.addView(rv, RelativeLayout.LayoutParams(-1, -1))
            root.addView(launcher, RelativeLayout.LayoutParams(-1, -2))
            host.setContentView(root)
            var picks = 0
            var emotes = 0
            val deliveries = mutableListOf<Pair<String, String?>>()
            val c = InlinePrivateComposer(host, root, rv, launcher, MessageComposerSpec(),
                jump = { fail("an incoming item must not jump while typing") },
                pickImage = { picks++ }, pickEmote = { emotes++ },
                send = { text, image -> deliveries += text to image }, toolColumns = 2)
            fun button(label: Int): Button {
                val result = ArrayList<View>()
                root.findViewsWithText(result, host.getString(label), View.FIND_VIEWS_WITH_TEXT)
                return result.filterIsInstance<Button>().single { it.text == host.getString(label) }
            }
            c.launcherClick()
            val edit = root.findViewById<EditText>(R.id.dm_inline_edit)
            edit.setText("hello"); edit.setSelection(2)
            button(R.string.dm_compose_more).performClick()
            val first = button(R.string.btn_image)
            val slots = first.parent.parent as NativeToolSlots
            fun measureSlots(width: Int) = slots.measure(
                View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            measureSlots(90)
            assertEquals(LinearLayout.VERTICAL, (first.parent as LinearLayout).orientation)
            measureSlots(900)
            if (host.resources.configuration.fontScale <= 1.25f)
                assertEquals(LinearLayout.HORIZONTAL, (first.parent as LinearLayout).orientation)
            assertSame(first, button(R.string.btn_image))
            first.performClick(); button(R.string.btn_emote).performClick()
            assertEquals(1, picks); assertEquals(1, emotes)
            c.setImage("local-fixture-only")
            assertTrue(c.incoming(false)); assertTrue(edit.hasFocus()); assertEquals(2, edit.selectionStart)
            c.sending(true)
            assertFalse(first.isEnabled); assertFalse(button(R.string.btn_send).isEnabled)
            c.sending(false); c.collapse(); c.launcherClick()
            assertSame(edit, root.findViewById<EditText>(R.id.dm_inline_edit))
            assertEquals("hello", edit.text.toString()); assertTrue(deliveries.isEmpty())
            button(R.string.btn_send).performClick()
            assertEquals(listOf("hello" to "local-fixture-only"), deliveries)
        } }
    }

    @Test fun importedOrdinaryDialogGeometryIsIgnoredByDestructiveMenuAndConfirm() {
        assumeTrue("clean emulator fixture only", InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "org.test.native_message_dialog"
        val store = AppThemeStore.get(ctx.filesDir)
        assumeTrue(store.currentConfig().trial == null && store.registry.get(id) == null)
        val data = JSONObject("""{"ordinaryDialog":{"panelRadiusDp":18,"rowGapDp":7,"rowMinHeightDp":64}}""")
        val def = ThemeDefinition(ThemeManifest(id = id, name = "Native geometry", author = "test", version = "1",
            requires = listOf(MessagePresentationV2.CAPABILITY), source = ThemeSource.IMPORTED),
            nativeModules = NativeThemeModules(message = MessagePresentationV2.decode(data)))
        try {
            assertTrue(AppThemeStore.importAndPersist(ctx.filesDir, ThemePackageCodec.encodeZip(def)).isSuccess)
            assertTrue(store.startTrial(id, SystemClock.elapsedRealtime(), 120_000))
            AppThemeStore.persistCurrent(ctx.filesDir)
            ActivityScenario.launch(AppearanceShowcaseActivity::class.java).use { scenario -> scenario.onActivity { host ->
                if (host.resolvedAppearance().watchComfort.nativeLayout) {
                    assertNull(host.activeDialogStyle(DialogPresentation.MENU)?.geometry)
                } else {
                    fun dp(size: Int) = (size * host.resources.displayMetrics.density).roundToInt()
                    var picks = 0
                    val ordinary = TerminalDialog.menu(host, "menu", listOf("a", "b")) { if (it == 1) picks++ }
                    ordinary.show()
                    val list = ordinary.findViewById<LinearLayout>(R.id.terminal_dialog_list)!!
                    val row = list.getChildAt(1)
                    assertTrue(row.minimumHeight >= dp(64))
                    assertEquals(dp(7), (row.layoutParams as LinearLayout.LayoutParams).topMargin)
                    row.performClick(); assertEquals(1, picks); assertFalse(ordinary.isShowing)
                    val danger = TerminalDialog.menu(host, "menu", listOf("a", "b"), setOf(1)) { picks++ }
                    danger.show()
                    val dRow = danger.findViewById<LinearLayout>(R.id.terminal_dialog_list)!!.getChildAt(1)
                    assertNotEquals(dp(7), (dRow.layoutParams as LinearLayout.LayoutParams).topMargin)
                    danger.cancel()
                    val confirm = TerminalDialog.confirm(host, "guard", "host-only") { picks++ }
                    confirm.show(); confirm.cancel(); assertEquals(1, picks)
                }
            } }
        } finally {
            if (store.currentConfig().trial?.candidateThemeId == id) store.cancelTrial()
            AppThemeStore.uninstallAndPersist(ctx.filesDir, id)
        }
    }
}
