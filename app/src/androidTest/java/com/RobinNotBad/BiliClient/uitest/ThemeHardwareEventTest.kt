package com.RobinNotBad.BiliClient.uitest

import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeHardwareInput
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 真实 Android 事件模型；不需要全局输入注入、系统权限或修改设备设置。 */
class ThemeHardwareEventTest {
    private fun key(code: Int, source: Int, modifiers: Int = 0) =
        KeyEvent(10, 10, KeyEvent.ACTION_DOWN, code, 0, modifiers, 3, 0, 0, source)

    @Test fun directionsOnlyFromDpadNotSystemKeysOrKeyboard() {
        assertTrue(ThemeHardwareInput.isDpad(key(KeyEvent.KEYCODE_DPAD_RIGHT, InputDevice.SOURCE_DPAD)))
        assertTrue(ThemeHardwareInput.isDpad(key(KeyEvent.KEYCODE_DPAD_CENTER, InputDevice.SOURCE_DPAD)))
        for (code in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_POWER))
            assertFalse(ThemeHardwareInput.isDpad(key(code, InputDevice.SOURCE_DPAD)))
        assertFalse(ThemeHardwareInput.isDpad(key(KeyEvent.KEYCODE_DPAD_LEFT, InputDevice.SOURCE_KEYBOARD)))
        assertFalse(ThemeHardwareInput.isDpad(key(KeyEvent.KEYCODE_DPAD_LEFT, InputDevice.SOURCE_DPAD, KeyEvent.META_SHIFT_ON)))
    }

    @Test fun onlyCrownScrollAccepted() {
        assumeTrue(Build.VERSION.SDK_INT >= 26)
        fun axis(source: Int, action: Int, modifiers: Int = 0): Float? {
            val points = arrayOf(MotionEvent.PointerProperties().apply { id = 0 })
            val data = arrayOf(MotionEvent.PointerCoords().apply { setAxisValue(MotionEvent.AXIS_SCROLL, 1f) })
            val e = MotionEvent.obtain(1, 1, action, 1, points, data, modifiers, 0, 1f, 1f, 1, 0, source, 0)
            return try { ThemeHardwareInput.crownAxis(e) } finally { e.recycle() }
        }
        assertEquals(1f, axis(InputDevice.SOURCE_ROTARY_ENCODER, MotionEvent.ACTION_SCROLL))
        assertNull(axis(InputDevice.SOURCE_MOUSE, MotionEvent.ACTION_SCROLL))
        assertNull(axis(InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.ACTION_DOWN))
        assertNull(axis(InputDevice.SOURCE_ROTARY_ENCODER, MotionEvent.ACTION_SCROLL, KeyEvent.META_SHIFT_ON))
    }
}
