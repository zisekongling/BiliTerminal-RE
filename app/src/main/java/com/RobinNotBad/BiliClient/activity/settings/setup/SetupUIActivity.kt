package com.RobinNotBad.BiliClient.activity.settings.setup

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.ImageView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.settings.GROUP_ROUND_ADAPT
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.ThemeTint
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiScaleInput

class SetupUIActivity : BaseActivity() {

    private lateinit var uiScaleInput: EditText
    private lateinit var uiPaddingH: EditText
    private lateinit var uiPaddingV: EditText
    private var loadedPaddingVText: String = "0"

    /** 从「圆屏适配」二级页返回后，同步刷新可能被一键开启/关闭改写过的边距框。 */
    private val roundAdaptLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        loadPaddingInputs()
    }

    @SuppressLint("MissingInflatedId", "SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup_ui)

        uiScaleInput = findViewById(R.id.ui_scale_input)
        uiScaleInput.setText(SharedPreferencesUtil.getFloat(SettingsKeys.DPI, 1f).toString())

        uiPaddingH = findViewById(R.id.ui_padding_horizontal)
        uiPaddingV = findViewById(R.id.ui_padding_vertical)
        loadPaddingInputs()

        findViewById<ImageView>(R.id.round_adapt_icon)?.let { icon ->
            val tintColor = ThemeAttrs.color(
                this,
                android.R.attr.colorForeground,
                ContextCompat.getColor(this, R.color.text_primary)
            )
            icon.setImageDrawable(ThemeTint.tinted(this, R.drawable.icon_setting_layout_fit, tintColor))
        }
        findViewById<android.view.View>(R.id.card_round_adapt).setOnClickListener {
            roundAdaptLauncher.launch(
                Intent(this@SetupUIActivity, SettingGroupActivity::class.java).apply {
                    putExtra("group_type", GROUP_ROUND_ADAPT)
                    putExtra("group_title", getString(R.string.section_ui_round))
                }
            )
        }

        findViewById<android.view.View>(R.id.preview).setOnClickListener {
            save()
            val intent = Intent()
            intent.setClass(this@SetupUIActivity, UIPreviewActivity::class.java)
            startActivity(intent)
        }

        findViewById<android.view.View>(R.id.confirm).setOnClickListener {
            save()
            val intent = Intent()
            intent.setClass(this@SetupUIActivity, IntroductionActivity::class.java)
            startActivity(intent)
            finish()
        }

        findViewById<android.view.View>(R.id.reset).setOnClickListener {
            RoundScreenCompat.applyAllRoundAdaptations(false)
            // 同时恢复系统 DPI 基准与 1 倍界面大小（反馈 #225）。
            AppearanceManager.setDisplayScale(uiScale = 1f, densityDpi = UiScaleInput.DENSITY_UNSET)
            BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
            uiScaleInput.setText("1.0")
            loadPaddingInputs()
            MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_002))
            recreate()
        }
    }

    private fun loadPaddingInputs() {
        uiPaddingH.setText(SharedPreferencesUtil.getInt(SettingsKeys.PADDING_H, 0).toString())
        // 「界面边距」拆成横向 / 上 / 下三格之后（反馈 #480），引导页仍只给「横向」与「纵向」两个框：
        // 这里显示上边距（没设过就回落旧键），用户未修改此框时不覆写下边距，避免冲掉一键圆屏的「上3下0」。
        val vText = SharedPreferencesUtil.getInt(
            SettingsKeys.PADDING_TOP,
            SharedPreferencesUtil.getInt(SettingsKeys.PADDING_V, 0)
        ).toString()
        loadedPaddingVText = vText
        uiPaddingV.setText(vText)
    }

    /** 保存倍率和边距。预览与确认都按已选的绝对 DPI 或系统 DPI 乘以界面倍率。 */
    private fun save() {
        // 三个框都可能装着非数字内容（粘贴 / IME 直接提交都能绕过 inputType），
        // 解析与范围校验统一走 UiScaleInput：非法就跳过写盘，页面照常关。
        // 旧代码直接 toFloat()/toInt()，线上因此崩过两次（"界面大小" / "确认设置"）。
        UiScaleInput.parseDpi(uiScaleInput.text)?.let { dpiTimes ->
            if (dpiTimes != SharedPreferencesUtil.getFloat(SettingsKeys.DPI, 1f)) {
                AppearanceManager.setDisplayScale(uiScale = dpiTimes)
                BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
            }
            Logu.i("dpi", dpiTimes.toString())
        }

        UiScaleInput.parsePadding(uiPaddingH.text)?.let { paddingH ->
            SharedPreferencesUtil.putInt(SettingsKeys.PADDING_H, paddingH)
            Logu.i("paddingH", paddingH.toString())
        }

        // 引导页只有一个「纵向」框（表盘上没地方摆三格）：用户手动改过该框才同时写上、下两格；
        // 未改过时保留「圆屏适配」二级页写入的「上 3 / 下 0」推荐配置。
        val rawV = uiPaddingV.text?.toString() ?: ""
        if (rawV != loadedPaddingVText) {
            UiScaleInput.parsePadding(rawV)?.let { paddingV ->
                SharedPreferencesUtil.putInt(SettingsKeys.PADDING_TOP, paddingV)
                SharedPreferencesUtil.putInt(SettingsKeys.PADDING_BOTTOM, paddingV)
                Logu.i("paddingV", paddingV.toString())
            }
        }
    }
}
