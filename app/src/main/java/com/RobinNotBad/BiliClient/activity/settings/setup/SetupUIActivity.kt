package com.RobinNotBad.BiliClient.activity.settings.setup

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiScaleInput
import androidx.appcompat.widget.SwitchCompat

class SetupUIActivity : BaseActivity() {

    override val allowDslPageRewrite: Boolean = false

    private lateinit var uiScaleInput: EditText
    private lateinit var uiPaddingH: EditText
    private lateinit var uiPaddingV: EditText

    @SuppressLint("MissingInflatedId", "SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup_ui)

        uiScaleInput = findViewById(R.id.ui_scale_input)
        uiScaleInput.setText(SharedPreferencesUtil.getFloat(SettingsKeys.DPI, 1f).toString())

        uiPaddingH = findViewById(R.id.ui_padding_horizontal)
        uiPaddingH.setText(SharedPreferencesUtil.getInt(SettingsKeys.PADDING_H, 0).toString())
        uiPaddingV = findViewById(R.id.ui_padding_vertical)
        // 「界面边距」拆成横向 / 上 / 下三格之后（反馈 #480），引导页仍只给「横向」与「纵向」两个框：
        // 这里显示上边距（没设过就回落旧键），保存时把同一个值写进上、下两格。
        uiPaddingV.setText(
            SharedPreferencesUtil.getInt(
                SettingsKeys.PADDING_TOP,
                SharedPreferencesUtil.getInt(SettingsKeys.PADDING_V, 0)
            ).toString()
        )

        val round = findViewById<SwitchCompat>(R.id.switch_round)
        round.isChecked = SharedPreferencesUtil.getBoolean("player_ui_round", false)
        round.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                uiPaddingH.setText("5")
                uiPaddingV.setText("3")
                SharedPreferencesUtil.putBoolean("player_ui_round", true)
                MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_003))
            } else {
                uiPaddingH.setText("0")
                uiPaddingV.setText("0")
                SharedPreferencesUtil.putBoolean("player_ui_round", false)
            }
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
            SharedPreferencesUtil.putInt(SettingsKeys.PADDING_H, 0)
            SharedPreferencesUtil.putInt(SettingsKeys.PADDING_TOP, 0)
            SharedPreferencesUtil.putInt(SettingsKeys.PADDING_BOTTOM, 0)
            // 同时恢复系统 DPI 基准与 1 倍界面大小（反馈 #225）。
            AppearanceManager.setDisplayScale(uiScale = 1f, densityDpi = UiScaleInput.DENSITY_UNSET)
            BiliTerminal.context = BiliTerminal.getFitDisplayContext(applicationContext)
            SharedPreferencesUtil.putBoolean("player_ui_round", false)
            uiScaleInput.setText("1.0")
            uiPaddingH.setText("0")
            uiPaddingV.setText("0")
            round.isChecked = false
            MsgUtil.showMsg(getString(R.string.msg_settinggroupactivity_002))
            recreate()
        }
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

        // 引导页只有一个「纵向」框（表盘上没地方摆三格）：它的值同时写进上边距与下边距。
        UiScaleInput.parsePadding(uiPaddingV.text)?.let { paddingV ->
            SharedPreferencesUtil.putInt(SettingsKeys.PADDING_TOP, paddingV)
            SharedPreferencesUtil.putInt(SettingsKeys.PADDING_BOTTOM, paddingV)
            Logu.i("paddingV", paddingV.toString())
        }
    }
}
