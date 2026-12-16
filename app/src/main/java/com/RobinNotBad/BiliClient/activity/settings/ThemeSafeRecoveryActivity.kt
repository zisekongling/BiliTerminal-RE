package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.CardStrokeStyle
import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.CornerStyle
import com.RobinNotBad.BiliClient.ui.appearance.GlassPreset
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.RobinNotBad.BiliClient.ui.appearance.TextLineSpacing
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.theme.PageAppearanceContext
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 独立主题安全恢复界面（P6 安全兜底）。
 *
 * ## 为什么刻意不继承 `BaseActivity` 且不读取任何应用主题资源
 * 当外部主题或异常外观组合导致文字不可见、布局错乱或连续启动崩溃时，
 * 任何依赖当前主题属性或外部资源的页面都可能无法打开。本页仅使用系统
 * `@android:style/Theme.Black.NoTitleBar` 与高对比度固定黑底白字，确保始终可达可操作。
 */
class ThemeSafeRecoveryActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val density = resources.displayMetrics.density
        val pad = (14 * density).toInt()
        val gap = (10 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(this).apply {
            text = getString(R.string.pagename_theme_safe_recovery)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val desc = TextView(this).apply {
            text = getString(R.string.desc_theme_safe_recovery)
            setTextColor(0xFFCCCCCC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, gap, 0, gap)
        }

        val btnRecoverAll = Button(this).apply {
            text = getString(R.string.btn_theme_safe_recover_default)
            setBackgroundColor(0xFF263238.toInt())
            setTextColor(Color.WHITE)
            setOnClickListener {
                recoverToBuiltinDefault()
                MsgUtil.showMsg(getString(R.string.msg_theme_safe_recovered))
                finish()
            }
        }

        val btnClearFontBg = Button(this).apply {
            text = getString(R.string.btn_theme_safe_clear_font_bg)
            setBackgroundColor(0xFF1F2429.toInt())
            setTextColor(Color.WHITE)
            setOnClickListener {
                AppearanceManager.clearFontPath()
                AppearanceManager.clearBackgroundPath()
                AppearanceManager.setBackgroundList(emptyList())
                PageAppearanceContext.clearCache()
                MsgUtil.showMsg(getString(R.string.msg_theme_safe_cleared_font_bg))
            }
        }

        val btnClose = Button(this).apply {
            text = getString(R.string.btn_theme_safe_close)
            setBackgroundColor(0xFF141414.toInt())
            setTextColor(0xFFBBBBBB.toInt())
            setOnClickListener { finish() }
        }

        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = gap }

        root.addView(title)
        root.addView(desc)
        root.addView(btnRecoverAll, lp)
        root.addView(btnClearFontBg, lp)
        root.addView(btnClose, lp)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(root)
        }
        setContentView(scroll)
    }

    private fun recoverToBuiltinDefault() {
        AppearanceManager.setTheme(ColorScheme.THEME_DEFAULT)
        AppearanceManager.setUiStyle(UiStyle.DEFAULT)
        AppearanceManager.setColorMode(ColorMode.DEFAULT)
        AppearanceManager.setMenuStyle(MenuStyle.DEFAULT)
        AppearanceManager.setCornerRadius(CornerStyle.DEFAULT)
        AppearanceManager.setCardStroke(CardStrokeStyle.DEFAULT)
        AppearanceManager.setTextLineSpacing(TextLineSpacing.DEFAULT)
        AppearanceManager.setVideoCardStyle(CardStyle.DEFAULT)
        AppearanceManager.setGlassComponents(GlassStyle.DEFAULT)
        AppearanceManager.setGlassPreset(GlassPreset.DEFAULT)
        AppearanceManager.setAmbientGlow(false)
        AppearanceManager.clearFontPath()
        AppearanceManager.clearBackgroundPath()
        AppearanceManager.setBackgroundList(emptyList())
        PageAppearanceContext.clearCache()
        BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
        ColorMode.applyGlobal()
    }
}
