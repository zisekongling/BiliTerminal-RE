package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.DisguiseSilencer
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import kotlin.math.min
import kotlin.math.roundToInt

/** 提示仅附着到当前 Activity 的内容树，不建新窗口、不申请悬浮窗权限、不回调插件。 */
internal class InAppNoticePresenter(
    private val activity: Activity,
    private val listenForShake: (View, () -> Unit) -> (() -> Unit)? = { target, dismiss ->
        ForegroundNoticeShake.start(target, dismiss)?.let { it::stop }
    }
) {
    private var shown: TextView? = null
    private var expiry: Runnable? = null

    private var stopShake: (() -> Unit)? = null
    private data class Options(val style: InAppNoticePresentation, val shake: Boolean)

    fun clear() {
        stopShake?.invoke(); stopShake = null
        val v = shown ?: return
        expiry?.let(v::removeCallbacks)
        expiry = null
        shown = null
        (v.parent as? FrameLayout)?.removeView(v)
    }

    private fun spec(page: String?): Options? {
        if (!InAppNoticePresentation.supportsPage(page) || !activity.hasWindowFocus() ||
            activity.isFinishing || activity.isDestroyed || DisguiseSilencer.isActive()) return null
        val a11y = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (a11y?.isEnabled == true) return null // 保留原生播报和无障碍时长
        if (!AppThemeStore.hasActivePluginOverrides(activity.filesDir)) return null
        val store = AppThemeStore.get(activity.filesDir)
        val cfg = store.currentConfig()
        val id = cfg.pageThemeOverrides[page] ?: cfg.effectiveThemeId
        val def = store.registry.get(id) ?: return null
        val style = def.noticePresentation?.takeIf { InAppNoticePresentation.CAPABILITY in def.manifest.requires && it.valid() } ?: return null
        val permitsShake = InAppNoticePresentation.SHAKE in def.manifest.optional || InAppNoticePresentation.SHAKE in def.manifest.requires
        return Options(style, permitsShake && SharedPreferencesUtil.getBoolean(SettingsKeys.THEME_NOTICE_SHAKE_ENABLE, false))
    }

    /** 只接入宿主已标记的反馈，错误、警告或可操作提示不应调用此方法。 */
    fun passive(page: String?, text: CharSequence, ageMs: Long): Boolean {
        val options = spec(page) ?: return false
        val remaining = options.style.remainingMs(text.length, ageMs, 1950)
        if (remaining == 0) return true // 不回放已过期的粘性事件
        return display(options.style, text, remaining, options.shake, null)
    }

    /** 标签、跳转由宿主固定，主题不接触账号、发送者、未读数或消息内容。 */
    fun unread(page: String?, stillAllowed: () -> Boolean, openInbox: () -> Unit) {
        if (!stillAllowed()) return
        val style = spec(page)?.style?.takeIf { it.unreadHint } ?: return
        val revision = AppThemeStore.storeRevision()
        val label = activity.getString(R.string.theme_notice_open_inbox)
        display(style, label, style.remainingMs(label.length, 0, 4500)) {
            if (stillAllowed() && revision == AppThemeStore.storeRevision() && spec(page)?.style?.unreadHint == true) openInbox()
        }
    }

    internal fun display(style: InAppNoticePresentation, text: CharSequence, durationMs: Int,
                        shakeEnabled: Boolean = false, onClick: (() -> Unit)?): Boolean {
        val root = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return false
        if (!root.isShown || root.width <= 0 || root.height <= 0) return false
        // 不覆盖当前原生提示条上的警告、关闭或撤销操作。
        if (root.findViewById<View>(com.google.android.material.R.id.snackbar_text)?.isShown == true) return false
        val dm = activity.resources.displayMetrics
        fun dp(value: Int) = (value * dm.density).roundToInt()
        // 沉浸式窗口可能延伸至系统栏。在当前可视区域及圆屏安全弦宽内排布。
        val visible = Rect().also(root::getWindowVisibleDisplayFrame)
        val origin = IntArray(2).also(root::getLocationOnScreen)
        val topInset = maxOf(0, visible.top - origin[1])
        val bottomInset = maxOf(0, origin[1] + root.height - visible.bottom)
        val availableHeight = root.height - topInset - bottomInset
        if (availableHeight <= 0) return false
        val screen = ScreenProfileFactory.fromContext(activity)
        val round = screen.shape == ScreenShape.ROUND || (screen.shape == ScreenShape.SQUARE && screen.roundAdaptEnabled)
        val edgeSpace = if (round) maxOf(dp(8), (availableHeight * .16f).roundToInt()) else dp(8)
        val width = min(dp(440), (root.width * if (round) .64f else .88f).roundToInt())
        if (width < dp(64)) return false

        val chip = if (onClick == null) TextView(activity) else Button(activity)
        chip.setAllCaps(false)
        chip.gravity = Gravity.CENTER
        chip.text = text
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        chip.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        val bg = Color.parseColor(style.background)
        chip.setTextColor(InAppNoticePresentation.foreground(bg))
        chip.background = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = dp(if (style.form == "capsule") 32 else 7).toFloat()
        }
        chip.setPadding(dp(10), dp(5), dp(10), dp(5))
        chip.minWidth = 0
        chip.minimumWidth = 0
        chip.maxWidth = width
        chip.isLongClickable = false
        if (onClick == null) {
            chip.isFocusable = false
            chip.isClickable = false
        } else {
            chip.minHeight = dp(48)
            chip.minimumHeight = dp(48)
            chip.isFocusable = true
            chip.setOnClickListener { clear(); onClick() }
        }
        val banner = style.form == "banner"
        chip.measure(View.MeasureSpec.makeMeasureSpec(width, if (banner) View.MeasureSpec.EXACTLY else View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        if (chip.measuredHeight + edgeSpace > availableHeight / 2) return false // 内容或字号过大时回退原生
        val top = style.edge == "top"
        val params = FrameLayout.LayoutParams(if (banner) width else FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or if (top) Gravity.TOP else Gravity.BOTTOM)
        params.topMargin = topInset + edgeSpace
        params.bottomMargin = bottomInset + edgeSpace
        clear()
        root.addView(chip, params)
        shown = chip
        if (onClick == null && shakeEnabled) {
            stopShake = listenForShake(chip) {
                if (shown === chip && activity.hasWindowFocus()) clear()
            }
        }
        val timeout = Runnable { if (shown === chip) clear() }
        expiry = timeout
        chip.postDelayed(timeout, durationMs.toLong())
        return true
    }
}
