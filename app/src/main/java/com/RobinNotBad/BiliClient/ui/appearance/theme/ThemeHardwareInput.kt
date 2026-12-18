package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.AbsSeekBar
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.widget.RotaryEncoderSupport
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import kotlin.math.roundToInt

/** 仅当前窗口且由用户显式开启。不会注册系统监听器或取走原生无障碍、编辑器的输入。 */
object ThemeHardwareInput {
    internal fun mayUse(activity: Activity): Boolean {
        if (!activity.hasWindowFocus() || activity.isFinishing || activity.isDestroyed ||
            !SharedPreferencesUtil.getBoolean(SettingsKeys.THEME_HARDWARE_INPUT, false)) return false
        val focus = activity.currentFocus
        if (focus?.onCheckIsTextEditor() == true || focus is AbsSeekBar) return false
        val accessibility = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        return accessibility != null && !accessibility.isEnabled
    }

    fun crownAxis(event: MotionEvent): Float? {
        if (Build.VERSION.SDK_INT < 26 || event.metaState != 0 ||
            !RotaryEventPolicy.isRotaryEvent(event.actionMasked, event.source)) return null
        return RotaryEventPolicy.rawScrollRatio(event.getAxisValue(MotionEvent.AXIS_SCROLL),
            event.getAxisValue(MotionEvent.AXIS_VSCROLL)).takeIf { it.isFinite() && it != 0f }
    }

    // 不从未经选择的父包继承按键映射。按页覆盖／试用撤销在下一个输入事件自然生效。
    internal fun definition(activity: Activity, page: String): ThemeDefinition? {
        if (!mayUse(activity) || !AppThemeStore.hasActivePluginOverrides(activity.filesDir)) return null
        val store = AppThemeStore.get(activity.filesDir)
        val cfg = store.currentConfig()
        val id = cfg.pageThemeOverrides[page] ?: cfg.effectiveThemeId
        return store.registry.get(id)?.takeIf { it.hardwareInput != null }
    }

    fun scrollList(activity: Activity, page: String?, event: MotionEvent): Boolean {
        if (page == null || page !in ThemeHardwareSpec.LIST_PAGES) return false
        val axis = crownAxis(event) ?: return false
        val dp = definition(activity, page)?.hardwareInput?.listStepDp ?: return false
        if (RotaryEncoderSupport.isEnabled() || RotaryEncoderSupport.isCompatMode()) return false
        val list = activity.findViewById<View>(R.id.recyclerView) as? RecyclerView ?: return false
        if (!list.isShown || !list.isAttachedToWindow) return false
        // 焦点位于页头等独立区域时让其处理表冠，不隔着工具栏滚动列表。
        val focus = activity.currentFocus
        if (focus != null && focus !== activity.window.decorView && !list.hasFocus()) return false
        val dy = (-axis.coerceIn(-3f, 3f) * dp * list.resources.displayMetrics.density).roundToInt()
            .coerceIn(-list.height.coerceAtLeast(0), list.height.coerceAtLeast(0))
        if (dy == 0 || !list.canScrollVertically(if (dy > 0) 1 else -1)) return false
        list.scrollBy(0, dy)
        return true
    }

    fun isDpad(event: KeyEvent): Boolean = event.hasNoModifiers() &&
        event.isFromSource(InputDevice.SOURCE_DPAD) && when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER -> true
            else -> false
        }
}
