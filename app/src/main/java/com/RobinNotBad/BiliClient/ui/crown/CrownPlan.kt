package com.RobinNotBad.BiliClient.ui.crown

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import com.RobinNotBad.BiliClient.util.SettingsKeys as Keys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil as Prefs

/** 预设只决定已经确认的表冠如何滚动，绝不能把品牌当成输入设备身份。 */
internal enum class CrownProfile(val key: String, val gain: Float, val tickSpacing: Float) {
    GENERIC("generic", 1f, 1.25f),
    OPPO("oppo", .7f, .5f),
    HUAWEI("huawei", 1f, 1f),
    XIAOMI("xiaomi", 1.35f, 2f),
    SAMSUNG("samsung", .95f, .95f);

    companion object {
        fun parse(key: String?) = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }

        fun detect(brand: String?, manufacturer: String?, watch: Boolean): CrownProfile {
            if (!watch) return GENERIC
            val name = brand?.trim()?.takeUnless { it.isEmpty() || it.equals("unknown", true) }
            return parse(name ?: manufacturer?.trim()) ?: GENERIC
        }
    }
}

internal enum class CrownMode { AUTO, SYSTEM, MANUAL, CUSTOM }

/** 试滚、校准与正式滚动共用一份方案。独立场景的开关和页面倍率不随方案改写。 */
internal data class CrownPlan(
    val mode: CrownMode = CrownMode.AUTO,
    val base: CrownProfile = CrownProfile.GENERIC,
    val speed: Int = 2,
    val calibration: Float = 1f,
    val reverse: Boolean = false,
    val haptics: Boolean = true,
    val compat: Boolean = true
) {
    fun select(next: CrownMode, profile: CrownProfile = base) = copy(
        mode = next, base = profile,
        calibration = if (next == CrownMode.CUSTOM && mode == next && profile == base) calibration else 1f
    )

    val scale: Float get() = speeds[speed.coerceIn(0, 4)] * base.gain *
        if (mode == CrownMode.CUSTOM) safeFactor(calibration) else 1f

    companion object {
        private val speeds = floatArrayOf(.48f, .74f, 1f, 1.45f, 2.1f)
        fun safeFactor(value: Float) = if (value.isFinite() && value > 0f)
            value.coerceIn(1f / 32f, 8f) else 1f
    }
}

internal object CrownPreferences {
    // 图片和视频共用默认方向。存档中明确关闭的用户继续沿用原选择。
    const val DEFAULT_ZOOM_REVERSE = true

    fun detected(context: Context): CrownProfile {
        // 型号白名单只用于默认手感，不能据此认定任何鼠标事件都是表冠。
        if (Build.BRAND.equals("OPPO", true) && Build.MODEL.equals("OWW211", true)) return CrownProfile.OPPO
        val watch = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_WATCH || context.packageManager.hasSystemFeature("android.hardware.type.watch")
        val profile = CrownProfile.detect(Build.BRAND, Build.MANUFACTURER, watch)
        // 同品牌国行和海外系统可能不同。未标定的 OPPO / 小米设备沿用标准滚动，可手动选档。
        return when (profile) {
            CrownProfile.OPPO -> CrownProfile.GENERIC
            CrownProfile.XIAOMI -> if (Build.DEVICE.lowercase(java.util.Locale.ROOT) in
                setOf("axolotlte", "baiji", "grass")) profile else CrownProfile.GENERIC
            else -> profile
        }
    }

    fun enabled() = Prefs.getBoolean(Keys.UI_ROTATORY_ENABLE, Prefs.getBoolean(Keys.CROWN_AUTO_ENABLE, true))

    /** 老预设与页面浮点倍率独立。这里不把旧倍率再折成速度档，否则会乘两次。 */
    fun load(detected: CrownProfile): CrownPlan {
        val old = Prefs.getString(Keys.CROWN_LEGACY_PROFILE, null)
        val legacy = CrownProfile.parse(old)
        val stored = Prefs.getString(Keys.CROWN_MODE, null)
        val mode = CrownMode.entries.firstOrNull { it.name == stored } ?: when {
            legacy != null -> CrownMode.MANUAL
            old == "off" -> if (Prefs.getBoolean(Keys.UI_ROTATORY_ENABLE, false))
                CrownMode.MANUAL else CrownMode.SYSTEM
            else -> CrownMode.AUTO
        }
        val base = when (mode) {
            CrownMode.AUTO -> detected
            CrownMode.SYSTEM -> CrownProfile.GENERIC
            else -> CrownProfile.parse(Prefs.getString(Keys.CROWN_BASE, null)) ?: legacy ?: CrownProfile.GENERIC
        }
        return CrownPlan(
            mode, base, Prefs.getInt(Keys.CROWN_SPEED, 2).coerceIn(0, 4),
            CrownPlan.safeFactor(Prefs.getFloat(Keys.CROWN_CALIBRATION, 1f)),
            Prefs.getBoolean(Keys.CROWN_REVERSE, false),
            Prefs.getBoolean(Keys.CROWN_HAPTICS, true),
            Prefs.getBoolean(Keys.CROWN_COMPAT, true)
        )
    }

    /** 仅在用户确认后一次性提交草稿。不动原始预设、页面倍率、缩放、音量等独立设置。 */
    fun save(plan: CrownPlan) {
        Prefs.getSharedPreferences()?.edit()
            ?.putString(Keys.CROWN_MODE, plan.mode.name)
            ?.putString(Keys.CROWN_BASE, plan.base.key)
            ?.putInt(Keys.CROWN_SPEED, plan.speed.coerceIn(0, 4))
            ?.putFloat(Keys.CROWN_CALIBRATION, CrownPlan.safeFactor(plan.calibration))
            ?.putBoolean(Keys.CROWN_REVERSE, plan.reverse)
            ?.putBoolean(Keys.CROWN_HAPTICS, plan.haptics)
            ?.putBoolean(Keys.CROWN_COMPAT, plan.compat)
            ?.apply()
    }

    fun zoomEnabled(image: Boolean): Boolean {
        // 旧品牌档默认接管缩放。仅调整速度或校准时不能悄悄打开独立操作。
        val key = if (image) Keys.CROWN_IMAGE_ZOOM else Keys.CROWN_VIDEO_ZOOM
        return Prefs.getBoolean(key, CrownProfile.parse(Prefs.getString(Keys.CROWN_LEGACY_PROFILE, null)) != null)
    }

    fun zoomStep(image: Boolean): Float {
        val raw = Prefs.getFloat(if (image) Keys.CROWN_IMAGE_STEP else Keys.CROWN_VIDEO_STEP, 0f)
        return if (!raw.isFinite() || raw <= 0f) {
            if (image) 1.15f else 1.08f
        } else raw.coerceIn(1.01f, 3f)
    }

    fun zoomFactor(image: Boolean, direction: Int): Float {
        val step = zoomStep(image)
        val reverse = Prefs.getBoolean(Keys.CROWN_ZOOM_REVERSE, DEFAULT_ZOOM_REVERSE)
        return if ((direction < 0) xor reverse) step else 1f / step
    }
}
