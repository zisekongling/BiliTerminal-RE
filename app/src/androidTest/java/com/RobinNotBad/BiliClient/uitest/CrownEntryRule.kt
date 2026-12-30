package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.RobinNotBad.BiliClient.util.SettingsKeys as Keys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource

/** 只临时覆盖用例需要的设置。通过窗口分发，不能拿应用的位移计算代替被测代码。 */
class CrownEntryRule : ExternalResource() {
    private val prefs get() = SharedPreferencesUtil.getSharedPreferences()
    private val keys = listOf(
        Keys.UI_ROTATORY_ENABLE, Keys.CROWN_MODE, Keys.CROWN_BASE, Keys.CROWN_SPEED,
        Keys.CROWN_REVERSE, Keys.CROWN_HAPTICS, Keys.CROWN_IMAGE_ZOOM, Keys.CROWN_IMAGE_STEP,
        Keys.CROWN_ZOOM_REVERSE, Keys.UI_ROTATORY_SENSITIVITY_COMMENT, Keys.UI_ROTATORY_SENSITIVITY_GENERAL
    )
    private lateinit var saved: Map<String, *>

    override fun before() {
        saved = prefs.all.filterKeys { it in keys }
        assertTrue(prefs.edit().putBoolean(Keys.UI_ROTATORY_ENABLE, true)
            .putString(Keys.CROWN_MODE, "MANUAL").putString(Keys.CROWN_BASE, "oppo")
            .putInt(Keys.CROWN_SPEED, 2).putBoolean(Keys.CROWN_REVERSE, false)
            .putBoolean(Keys.CROWN_HAPTICS, false).putBoolean(Keys.CROWN_IMAGE_ZOOM, true)
            .putFloat(Keys.CROWN_IMAGE_STEP, 1.25f).putBoolean(Keys.CROWN_ZOOM_REVERSE, false)
            .putInt(Keys.UI_ROTATORY_SENSITIVITY_COMMENT, 100)
            .putInt(Keys.UI_ROTATORY_SENSITIVITY_GENERAL, 100).commit())
    }

    override fun after() {
        val editor = prefs.edit()
        for (key in keys) when (val value = saved[key]) {
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            is Long -> editor.putLong(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            null -> editor.remove(key)
        }
        assertTrue(editor.commit())
    }

    fun turn(activity: Activity, axis: Float) {
        val now = SystemClock.uptimeMillis()
        val coords = MotionEvent.PointerCoords().apply { setAxisValue(MotionEvent.AXIS_SCROLL, axis) }
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }), arrayOf(coords),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_ROTARY_ENCODER, 0)
        try {
            assertTrue("窗口未消费表冠输入", activity.dispatchGenericMotionEvent(event))
        } finally {
            event.recycle()
        }
    }
}
