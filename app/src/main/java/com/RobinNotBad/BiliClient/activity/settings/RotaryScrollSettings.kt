package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.ui.crown.CrownMode
import com.RobinNotBad.BiliClient.ui.crown.CrownPreferences
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage
import com.RobinNotBad.BiliClient.util.SettingsKeys as Keys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil as Prefs

/** 两个设置入口共用一组行。方案行读取实际生效值，编辑百分比时才覆盖旧存档。 */
internal object RotaryScrollSettings {
    private val entries = linkedMapOf(
        Keys.CROWN_MODE to R.string.rotary_plan,
        Keys.CROWN_CALIBRATION to R.string.rotary_calibrate,
        Keys.CROWN_SPEED to R.string.rotary_speed,
        Keys.CROWN_REVERSE to R.string.rotary_reverse_scroll,
        Keys.CROWN_HAPTICS to R.string.rotary_haptics,
        Keys.CROWN_COMPAT to R.string.rotary_compat,
        Keys.CROWN_IMAGE_ZOOM to R.string.rotary_image_zoom,
        Keys.CROWN_VIDEO_ZOOM to R.string.rotary_video_zoom,
        Keys.CROWN_ZOOM_REVERSE to R.string.rotary_reverse_zoom,
        Keys.CROWN_IMAGE_STEP to R.string.rotary_image_step,
        Keys.CROWN_VIDEO_STEP to R.string.rotary_video_step,
        Keys.CROWN_SHORT_VIDEO to R.string.rotary_short_video
    )

    fun searchLabels(context: Context) = entries.mapValues { context.getString(it.value) }

    fun buildSections(context: Context, refresh: () -> Unit = {}): List<SettingSection> = buildList {
        val plan = CrownPreferences.load(CrownPreferences.detected(context))
        fun title(id: Int) = add(SettingSection("title", context.getString(id), "", "", ""))
        fun toggle(key: String, enabled: Boolean, desc: Int = 0, label: Int = entries.getValue(key)) {
            add(SettingSection("switch", context.getString(label), key,
                if (desc == 0) "" else context.getString(desc), enabled.toString()))
        }
        fun nav(key: String, desc: String, action: CrownGuide.() -> Unit) {
            val icon = if (key == Keys.CROWN_CALIBRATION) R.drawable.icon_setting_lab else R.drawable.icon_setting_sliders
            add(SettingSection("nav", context.getString(entries.getValue(key)), key, desc, "",
                SettingsAdapter.NavExtra(icon, { view ->
                    val activity = context as? Activity ?: view.context as? Activity
                    if (activity != null && !activity.isFinishing && !activity.isDestroyed)
                        CrownGuide(activity, refresh).action()
                })))
        }
        fun tier(page: RotaryPage, label: Int) {
            val key = page.prefKey()
            add(SettingSection("input_int", context.getString(label), key,
                context.getString(R.string.rotary_sensitivity_desc), "100", SettingsAdapter.InputExtra(
                    save = { value ->
                        value.toIntOrNull()?.let { Prefs.putInt(key, if (it == 0) 0 else RotaryScrollHelper.clampSensitivity(it)) }
                    }, readInt = { RotaryScrollHelper.sensitivityPercent(page) }
                )))
        }
        fun step(key: String, default: Float) {
            add(SettingSection("input_float", context.getString(entries.getValue(key)), key,
                context.getString(R.string.rotary_step_desc, default.toString()), default.toString(),
                SettingsAdapter.InputExtra(save = { value ->
                    val number = value.toFloatOrNull()
                    if (number != null && number.isFinite())
                        Prefs.putFloat(key, if (number <= 0f) 0f else number.coerceIn(1.01f, 3f))
                })))
        }

        title(R.string.rotary_section_title)
        toggle(Keys.UI_ROTATORY_ENABLE, CrownPreferences.enabled(), R.string.rotary_enable_desc, R.string.rotary_enable_title)
        nav(Keys.CROWN_MODE, CrownGuide.summary(context, plan)) { choose() }
        nav(Keys.CROWN_CALIBRATION, context.getString(R.string.rotary_calibrate_desc)) { calibrate() }
        if (plan.mode == CrownMode.SYSTEM) {
            add(SettingSection("note", "", "", context.getString(R.string.rotary_plan_system_desc), ""))
        }
        nav(Keys.CROWN_SPEED, CrownGuide.speedName(context, plan)) { speed() }
        toggle(Keys.CROWN_REVERSE, false, R.string.rotary_reverse_scroll_desc)
        toggle(Keys.CROWN_HAPTICS, true, R.string.rotary_haptics_desc)
        toggle(Keys.CROWN_COMPAT, true, R.string.rotary_compat_desc)

        title(R.string.rotary_per_page)
        tier(RotaryPage.DETAIL, R.string.rotary_sensitivity_detail_title)
        tier(RotaryPage.COMMENT, R.string.rotary_sensitivity_comment_title)
        tier(RotaryPage.GENERAL, R.string.rotary_sensitivity_general_title)

        title(R.string.rotary_actions)
        toggle(Keys.CROWN_SHORT_VIDEO, true)
        toggle(Keys.AUDIO_CROWN_VOLUME, true, R.string.desc_audio_crown_volume, R.string.setting_audio_crown_volume)
        toggle(Keys.CROWN_IMAGE_ZOOM, CrownPreferences.zoomEnabled(true))
        toggle(Keys.CROWN_VIDEO_ZOOM, CrownPreferences.zoomEnabled(false), R.string.rotary_video_zoom_desc)
        toggle(Keys.CROWN_ZOOM_REVERSE, CrownPreferences.DEFAULT_ZOOM_REVERSE)
        step(Keys.CROWN_IMAGE_STEP, 1.15f)
        step(Keys.CROWN_VIDEO_STEP, 1.08f)
        addAll(optionalRows(context))
    }

    // 旧扩展里另有一项独立的布局设置。按键保留，不按中文标题过滤，避免重复或误删。
    private fun optionalRows(context: Context) =
        OptionalFeatures.inputSettingsSections(context).filter { it.id == "ui_round_fallback" }

    fun extraOptionalSearchLabels(context: Context) = optionalRows(context).map { it.name }
}
