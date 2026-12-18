package com.RobinNotBad.BiliClient.activity.settings

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.ClassicSwitchFactory
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppearanceScope
import com.RobinNotBad.BiliClient.ui.appearance.theme.ScreenProfileFactory
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingDef
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingType
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/**
 * P6 主题专属声明式设置动态表单页（手表小屏适配，API 19 兼容）：
 *
 * 根据 `.rebtheme` 中 `settings[]` 声明动态渲染：
 * - `SECTION`：分组说明标题
 * - `SWITCH`：真实开关卡片（含经典风格开关兼容）
 * - `SINGLE_CHOICE`：单选卡片 + 终端单选弹窗
 * - `SLIDER`：内嵌 SeekBar + 实时数值与单位回显
 * - `NUMBER`：精确数值输入弹窗 + 边界校验
 * - `COLOR`：色块预览 + 快捷调色盘 / 自定义 #RRGGBB(#AARRGGBB) 输入
 * - `IMAGE` / `FONT`：包内受控资源选择与恢复默认（拦截路径穿越与绝对路径）
 */
class ThemeSettingsActivity : BaseActivity() {

    /** 主题专属设置页禁止被外部 DSL 改写骨架，防止异常主题导致设置与恢复不可达。 */
    override val allowDslPageRewrite: Boolean = false

    private var themeId: String = ""

    override val appearancePageId: String = "settings.appearance"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_theme_settings)

        themeId = intent.getStringExtra(EXTRA_THEME_ID).orEmpty()
        val def = AppThemeStore.get(filesDir).registry.get(themeId)
        if (def == null) {
            MsgUtil.showMsg(getString(R.string.msg_theme_settings_not_found))
            finish()
            return
        }
        setPageName(def.manifest.name)

        findViewById<View>(R.id.btnResetThemeSettings).setOnClickListener {
            confirmReset(def)
        }
        renderForm(def)
    }

    private fun renderForm(def: ThemeDefinition) {
        renderPreview(def)
        val container = findViewById<LinearLayout>(R.id.themeSettingsContainer)
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val store = AppThemeStore.get(filesDir)

        if (def.settings.isEmpty()) {
            val empty = TextView(this).apply {
                text = getString(R.string.text_theme_settings_empty)
                val pad = resources.getDimensionPixelSize(R.dimen.activity_padding_horizontal)
                setPadding(pad, pad, pad, pad)
            }
            container.addView(empty)
            return
        }

        for (setting in def.settings) {
            when (setting.type) {
                ThemeSettingType.SECTION -> container.addView(buildSectionView(setting))
                ThemeSettingType.SWITCH -> container.addView(buildSwitchCard(inflater, def, setting))
                ThemeSettingType.SLIDER -> container.addView(buildSliderCard(def, setting))
                ThemeSettingType.SINGLE_CHOICE -> container.addView(buildChoiceCard(inflater, def, setting))
                ThemeSettingType.NUMBER -> container.addView(buildNumberCard(inflater, def, setting))
                ThemeSettingType.COLOR -> container.addView(buildColorCard(inflater, def, setting))
                ThemeSettingType.IMAGE, ThemeSettingType.FONT -> container.addView(buildAssetCard(inflater, def, setting))
            }
        }
    }

    private fun renderPreview(def: ThemeDefinition) {
        val store = AppThemeStore.get(filesDir)
        val snap = store.preview(
            candidateThemeId = def.manifest.id,
            scope = AppearanceScope.Global,
            isLightMode = ColorMode.isLight(),
            screen = ScreenProfileFactory.fromContext(this)
        )
        val card = findViewById<MaterialCardView>(R.id.themeSettingsPreviewCard)
        val density = resources.displayMetrics.density
        card.radius = snap.cardRadiusDp.value * density
        card.strokeWidth = (snap.cardStrokeDp.value * density).roundToInt()
        card.strokeColor = snap.primaryColor.value

        val swatch = findViewById<View>(R.id.themeSettingsPreviewSwatch)
        swatch.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(snap.primaryColor.value)
            setStroke((1f * density).roundToInt().coerceAtLeast(1), Color.argb(90, 255, 255, 255))
        }
        findViewById<TextView>(R.id.themeSettingsPreviewTitle).text =
            getString(R.string.text_theme_settings_preview_title, def.manifest.name)
        findViewById<TextView>(R.id.themeSettingsPreviewMeta).text = getString(
            R.string.text_theme_settings_preview_meta,
            String.format("#%06X", snap.primaryColor.value and 0x00FFFFFF),
            snap.cardRadiusDp.value,
            snap.cardStrokeDp.value
        )
    }

    private fun buildSectionView(setting: ThemeSettingDef): View {
        val padH = resources.getDimensionPixelSize(R.dimen.activity_padding_horizontal)
        val padTop = (10 * resources.displayMetrics.density).roundToInt()
        val padBottom = (4 * resources.displayMetrics.density).roundToInt()
        return TextView(this).apply {
            text = setting.title
            textSize = 12f
            alpha = 0.72f
            setPadding(padH, padTop, padH, padBottom)
        }
    }

    private fun buildSwitchCard(inflater: LayoutInflater, def: ThemeDefinition, setting: ThemeSettingDef): View {
        val card = inflater.inflate(R.layout.cell_setting_switch, null, false)
        ClassicSwitchFactory.applyTo(card)
        val store = AppThemeStore.get(filesDir)
        val current = store.settingsStore.readValidated(def.manifest.id, setting).first == "true"
        val sw = card.findViewById<SwitchCompat>(R.id.setting_switch)
        val desc = card.findViewById<TextView>(R.id.setting_switch_desc)
        sw.text = setting.title
        sw.isChecked = current
        desc.text = setting.bindTarget ?: getString(R.string.text_theme_setting_type_switch)
        sw.setOnCheckedChangeListener { _, isChecked ->
            val err = store.settingsStore.write(def.manifest.id, setting, isChecked.toString())
            if (err != null) {
                MsgUtil.showMsg(err)
                sw.isChecked = !isChecked
                return@setOnCheckedChangeListener
            }
            AppThemeStore.persistCurrent(filesDir)
            renderPreview(def)
        }
        return card
    }

    private fun buildSliderCard(def: ThemeDefinition, setting: ThemeSettingDef): View {
        val store = AppThemeStore.get(filesDir)
        val density = resources.displayMetrics.density
        val padH = resources.getDimensionPixelSize(R.dimen.activity_padding_horizontal)
        val marginV = resources.getDimensionPixelSize(R.dimen.list_margin_vertical)
        val lo = setting.min ?: 0f
        val hi = (setting.max ?: 100f).coerceAtLeast(lo + 1f)
        val steps = if (hi - lo <= 5f) ((hi - lo) * 10f).roundToInt().coerceAtLeast(1) else (hi - lo).roundToInt().coerceAtLeast(1)
        val currentFloat = store.settingsStore.readValidated(def.manifest.id, setting).first.toFloatOrNull() ?: lo
        val unit = setting.unit.orEmpty()

        val card = MaterialCardView(this).apply {
            cardElevation = 0f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(padH, marginV, padH, marginV)
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (10 * density).roundToInt()
            setPadding(p, p, p, p)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val titleTv = TextView(this).apply {
            text = setting.title
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val valueTv = TextView(this).apply {
            text = "${formatNumber(currentFloat)}$unit"
            textSize = 12f
        }
        header.addView(titleTv)
        header.addView(valueTv)

        val seek = SeekBar(this).apply {
            max = steps
            progress = (((currentFloat - lo) / (hi - lo)) * steps).roundToInt().coerceIn(0, steps)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val v = lo + (hi - lo) * (progress.toFloat() / steps.toFloat())
                    valueTv.text = "${formatNumber(v)}$unit"
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val v = lo + (hi - lo) * ((seekBar?.progress ?: 0).toFloat() / steps.toFloat())
                    val textVal = formatNumber(v)
                    val err = store.settingsStore.write(def.manifest.id, setting, textVal)
                    if (err != null) {
                        MsgUtil.showMsg(err)
                    } else {
                        AppThemeStore.persistCurrent(filesDir)
                        renderPreview(def)
                    }
                }
            })
        }
        box.addView(header)
        box.addView(seek)
        card.addView(box)
        return card
    }

    private fun buildChoiceCard(inflater: LayoutInflater, def: ThemeDefinition, setting: ThemeSettingDef): View {
        val card = inflater.inflate(R.layout.cell_setting_list_choose, null, false)
        val store = AppThemeStore.get(filesDir)
        val cur = store.settingsStore.readValidated(def.manifest.id, setting).first
        card.findViewById<TextView>(R.id.setting_list_choose_name).text = setting.title
        val valTv = card.findViewById<TextView>(R.id.setting_list_choose_value)
        fun display(value: String): String {
            val corners = def.cornerShortcuts
            if (corners != null && (setting.id == corners.upperRight || setting.id == corners.lowerRight)) {
                com.RobinNotBad.BiliClient.ui.appearance.theme.CornerShortcutInput.label(this, value)?.let { return it }
            }
            return com.RobinNotBad.BiliClient.ui.appearance.theme.PlayerHudLabels.name(this, value)
        }
        valTv.text = "${display(cur)}${setting.unit.orEmpty()}"
        card.findViewById<TextView>(R.id.setting_list_choose_desc).text =
            setting.bindTarget ?: getString(R.string.text_theme_setting_type_choice)

        card.setOnClickListener {
            val now = store.settingsStore.readValidated(def.manifest.id, setting).first
            val checked = setting.options.indexOf(now).coerceAtLeast(0)
            TerminalDialog.singleChoice(this, setting.title, setting.options.map(::display), checked) { _, which ->
                val chosen = setting.options.getOrNull(which) ?: return@singleChoice
                val err = store.settingsStore.write(def.manifest.id, setting, chosen)
                if (err != null) {
                    MsgUtil.showMsg(err)
                } else {
                    AppThemeStore.persistCurrent(filesDir)
                    valTv.text = "${display(chosen)}${setting.unit.orEmpty()}"
                    renderPreview(def)
                }
            }.show()
        }
        return card
    }

    private fun buildNumberCard(inflater: LayoutInflater, def: ThemeDefinition, setting: ThemeSettingDef): View {
        val card = inflater.inflate(R.layout.cell_setting_list_choose, null, false)
        val store = AppThemeStore.get(filesDir)
        val cur = store.settingsStore.readValidated(def.manifest.id, setting).first
        val unit = setting.unit.orEmpty()
        card.findViewById<TextView>(R.id.setting_list_choose_name).text = setting.title
        val valTv = card.findViewById<TextView>(R.id.setting_list_choose_value)
        valTv.text = "$cur$unit"
        card.findViewById<TextView>(R.id.setting_list_choose_desc).text = getString(
            R.string.text_theme_setting_number_range,
            formatNumber(setting.min ?: 0f),
            formatNumber(setting.max ?: 100f),
            unit
        )

        card.setOnClickListener {
            val now = store.settingsStore.readValidated(def.manifest.id, setting).first
            TerminalDialog.input(
                context = this,
                title = setting.title,
                hint = "${formatNumber(setting.min ?: 0f)} ~ ${formatNumber(setting.max ?: 100f)}$unit",
                initialText = now,
                confirmText = getString(R.string.btn_theme_setting_save),
                validate = { raw ->
                    val n = raw.toFloatOrNull()
                    if (n == null || n.isNaN()) {
                        getString(R.string.msg_theme_setting_invalid_number)
                    } else if ((setting.min != null && n < setting.min) || (setting.max != null && n > setting.max)) {
                        getString(
                            R.string.msg_theme_setting_out_of_range,
                            formatNumber(setting.min ?: 0f),
                            formatNumber(setting.max ?: 100f)
                        )
                    } else {
                        null
                    }
                }
            ) { input ->
                val err = store.settingsStore.write(def.manifest.id, setting, input)
                if (err != null) {
                    MsgUtil.showMsg(err)
                } else {
                    AppThemeStore.persistCurrent(filesDir)
                    valTv.text = "$input$unit"
                    renderPreview(def)
                }
            }.show()
        }
        return card
    }

    private fun buildColorCard(inflater: LayoutInflater, def: ThemeDefinition, setting: ThemeSettingDef): View {
        val card = inflater.inflate(R.layout.cell_setting_list_choose, null, false)
        val store = AppThemeStore.get(filesDir)
        val cur = store.settingsStore.readValidated(def.manifest.id, setting).first
        card.findViewById<TextView>(R.id.setting_list_choose_name).text = setting.title
        val valTv = card.findViewById<TextView>(R.id.setting_list_choose_value)
        valTv.text = cur
        card.findViewById<TextView>(R.id.setting_list_choose_desc).text =
            setting.bindTarget ?: getString(R.string.text_theme_setting_type_color)

        val presets = listOf(
            "#FF6699" to getString(R.string.text_theme_color_pink),
            "#398BFF" to getString(R.string.text_theme_color_blue),
            "#22C58B" to getString(R.string.text_theme_color_mint),
            "#A855F7" to getString(R.string.text_theme_color_purple),
            "#F59E0B" to getString(R.string.text_theme_color_amber),
            "#EF4444" to getString(R.string.text_theme_color_red),
            "#9CA3AF" to getString(R.string.text_theme_color_gray)
        )

        card.setOnClickListener {
            val menuItems = presets.map { (hex, name) -> "$name ($hex)" } +
                getString(R.string.btn_theme_color_custom_hex)
            TerminalDialog.menu(this, setting.title, menuItems, emptySet()) { idx ->
                if (idx < presets.size) {
                    val chosen = presets[idx].first
                    val err = store.settingsStore.write(def.manifest.id, setting, chosen)
                    if (err == null) {
                        AppThemeStore.persistCurrent(filesDir)
                        valTv.text = chosen
                        renderPreview(def)
                    } else {
                        MsgUtil.showMsg(err)
                    }
                } else {
                    val now = store.settingsStore.readValidated(def.manifest.id, setting).first
                    TerminalDialog.input(
                        context = this,
                        title = setting.title,
                        hint = "#RRGGBB / #AARRGGBB",
                        initialText = now,
                        confirmText = getString(R.string.btn_theme_setting_save),
                        validate = { raw ->
                            if (Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$").matches(raw)) null
                            else getString(R.string.msg_theme_setting_invalid_color)
                        }
                    ) { hex ->
                        val norm = hex.uppercase()
                        val err = store.settingsStore.write(def.manifest.id, setting, norm)
                        if (err == null) {
                            AppThemeStore.persistCurrent(filesDir)
                            valTv.text = norm
                            renderPreview(def)
                        } else {
                            MsgUtil.showMsg(err)
                        }
                    }.show()
                }
            }.show()
        }
        return card
    }

    private fun buildAssetCard(inflater: LayoutInflater, def: ThemeDefinition, setting: ThemeSettingDef): View {
        val card = inflater.inflate(R.layout.cell_setting_list_choose, null, false)
        val store = AppThemeStore.get(filesDir)
        val cur = store.settingsStore.readValidated(def.manifest.id, setting).first
        card.findViewById<TextView>(R.id.setting_list_choose_name).text = setting.title
        val valTv = card.findViewById<TextView>(R.id.setting_list_choose_value)
        valTv.text = cur.ifEmpty { getString(R.string.text_theme_asset_default) }
        card.findViewById<TextView>(R.id.setting_list_choose_desc).text =
            getString(R.string.text_theme_setting_type_asset)

        card.setOnClickListener {
            val category = if (setting.type == ThemeSettingType.FONT) {
                com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeAssetManager.AssetCategory.FONT
            } else {
                com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeAssetManager.AssetCategory.BACKGROUND
            }
            val bundled = com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeAssetManager.listAssets(
                java.io.File(filesDir, "rebili_themes"),
                def.manifest.id,
                category
            )
            val options = (listOf("") + setting.options + bundled).distinct()
            val labels = options.map { it.ifEmpty { getString(R.string.text_theme_asset_default) } }
            val now = store.settingsStore.readValidated(def.manifest.id, setting).first
            val checked = options.indexOf(now).coerceAtLeast(0)
            TerminalDialog.singleChoice(this, setting.title, labels, checked) { _, which ->
                val chosen = options.getOrNull(which) ?: return@singleChoice
                val err = store.settingsStore.write(def.manifest.id, setting, chosen)
                if (err != null) {
                    MsgUtil.showMsg(err)
                } else {
                    AppThemeStore.persistCurrent(filesDir)
                    valTv.text = chosen.ifEmpty { getString(R.string.text_theme_asset_default) }
                    renderPreview(def)
                }
            }.show()
        }
        return card
    }

    private fun confirmReset(def: ThemeDefinition) {
        TerminalDialog.confirm(
            this,
            getString(R.string.btn_theme_settings_reset),
            getString(R.string.desc_theme_settings_reset_confirm, def.manifest.name),
            getString(R.string.btn_theme_settings_reset),
            getString(R.string.btn_theme_safe_close),
            true
        ) {
            val store = AppThemeStore.get(filesDir)
            store.settingsStore.resetTheme(def.manifest.id, def.settings)
            AppThemeStore.persistCurrent(filesDir)
            MsgUtil.showMsg(getString(R.string.msg_theme_settings_reset))
            renderForm(def)
        }.show()
    }

    private fun formatNumber(value: Float): String {
        val asInt = value.roundToInt()
        return if (kotlin.math.abs(value - asInt) < 0.01f) {
            asInt.toString()
        } else {
            String.format("%.2f", value).trimEnd('0').trimEnd('.')
        }
    }

    companion object {
        const val EXTRA_THEME_ID = "theme_id"

        fun createIntent(context: Context, themeId: String): Intent =
            Intent(context, ThemeSettingsActivity::class.java).putExtra(EXTRA_THEME_ID, themeId)
    }
}
