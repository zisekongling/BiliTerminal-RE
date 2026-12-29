package com.RobinNotBad.BiliClient.activity.settings

import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import com.RobinNotBad.BiliClient.util.SettingsKeys

/**
 * 公开仓表冠滑动设置项（对齐 cyq114514/Re-BiliTerminal）与可选私有设置行的合并过滤。
 *
 * 公开仓切换至 `RotaryScrollHelper` 后仍保留 `dispatchOptionalMotion` 挂点，但设置页过滤掉
 * 私有侧重复的滑动/预设/震动/兼容项，仅保留缩放开关与步长、圆屏识别兜底等独立能力。
 */
internal object RotaryScrollSettings {
    private val REPLACED_PRIVATE_SCROLL_KEYS = setOf(
        "experimental_input_profile",
        "ui_rotatory_haptics",
        "ui_rotatory_enable",
        "ui_rotatory_auto_enable",
        "ui_rotatory_compat",
        "ui_rotatory_detail",
        "ui_rotatory_comment",
        "ui_rotatory_general"
    )

    private val REPLACED_PRIVATE_SEARCH_LABELS = setOf(
        "表冠适配",
        "表冠适配预设（实验性）",
        "旋转表冠时震动",
        "启用表冠适配",
        "检测到表冠时自动启用",
        "表冠兼容模式",
        "表冠灵敏度（详情）",
        "表冠灵敏度（评论）",
        "表冠灵敏度（通用）"
    )

    fun buildSections(context: Context): List<SettingSection> {
        val sections = ArrayList<SettingSection>()
        sections += SettingSection(
            "title",
            context.getString(R.string.rotary_section_title),
            "", "", ""
        )
        sections += SettingSection(
            "switch",
            context.getString(R.string.rotary_enable_title),
            SettingsKeys.UI_ROTATORY_ENABLE,
            context.getString(R.string.rotary_enable_desc),
            "true"
        )
        val desc = context.getString(R.string.rotary_sensitivity_desc)
        sections += SettingSection(
            "input_int",
            context.getString(R.string.rotary_sensitivity_detail_title),
            SettingsKeys.UI_ROTATORY_SENSITIVITY_DETAIL,
            desc,
            RotaryScrollHelper.SENSITIVITY_DEFAULT.toString()
        )
        sections += SettingSection(
            "input_int",
            context.getString(R.string.rotary_sensitivity_comment_title),
            SettingsKeys.UI_ROTATORY_SENSITIVITY_COMMENT,
            desc,
            RotaryScrollHelper.SENSITIVITY_DEFAULT.toString()
        )
        sections += SettingSection(
            "input_int",
            context.getString(R.string.rotary_sensitivity_general_title),
            SettingsKeys.UI_ROTATORY_SENSITIVITY_GENERAL,
            desc,
            RotaryScrollHelper.SENSITIVITY_DEFAULT.toString()
        )
        sections += OptionalFeatures.inputSettingsSections(context).filter { row ->
            row.type != "title" && row.id !in REPLACED_PRIVATE_SCROLL_KEYS
        }
        return sections
    }

    fun extraOptionalSearchLabels(context: Context): List<String> {
        return OptionalFeatures.inputSettingsSearchLabels(context).filter { label ->
            label.isNotBlank() && label !in REPLACED_PRIVATE_SEARCH_LABELS
        }
    }
}
