package com.RobinNotBad.BiliClient.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.article.OpusInfoActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicInfoActivity
import com.RobinNotBad.BiliClient.activity.reply.ReplyInfoActivity
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.ui.widget.CrownInputPolicy
import kotlin.math.abs
import kotlin.math.max

/**
 * 表冠功能的公有配置与纯调参层（不再经 `OptionalFeatures` 反射转发）。
 *
 * 覆盖：总开关与硬件自动启用、震动反馈开关、手动兼容模式开关（默认关、不自动触发）、
 * 详情/评论/通用分场景灵敏度、异常滚动基准下限与大轴值封顶、图片/视频表冠缩放与方向。
 *
 * 偏好键名沿用旧版字符串，升级后保留用户既有设置；未写过场景键或旧灵敏度键时，
 * 回落到旧版公共倍率 [CrownSpeedPrefs.scale]。
 */
object CrownTuning {

    const val KIND_LIST = 1
    const val KIND_SCROLL = 2
    const val KIND_IMAGE = 3
    const val KIND_VIDEO = 4

    const val DEFAULT_SENSITIVITY = 1f
    const val MIN_SENSITIVITY = 0.2f
    const val MAX_SENSITIVITY = 8f

    /** 保持公有版 1.0× 系统基准语义，避免标准编码器用户升级后滚动速度翻倍。 */
    const val SCROLL_SCALE = 1f

    /** 异常 ROM 把 `config_verticalScrollFactor` 压到极小像素时的兜底基准（dp）。 */
    const val SCROLL_FACTOR_FLOOR_DP = 64f

    /** 原值低于该像素数（或非有限值）视为异常滚动基准。 */
    const val COMPAT_FACTOR_THRESHOLD_PX = 8f

    /** 单次滚轮事件比例达到该阈值时视为「粗跳」，由应用在框架前接管。 */
    const val WHEEL_COARSE_RATIO = 0.9f
    const val WHEEL_STEPS_LIST = 2f
    const val WHEEL_STEPS_READING = 1f

    const val IMAGE_DEFAULT_STEP = 1.15f
    const val VIDEO_DEFAULT_STEP = 1.08f
    const val MIN_STEP = 1.01f
    const val MAX_STEP = 3f

    const val DEFAULT_ROTATION_HAPTICS = true
    const val DEFAULT_AUTO_ENABLE = true
    /** 兼容模式仅作手动排查退路：默认关且不做自动触发，避免异常 ROM 回到 1px 原值转不动。 */
    const val DEFAULT_COMPAT = false
    const val DEFAULT_REVERSE_ZOOM = true

    enum class Scene(val key: String, val titleRes: Int, val legacyKey: String) {
        DETAIL(SettingsKeys.UI_ROTATORY_DETAIL, R.string.crown_detail, SettingsKeys.UI_ROTATORY_SCROLL),
        COMMENT(SettingsKeys.UI_ROTATORY_COMMENT, R.string.crown_comment, SettingsKeys.UI_ROTATORY_LIST),
        GENERAL(SettingsKeys.UI_ROTATORY_GENERAL, R.string.crown_general, SettingsKeys.UI_ROTATORY_LIST)
    }

    /** 表冠功能搜索索引条目定义，供 `SettingsIndex` 与设置页保持同一份真源。 */
    data class SearchItem(
        val id: String,
        val titleRes: Int,
        val descRes: Int,
        val keywords: String,
        val highlightId: String
    )

    // ==================== 纯计算规则（可直接进 JVM 单测） ====================

    internal fun defaultEnabled(autoEnable: Boolean, hasHardware: Boolean): Boolean =
        autoEnable && hasHardware

    internal fun scene(comment: Boolean, detail: Boolean): Scene = when {
        comment -> Scene.COMMENT
        detail -> Scene.DETAIL
        else -> Scene.GENERAL
    }

    internal fun resolve(
        scene: Scene,
        read: (String, Float) -> Float,
        fallback: Float = DEFAULT_SENSITIVITY
    ): Float = clampSensitivity(read(scene.key, read(scene.legacyKey, fallback)))

    /** 0/负数保留为 0（关闭该场景），NaN/∞ 回落默认 1.0，其余限幅到 0.2..8.0。 */
    fun clampSensitivity(value: Float): Float = when {
        value.isNaN() || value.isInfinite() -> DEFAULT_SENSITIVITY
        value <= 0f -> 0f
        else -> value.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)
    }

    fun isAbnormalScrollFactor(rawPx: Float): Boolean =
        !rawPx.isFinite() || rawPx < COMPAT_FACTOR_THRESHOLD_PX

    /**
     * 仅在 ROM 把滚动基准压到 [COMPAT_FACTOR_THRESHOLD_PX] 以下（或非有限值）时兜底到 `64dp × density`。
     * 正常机型原值保留不变，避免改变其原有手感。
     */
    fun scrollFactor(rawPx: Float, density: Float): Float {
        if (!isAbnormalScrollFactor(rawPx)) return rawPx
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val safeRaw = if (rawPx.isFinite() && rawPx > 0f) rawPx else 0f
        return max(safeRaw, SCROLL_FACTOR_FLOOR_DP * safeDensity)
    }

    fun wheelMaxSteps(reading: Boolean): Float =
        if (reading) WHEEL_STEPS_READING else WHEEL_STEPS_LIST

    fun isWheelCoarse(ratio: Float): Boolean =
        ratio.isFinite() && abs(ratio) >= WHEEL_COARSE_RATIO

    /**
     * 异常基准（如 `factorRaw = 1px`）下，即使事件被转成 `SOURCE_ROTARY_ENCODER` 副本，
     * 原始大轴值（如 ±16/±32）乘以 64dp 基准也会一次跳满屏。
     * 因此在异常基准下对编码器轴值也应用 [wheelMaxSteps] 封顶；正常基准保持原值不动。
     */
    fun capAxisForAbnormalFactor(axis: Float, rawFactorPx: Float, reading: Boolean): Float {
        if (!axis.isFinite() || axis == 0f || !isAbnormalScrollFactor(rawFactorPx)) return axis
        val cap = wheelMaxSteps(reading)
        return axis.coerceIn(-cap, cap)
    }

    fun zoomAxis(axis: Float, reverse: Boolean): Float = if (reverse) -axis else axis

    fun clampZoomStep(raw: Float, fallback: Float): Float {
        val base = if (!raw.isFinite() || raw <= 0f) fallback else raw
        return base.coerceIn(MIN_STEP, MAX_STEP)
    }

    // ==================== 偏好读写 ====================

    fun enabled(): Boolean {
        if (SharedPreferencesUtil.contains(SettingsKeys.UI_ROTATORY_ENABLE)) {
            return SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_ENABLE, false)
        }
        return runCatching { defaultEnabled(BiliTerminal.context) }.getOrDefault(false)
    }

    internal fun defaultEnabled(context: Context?): Boolean =
        defaultEnabled(autoEnable(), hasRotaryHardware(context))

    internal fun autoEnable(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_AUTO_ENABLE, DEFAULT_AUTO_ENABLE)

    /** 同时识别标准 `SOURCE_ROTARY_ENCODER` 与设备名含表冠关键词的输入设备。 */
    internal fun hasRotaryHardware(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val manager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
                ?: return false
            val ids = manager.inputDeviceIds ?: return false
            for (id in ids) {
                val device = manager.getInputDevice(id) ?: continue
                if ((device.sources and InputDevice.SOURCE_ROTARY_ENCODER) != 0) return true
                if (CrownInputPolicy.isCrownDeviceName(device.name)) return true
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun rotationHapticsEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_HAPTICS, DEFAULT_ROTATION_HAPTICS)

    fun compat(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_COMPAT, DEFAULT_COMPAT)

    fun scrollScale(): Float = SCROLL_SCALE

    fun scrollFactor(view: View, raw: Float): Float =
        scrollFactor(raw, view.resources.displayMetrics.density)

    fun sensitivity(kind: Int, fallback: Float): Float {
        if (!enabled()) return fallback
        val key = sensitivityKey(kind) ?: return fallback
        val stored = SharedPreferencesUtil.getFloat(key, CrownSpeedPrefs.scale())
        val clamped = clampSensitivity(stored)
        if (clamped != stored) SharedPreferencesUtil.putFloat(key, clamped)
        return clamped
    }

    fun targetSensitivity(target: View, kind: Int, fallback: Float): Float {
        if (!enabled() || sensitivityKey(kind) == null) return fallback
        return sceneValue(sceneOf(target))
    }

    fun zoomEnabled(kind: Int): Boolean = when (kind) {
        KIND_IMAGE -> SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_IMAGE_ZOOM, false)
        KIND_VIDEO -> SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_VIDEO_ZOOM, false)
        else -> false
    }

    fun zoomAxis(axis: Float): Float =
        zoomAxis(axis, SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_ZOOM_REVERSE, DEFAULT_REVERSE_ZOOM))

    fun zoomStep(kind: Int): Float {
        val (key, fallback) = when (kind) {
            KIND_IMAGE -> SettingsKeys.UI_ROTATORY_IMAGE_ZOOM_STEP to IMAGE_DEFAULT_STEP
            KIND_VIDEO -> SettingsKeys.UI_ROTATORY_VIDEO_ZOOM_STEP to VIDEO_DEFAULT_STEP
            else -> return 1f
        }
        return clampZoomStep(SharedPreferencesUtil.getFloat(key, 0f), fallback)
    }

    private fun sceneOf(target: View): Scene {
        var context = target.context
        while (context is ContextWrapper && context !is Activity) {
            val base = context.baseContext ?: break
            if (base === context) break
            context = base
        }
        return scene(
            comment = (target as? RecyclerView)?.adapter is ReplyAdapter || context is ReplyInfoActivity,
            detail = context is VideoInfoActivity || context is DynamicInfoActivity || context is OpusInfoActivity
        )
    }

    private fun sceneValue(scene: Scene): Float =
        resolve(scene, SharedPreferencesUtil::getFloat, CrownSpeedPrefs.scale())

    private fun sensitivityKey(kind: Int): String? = when (kind) {
        KIND_LIST -> SettingsKeys.UI_ROTATORY_LIST
        KIND_SCROLL -> SettingsKeys.UI_ROTATORY_SCROLL
        else -> null
    }

    /** 把历史越界灵敏度收回合法区间，确保设置页回显与实际生效一致。 */
    private fun normalizeStored() {
        for (scene in Scene.entries) {
            if (!SharedPreferencesUtil.contains(scene.key)) continue
            val stored = SharedPreferencesUtil.getFloat(scene.key, DEFAULT_SENSITIVITY)
            val clamped = clampSensitivity(stored)
            if (clamped != stored) SharedPreferencesUtil.putFloat(scene.key, clamped)
        }
    }

    // ==================== 设置页与搜索索引 ====================

    fun settingsSections(context: Context): List<SettingSection> {
        normalizeStored()
        val sections = mutableListOf<SettingSection>()
        sections += SettingSection("title", context.getString(R.string.crown_section_title), "", "", "")
        sections += SettingSection(
            "switch", context.getString(R.string.crown_rotation_haptics_name),
            SettingsKeys.UI_ROTATORY_HAPTICS,
            context.getString(R.string.crown_rotation_haptics_desc),
            DEFAULT_ROTATION_HAPTICS.toString()
        )
        sections += SettingSection(
            "switch", context.getString(R.string.crown_enable_name),
            SettingsKeys.UI_ROTATORY_ENABLE,
            context.getString(R.string.crown_enable_desc),
            defaultEnabled(context).toString()
        )
        sections += SettingSection(
            "switch", context.getString(R.string.crown_auto_enable_name),
            SettingsKeys.UI_ROTATORY_AUTO_ENABLE,
            context.getString(R.string.crown_auto_enable_desc),
            DEFAULT_AUTO_ENABLE.toString()
        )
        sections += SettingSection(
            "switch", context.getString(R.string.crown_compat_name),
            SettingsKeys.UI_ROTATORY_COMPAT,
            context.getString(R.string.crown_compat_desc),
            DEFAULT_COMPAT.toString()
        )
        for (scene in Scene.entries) {
            sections += SettingSection(
                "input_float", context.getString(scene.titleRes), scene.key,
                context.getString(R.string.crown_sensitivity_desc),
                sceneValue(scene).toString()
            )
        }
        sections += SettingSection(
            "switch", context.getString(R.string.crown_image_zoom_name),
            SettingsKeys.UI_ROTATORY_IMAGE_ZOOM,
            context.getString(R.string.crown_image_zoom_desc),
            "false"
        )
        sections += SettingSection(
            "switch", context.getString(R.string.crown_video_zoom_name),
            SettingsKeys.UI_ROTATORY_VIDEO_ZOOM,
            context.getString(R.string.crown_video_zoom_desc),
            "false"
        )
        sections += SettingSection(
            "switch", context.getString(R.string.crown_reverse_zoom_name),
            SettingsKeys.UI_ROTATORY_ZOOM_REVERSE,
            context.getString(R.string.crown_reverse_zoom_desc),
            DEFAULT_REVERSE_ZOOM.toString()
        )
        sections += SettingSection(
            "input_float", context.getString(R.string.crown_image_step_name),
            SettingsKeys.UI_ROTATORY_IMAGE_ZOOM_STEP,
            context.getString(R.string.crown_image_step_desc),
            "0"
        )
        sections += SettingSection(
            "input_float", context.getString(R.string.crown_video_step_name),
            SettingsKeys.UI_ROTATORY_VIDEO_ZOOM_STEP,
            context.getString(R.string.crown_video_step_desc),
            "0"
        )
        return sections
    }

    fun searchItems(): List<SearchItem> = listOf(
        SearchItem("haptics", R.string.crown_rotation_haptics_name, R.string.crown_rotation_haptics_desc,
            "表冠 震动 触感 反馈", SettingsKeys.UI_ROTATORY_HAPTICS),
        SearchItem("enable", R.string.crown_enable_name, R.string.crown_enable_desc,
            "表冠 适配 总开关", SettingsKeys.UI_ROTATORY_ENABLE),
        SearchItem("auto_enable", R.string.crown_auto_enable_name, R.string.crown_auto_enable_desc,
            "表冠 自动启用 硬件", SettingsKeys.UI_ROTATORY_AUTO_ENABLE),
        SearchItem("compat", R.string.crown_compat_name, R.string.crown_compat_desc,
            "表冠 兼容 模式", SettingsKeys.UI_ROTATORY_COMPAT),
        SearchItem("detail", R.string.crown_detail, R.string.crown_sensitivity_desc,
            "表冠 灵敏度 速度 详情", SettingsKeys.UI_ROTATORY_DETAIL),
        SearchItem("comment", R.string.crown_comment, R.string.crown_sensitivity_desc,
            "表冠 灵敏度 速度 评论", SettingsKeys.UI_ROTATORY_COMMENT),
        SearchItem("general", R.string.crown_general, R.string.crown_sensitivity_desc,
            "表冠 灵敏度 速度 通用", SettingsKeys.UI_ROTATORY_GENERAL),
        SearchItem("image_zoom", R.string.crown_image_zoom_name, R.string.crown_image_zoom_desc,
            "表冠 缩放 图片", SettingsKeys.UI_ROTATORY_IMAGE_ZOOM),
        SearchItem("video_zoom", R.string.crown_video_zoom_name, R.string.crown_video_zoom_desc,
            "表冠 缩放 视频 播放", SettingsKeys.UI_ROTATORY_VIDEO_ZOOM),
        SearchItem("reverse_zoom", R.string.crown_reverse_zoom_name, R.string.crown_reverse_zoom_desc,
            "表冠 缩放 方向 反转", SettingsKeys.UI_ROTATORY_ZOOM_REVERSE),
        SearchItem("image_step", R.string.crown_image_step_name, R.string.crown_image_step_desc,
            "表冠 缩放 灵敏度 步进 图片", SettingsKeys.UI_ROTATORY_IMAGE_ZOOM_STEP),
        SearchItem("video_step", R.string.crown_video_step_name, R.string.crown_video_step_desc,
            "表冠 缩放 灵敏度 步进 视频", SettingsKeys.UI_ROTATORY_VIDEO_ZOOM_STEP)
    )
}
