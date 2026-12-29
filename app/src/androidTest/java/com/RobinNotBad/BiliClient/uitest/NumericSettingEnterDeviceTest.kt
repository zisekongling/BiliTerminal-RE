package com.RobinNotBad.BiliClient.uitest

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import org.junit.Assert.*
import org.junit.Test

/** 真实设置行、EditText 与 Android 焦点机制；故意构造拒绝焦点的下一控件。 */
class NumericSettingEnterDeviceTest {
    private class FocusHost(context: Context) : LinearLayout(context) {
        var editor: EditText? = null
        var next: View? = null
        var searches = 0
        init { orientation = VERTICAL }
        override fun focusSearch(focused: View, direction: Int): View? {
            if (focused === editor && direction == FOCUS_DOWN) {
                searches++
                return next
            }
            return super.focusSearch(focused, direction)
        }
    }

    private fun fixture(
        section: SettingSection,
        acceptFocus: Boolean,
        run: (FocusHost, SettingsAdapter, androidx.recyclerview.widget.RecyclerView.ViewHolder) -> Unit,
    ) {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("仅限隔离测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        ActivityScenario.launch<SettingMainActivity>(
            Intent(inst.targetContext, SettingMainActivity::class.java)
        ).use { scene ->
            scene.onActivity { activity ->
                val host = FocusHost(activity)
                val list = mutableListOf(section)
                val adapter = SettingsAdapter(activity, list)
                val holder = adapter.onCreateViewHolder(host, adapter.getItemViewType(0))
                adapter.onBindViewHolder(holder, 0)
                host.addView(holder.itemView)
                host.next = View(activity).apply {
                    isFocusable = acceptFocus
                    isFocusableInTouchMode = acceptFocus
                }
                host.addView(host.next, LinearLayout.LayoutParams(100, 100))
                activity.setContentView(host)
                run(host, adapter, holder)
            }
        }
    }

    private fun FocusHost.focusInput(input: EditText) {
        editor = input
        assertTrue(input.requestFocus())
        assertTrue(input.isFocused)
        assertFalse(input.hasOnClickListeners())
        assertSame(next, input.focusSearch(View.FOCUS_DOWN))
        searches = 0
    }

    private fun press(input: EditText, flags: Int = 0, upFlags: Int = flags) {
        val now = SystemClock.uptimeMillis()
        val device = if (flags and KeyEvent.FLAG_EDITOR_ACTION != 0) KeyCharacterMap.VIRTUAL_KEYBOARD else 0
        assertTrue(input.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN,
            KeyEvent.KEYCODE_ENTER, 0, 0, device, 0, flags)))
        // API27 的 TextView 合成 UP 可能使用另一 downTime、共享 eventTime。
        val generated = flags and KeyEvent.FLAG_EDITOR_ACTION != 0
        assertTrue(input.dispatchKeyEvent(KeyEvent(if (generated) now + 10 else now,
            if (generated) now else now + 10, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER,
            0, 0, device, 0, upFlags)))
    }

    private fun section(type: String = "input_int", onSave: (String) -> Unit = {}) =
        SettingSection(type, "测试数值", "re_test_numeric_enter", "", "10",
            SettingsAdapter.InputExtra(onSave) { 10 })

    @Test fun numericEnterRejectsFocusWithoutCrashingAndKeepsSavedValue() {
        var saved = ""
        fixture(section { saved = it }, false) { host, _, holder ->
            val input = (holder as SettingsAdapter.InputHolder).input
            host.focusInput(input)
            assertFalse(host.next!!.requestFocus(View.FOCUS_DOWN))
            input.setText("15")
            press(input)
            assertEquals(1, host.searches)
            assertTrue(input.isFocused)
            assertEquals("15", saved)
        }
    }

    @Test fun numericEnterPreservesNormalFocusAdvanceAndRealImeDone() {
        var saved = ""
        fixture(section("input_float") { saved = it }, true) { host, _, holder ->
            val input = (holder as SettingsAdapter.InputHolder).input
            host.focusInput(input)
            input.setText("1.5")
            input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
            assertEquals(0, host.searches)
            assertTrue(input.isFocused)
            press(input)
            assertTrue(host.next!!.isFocused)
            assertEquals(1, host.searches)
            assertEquals("1.5", saved)
        }
    }

    @Test fun generatedAndCanceledEnterAreHandledSafely() {
        fixture(section("input_digits"), false) { host, _, holder ->
            val input = (holder as SettingsAdapter.InputHolder).input
            host.focusInput(input)
            press(input, KeyEvent.FLAG_EDITOR_ACTION or KeyEvent.FLAG_SOFT_KEYBOARD)
            assertEquals(1, host.searches)
            assertTrue(input.isFocused)
            press(input, 0, KeyEvent.FLAG_CANCELED)
            assertEquals(1, host.searches)
            press(input, 0, KeyEvent.FLAG_KEEP_TOUCH_MODE or KeyEvent.FLAG_SOFT_KEYBOARD)
            assertEquals(2, host.searches)
            assertTrue(input.isFocused)
        }
    }

    @Test fun heldEnterCannotNavigateReboundEditorAndFreshMultilineStillAcceptsEnter() {
        var saved = ""
        fixture(section(), true) { host, adapter, rawHolder ->
            val holder = rawHolder as SettingsAdapter.InputHolder
            val input = holder.input
            host.focusInput(input)
            val now = SystemClock.uptimeMillis()
            assertTrue(input.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0)))
            (adapter.list as MutableList<SettingSection>)[0] = section("input_string") { saved = it }
            adapter.onBindViewHolder(holder, 0)
            input.setText("keep")
            input.setSelection(input.length())
            assertTrue(input.dispatchKeyEvent(KeyEvent(now, now + 30, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 1)))
            assertTrue(input.dispatchKeyEvent(KeyEvent(now, now + 40, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0)))
            assertEquals(0, host.searches)
            assertEquals("keep", input.text.toString())
            val fresh = now + 100
            input.dispatchKeyEvent(KeyEvent(fresh, fresh, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0))
            input.dispatchKeyEvent(KeyEvent(fresh, fresh + 10, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0))
            assertEquals("keep\n", saved)
            assertEquals(0, host.searches)
        }
    }

    @Test fun pairAndTripleNumericRowsUseTheSameGuard() {
        val pair = SettingSection("pair_input", "两格数值", "re_test_pair", "", "0",
            SettingsAdapter.PairInputExtra("re_test_pair_a", "re_test_pair_b", 1, 2) { _, _ -> })
        val triple = SettingSection("triple_input", "三格数值", "re_test_triple", "", "0",
            SettingsAdapter.TripleInputExtra("re_test_triple_a", "re_test_triple_b", "re_test_triple_c", 1, 2, 3) { _, _ -> })
        for (section in listOf(pair, triple)) {
            fixture(section, false) { host, _, holder ->
                val inputs = when (holder) {
                    is SettingsAdapter.PairInputHolder -> listOf(holder.first, holder.second)
                    is SettingsAdapter.TripleInputHolder -> listOf(holder.first, holder.second, holder.third)
                    else -> error("unexpected holder")
                }
                for (input in inputs) {
                    host.focusInput(input)
                    press(input)
                    assertEquals(1, host.searches)
                    assertTrue(input.isFocused)
                }
            }
        }
    }
}
