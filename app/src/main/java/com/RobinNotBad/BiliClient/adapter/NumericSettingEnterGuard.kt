package com.RobinNotBad.BiliClient.adapter

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText

/**
 * 数字设置输入时已由 TextWatcher 即时保存，无需 Enter 再提交。
 * Android 的 TextView.onKeyUp 会在单行编辑器上尝试 FOCUS_DOWN；
 * 下一控件拒绝焦点时（例如列表刚重绑）会直接抛 IllegalStateException。
 * 只接管数字框的无修饰 Enter，保留正常焦点前进与真实 IME Done。
 */
internal class NumericSettingEnterGuard(private val input: EditText) : View.OnKeyListener {
    private data class Press(
        val downTime: Long,
        val eventTime: Long,
        val deviceId: Int,
        val source: Int,
        val flags: Int,
        val binding: Long?,
    ) {
        fun matches(event: KeyEvent): Boolean =
            deviceId == event.deviceId && source == event.source &&
                flags == (event.flags and IDENTITY_FLAGS) &&
                (downTime == event.downTime ||
                    (flags and KeyEvent.FLAG_EDITOR_ACTION != 0 && eventTime == event.eventTime))
    }

    private var binding = 0L
    private var held: Press? = null

    init {
        input.setOnKeyListener(this)
    }

    // 保留旧按键身份直到松手，避免长按中的重绑把这次 Enter 导航到新行。
    fun rebind() { binding++ }

    override fun onKey(view: View, keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ENTER) return false
        val press = held
        val matches = press?.matches(event) == true
        val numeric = event.hasNoModifiers() &&
            input.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_NUMBER &&
            input.imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_DONE &&
            input.isEnabled && input.keyListener != null && !input.hasOnClickListeners()

        if (event.action == KeyEvent.ACTION_DOWN) {
            if (matches) return true
            if (!numeric) return false
            held = Press(event.downTime, event.eventTime, event.deviceId, event.source,
                event.flags and IDENTITY_FLAGS,
                binding.takeIf { event.repeatCount == 0 && !event.isCanceled && input.isFocused })
            return true
        }
        if (event.action != KeyEvent.ACTION_UP) return false

        if (matches) {
            held = null
            if (press?.binding != binding || !numeric) return true
        } else {
            if (!numeric) return false
            // 不让未找到属主的 IME 合成 UP 或不匹配的旧按键从新行导航。
            if (press != null || event.flags and KeyEvent.FLAG_EDITOR_ACTION != 0) return true
        }
        if (event.isCanceled || !input.isFocused) return true

        // 与原生一致：正常目标仍然前进；拒绝或无目标时留在编辑框。
        if (input.focusSearch(View.FOCUS_DOWN)?.requestFocus(View.FOCUS_DOWN) == true) return true
        if (event.flags and KeyEvent.FLAG_EDITOR_ACTION != 0 && input.windowToken != null) {
            val ime = input.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            if (ime?.isActive(input) == true) ime.hideSoftInputFromWindow(input.windowToken, 0)
        }
        return true
    }

    private companion object {
        // Android 8.1 生成的 editor action UP 可能改变 downTime、保留 eventTime。
        // 只按 FLAG_EDITOR_ACTION 区分编辑动作与普通按键，避免按住期间触屏或输入法
        // 增减 FLAG_KEEP_TOUCH_MODE / FLAG_SOFT_KEYBOARD 导致正常 UP 被吞且 held 残留。
        const val IDENTITY_FLAGS = KeyEvent.FLAG_EDITOR_ACTION
    }
}
