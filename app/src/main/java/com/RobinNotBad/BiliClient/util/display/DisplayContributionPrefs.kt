package com.RobinNotBad.BiliClient.util.display

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 屏幕数据贡献的**独立授权与开关**。
 *
 * 与统计 / 崩溃上报完全解耦：自己的同意版本键、自己的开关，默认**关闭**。
 * 不碰 `TerminalApi.PRIVACY_VERSION`——否则老用户会被重新弹同意、现有统计会被连带停掉。
 */
object DisplayContributionPrefs {

    /** 授权说明的版本：文案改了要 +1，旧版本的同意不再算数。 */
    const val CONSENT_VERSION = 1

    fun consented(): Boolean = try {
        SharedPreferencesUtil.getInt(SettingsKeys.DISPLAY_CONTRIB_CONSENT_VERSION, 0) >= CONSENT_VERSION
    } catch (t: Throwable) {
        false
    }

    fun consentAt(): Long = try {
        SharedPreferencesUtil.getLong(SettingsKeys.DISPLAY_CONTRIB_CONSENT_AT, 0L)
    } catch (t: Throwable) {
        0L
    }

    /** 记一次同意（只记版本与时间，**不动开关**——开关由用户自己开）。 */
    fun acceptConsent() {
        try {
            SharedPreferencesUtil.putInt(SettingsKeys.DISPLAY_CONTRIB_CONSENT_VERSION, CONSENT_VERSION)
            SharedPreferencesUtil.putLong(SettingsKeys.DISPLAY_CONTRIB_CONSENT_AT, System.currentTimeMillis())
        } catch (t: Throwable) {
            // 偏好写不进去就当没同意：宁可不贡献，也不要在没记下同意的情况下上传
        }
    }

    fun isEnabled(): Boolean = consented() && try {
        SharedPreferencesUtil.getBoolean(SettingsKeys.DISPLAY_CONTRIB_ENABLED, false)
    } catch (t: Throwable) {
        false
    }

    fun setEnabled(on: Boolean) {
        try {
            SharedPreferencesUtil.putBoolean(SettingsKeys.DISPLAY_CONTRIB_ENABLED, on)
        } catch (t: Throwable) {
        }
    }

    /** 「包含设备型号」：关掉时报文里 `device.brand` / `device.model` 整个字段省略。 */
    fun includeModel(): Boolean = try {
        SharedPreferencesUtil.getBoolean(SettingsKeys.DISPLAY_CONTRIB_INCLUDE_MODEL, false)
    } catch (t: Throwable) {
        false
    }

    fun setIncludeModel(on: Boolean) {
        try {
            SharedPreferencesUtil.putBoolean(SettingsKeys.DISPLAY_CONTRIB_INCLUDE_MODEL, on)
        } catch (t: Throwable) {
        }
    }

    fun status(): DisplayContributionStatus? = DisplayContributionStatus.decode(
        try {
            SharedPreferencesUtil.getString(SettingsKeys.DISPLAY_CONTRIB_LAST_STATUS, "")
        } catch (t: Throwable) {
            ""
        }
    )

    fun setStatus(status: DisplayContributionStatus?) {
        try {
            SharedPreferencesUtil.putString(SettingsKeys.DISPLAY_CONTRIB_LAST_STATUS, status?.encode() ?: "")
        } catch (t: Throwable) {
        }
    }

    /** 撤回：同意版本清 0、开关关、状态清空。队列由 [DisplayContribution.revoke] 另外清。 */
    fun clearConsent() {
        try {
            SharedPreferencesUtil.putInt(SettingsKeys.DISPLAY_CONTRIB_CONSENT_VERSION, 0)
            SharedPreferencesUtil.putLong(SettingsKeys.DISPLAY_CONTRIB_CONSENT_AT, 0L)
            SharedPreferencesUtil.putBoolean(SettingsKeys.DISPLAY_CONTRIB_ENABLED, false)
            SharedPreferencesUtil.putBoolean(SettingsKeys.DISPLAY_CONTRIB_INCLUDE_MODEL, false)
            SharedPreferencesUtil.putString(SettingsKeys.DISPLAY_CONTRIB_LAST_STATUS, "")
        } catch (t: Throwable) {
        }
    }
}
