package com.RobinNotBad.BiliClient.util.view

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 本地屏幕校准的落盘与读取。
 *
 * <h3>状态机</h3>
 * 读配置不再是「能解出来就用、解不出来就静默 null」：
 * - [Status.NONE]：从没写过；
 * - [Status.OK]：存档与当前屏幕一致，直接用；
 * - [Status.PENDING]：分辨率变过，已按比例换算并写回，**仍然生效**，但设置页要提示用户确认；
 * - [Status.CORRUPT]：存档串坏了或配置不合法。**不静默丢弃**：原串留在原地，设置页给出提示与一键清除；
 * - [Status.AUTO_CLEARED]：换算后不合法、或触发了 [CalibrationRecoveryPolicy] 的自动回退，已清除并留提示。
 *
 * 换算 / 回退都发生在读取时（[state]），所以「开机检测到极端配置自动回退」不需要额外的启动流程：
 * 第一个读配置的页面就会把它处理掉。
 *
 * <h3>写入原子化</h3>
 * 主键用 `commit`（同步落盘，SharedPreferences 内部是写临时文件再改名，单键写入本身原子），
 * 并且**先写备份、再写主键**；「待确认」标记**先于**主键写入——中途被杀只会留下
 * 「标记在、存档还是旧的」，下一轮读取会重新换算，不会出现「换算结果生效了却没标记」或半截串。
 * 写之前还会把要写的串自解码一遍，写不进去的东西一律不写。
 */
object ScreenCalibration {

    /** 校准当前处于什么状态（设置页提示与日志都按它分支）。 */
    enum class Status { NONE, OK, PENDING, CORRUPT, AUTO_CLEARED }

    /** 一次读取的完整结果。 */
    data class State(
        val status: Status,
        /** 当前实际生效的配置（含分辨率变化后的换算结果）；没有可用的配置时为 null。 */
        val profile: ScreenProfile?,
        /** 存档解不开时的原因（[Status.CORRUPT] 才有）。 */
        val decodeError: ScreenProfile.DecodeError?,
        /** 自动回退的原因（[Status.AUTO_CLEARED] 才有）。 */
        val rollbackReason: CalibrationRecoveryPolicy.Reason?,
        /** 是否有可用的备份串（主键坏了时设置页可以提供「恢复上一份」）。 */
        val backupAvailable: Boolean
    )

    /** 存档原始串。 */
    val raw: String get() = SharedPreferencesUtil.getString(SettingsKeys.SCREEN_PROFILE, "").orEmpty()

    /** 最近一次自动回退 / 清除留下的提示（空串表示没有）。 */
    val notice: String get() = SharedPreferencesUtil.getString(SettingsKeys.SCREEN_PROFILE_NOTICE, "").orEmpty()

    /** 存档是否是「分辨率变化后换算出来的、还没经用户确认」。 */
    val pending: Boolean get() = SharedPreferencesUtil.getBoolean(SettingsKeys.SCREEN_PROFILE_PENDING, false)

    /** 备份串（写主键前留下的上一份）。 */
    val backup: String get() = SharedPreferencesUtil.getString(SettingsKeys.SCREEN_PROFILE_BACKUP, "").orEmpty()

    /**
     * 保存（或传 null 清除）一份校准。
     *
     * 保存成功即视为用户确认过：清掉「待确认」与提示标记。
     */
    fun save(profile: ScreenProfile?) {
        require(profile == null || profile.valid()) { "拒绝保存不合法的校准配置" }
        writeAtomically(profile?.encode().orEmpty())
        SharedPreferencesUtil.putBoolean(SettingsKeys.SCREEN_PROFILE_PENDING, false)
        SharedPreferencesUtil.putString(SettingsKeys.SCREEN_PROFILE_NOTICE, "")
    }

    /**
     * 应急清除：不经过校准界面，直接把校准清回「没有」。
     *
     * [reason] 非空时留一条提示（设置页显示「已自动回退：…」），传 null 表示用户自己点的清除。
     */
    fun clear(reason: String? = null) {
        writeAtomically("")
        SharedPreferencesUtil.putBoolean(SettingsKeys.SCREEN_PROFILE_PENDING, false)
        SharedPreferencesUtil.putString(SettingsKeys.SCREEN_PROFILE_NOTICE, reason.orEmpty())
    }

    /** 用户确认「待确认」的换算结果：不再提示，配置照旧生效。 */
    fun confirmPending() {
        SharedPreferencesUtil.putBoolean(SettingsKeys.SCREEN_PROFILE_PENDING, false)
    }

    /** 用户看过了自动回退的提示。 */
    fun dismissNotice() {
        SharedPreferencesUtil.putString(SettingsKeys.SCREEN_PROFILE_NOTICE, "")
    }

    /** 从备份恢复（主键坏了、但备份还在时用）。备份也坏了就什么都不做。 */
    fun restoreBackup(): Boolean {
        val parsed = ScreenProfile.parse(backup)
        val profile = parsed.profile ?: return false
        if (!profile.valid()) return false
        writeAtomically(profile.encode())
        SharedPreferencesUtil.putBoolean(SettingsKeys.SCREEN_PROFILE_PENDING, false)
        SharedPreferencesUtil.putString(SettingsKeys.SCREEN_PROFILE_NOTICE, "")
        return true
    }

    @Suppress("DEPRECATION")
    fun screen(context: Context): ScreenProfile {
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        val m = DisplayMetrics()
        display.getRealMetrics(m)
        return ScreenProfile(m.widthPixels, m.heightPixels, display.rotation)
    }

    /**
     * 当前生效的校准；没有可用配置时为 null（调用方回落到旧算法）。
     *
     * 校准界面「看真实页面」期间由 [previewWith] 临时顶替，**只在进程内存里、不落盘**，
     * 校准界面一关就恢复成存档里的值。
     */
    fun current(context: Context): ScreenProfile? = previewOverride ?: state(context).profile

    /** 校准界面的「真实页面预览」覆盖值；null 表示不覆盖。 */
    @Volatile
    private var previewOverride: ScreenProfile? = null

    /** 临时用一份草稿顶替存档（不落盘）；传 null 取消。不合法的草稿直接忽略，免得预览页吃到坏几何。 */
    fun previewWith(profile: ScreenProfile?) {
        previewOverride = profile?.takeIf { it.valid() }
    }

    /**
     * 读一次完整状态，必要时完成「分辨率变化换算」与「极端配置自动回退」。
     *
     * 有副作用但幂等：换算结果写回后，下一次读取就是 [Status.OK] / [Status.PENDING]，不会反复写。
     */
    fun state(context: Context): State {
        val stored = raw
        val parsed = ScreenProfile.parse(stored)
        val backupOk = ScreenProfile.parse(backup).profile != null
        val error = parsed.error
        if (error == ScreenProfile.DecodeError.EMPTY) {
            return State(Status.NONE, null, null, null, backupOk)
        }
        if (error != null || parsed.profile == null) {
            Logu.w("calibration", "校准存档不可用: $error raw=$stored")
            return State(Status.CORRUPT, null, error, null, backupOk)
        }

        val size = screen(context)
        val rotated = parsed.profile.atRotation(size.rotation)
        val matched = rotated.takeIf { it.width == size.width && it.height == size.height }
        val effective = matched ?: rotated.scaledTo(size.width, size.height)
        if (effective == null) {
            Logu.w(
                "calibration",
                "分辨率变化后按比例换算不合法，已清除: 存档 ${rotated.width}x${rotated.height} -> 屏幕 ${size.width}x${size.height}"
            )
            clear(NOTICE_RESOLUTION_UNUSABLE)
            return State(Status.AUTO_CLEARED, null, null, null, backupOk)
        }

        val reason = CalibrationRecoveryPolicy.rollbackReason(effective)
        if (reason != null) {
            Logu.w("calibration", "校准配置不可用，自动回退: $reason")
            clear(NOTICE_PREFIX + reason.name)
            return State(Status.AUTO_CLEARED, null, null, reason, backupOk)
        }

        if (matched == null) {
            // 分辨率变了：换算结果写回并标「待确认」。标记先落盘，主键后落盘（见类注释）。
            SharedPreferencesUtil.putBoolean(SettingsKeys.SCREEN_PROFILE_PENDING, true)
            writeAtomically(effective.encode())
            Logu.i(
                "calibration",
                "分辨率变化，已按比例换算并标记待确认: ${rotated.width}x${rotated.height} -> ${effective.width}x${effective.height}"
            )
        }
        val status = if (pending) Status.PENDING else Status.OK
        return State(status, effective, null, null, backupOk)
    }

    /** 自动回退提示的前缀（后面接 [CalibrationRecoveryPolicy.Reason] 的名字）。 */
    const val NOTICE_PREFIX = "rollback:"

    /** 分辨率变化后换算结果不合法、已清除的提示。 */
    const val NOTICE_RESOLUTION_UNUSABLE = "resolution_unusable"

    /**
     * 原子写主键：先备份旧值，再同步写新值；写之前自解码一遍，写不进去的东西不写。
     */
    private fun writeAtomically(value: String) {
        if (value.isNotEmpty() && ScreenProfile.parse(value).profile == null) {
            Logu.w("calibration", "拒绝写入无法解码的校准串: $value")
            return
        }
        val previous = raw
        if (previous.isNotEmpty() && previous != value) {
            SharedPreferencesUtil.putStringSync(SettingsKeys.SCREEN_PROFILE_BACKUP, previous)
        }
        SharedPreferencesUtil.putStringSync(SettingsKeys.SCREEN_PROFILE, value)
    }
}
