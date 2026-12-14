package com.RobinNotBad.BiliClient.util

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.service.PlaybackKeepAliveAccessibilityService
import com.RobinNotBad.BiliClient.service.PlaybackService

/**
 * 后台播放保活的三件事：通知权限自查、电池优化/自启动引导、被掐断后的提示（控制台反馈 #476）。
 *
 * ── 为什么是「引导」而不是「保活」─────────────────────────────────────────
 * 视频解码与播放都在 PlayerActivity 里，PlaybackService 只是「前台服务 + 通知栏遥控」，
 * 它持有的播放页引用是弱引用。所以进程一旦被 ROM 掐掉，播放必然中断——服务侧再怎么保活
 * 也续不回来。本类能做的只有两件事：**降低进程被掐的概率**（白名单引导、无障碍服务提升
 * 优先级）与**让用户看懂发生了什么**（中断提示）。回评话术也是同一个口径，
 * 谁都不许把它说成「绝对保活」。
 *
 * ── 中断提示是启发式，不是事实记录 ─────────────────────────────────────────
 * 判据是「活命标记残留」：PlaybackService 的每秒 tick 在「服务活着且在播」时把当前时间戳
 * 写进 [SettingsKeys.PLAYBACK_ALIVE_MARKER]，正常收尾（onDestroy / 停顿一秒内）清掉。
 * 进程被 SIGKILL 时来不及清，标记留到下次回到播放页，于是「有标记 + 此刻并没有在后台播放」
 * 就近似等于「上次被系统掐断了」。它**不知道**是谁掐的（ROM 策略 / 内存压力 / 用户强停
 * 都长得一样），也不保证不误报：极端情况下（暂停与回前台几乎同时）会多提示一次。
 * 注释、文档与回评都按这个口径写。
 */
object PlaybackKeepAliveGuide {

    /**
     * 是否该弹「电池优化 / 自启动」引导。
     *
     * 只弹一次（[SettingsKeys.PLAYBACK_KEEPALIVE_GUIDE_SHOWN] 记账），并且已经在白名单里就不弹。
     */
    fun shouldShowBatteryGuide(alreadyShown: Boolean, ignoringBatteryOptimizations: Boolean): Boolean =
        !alreadyShown && !ignoringBatteryOptimizations

    /**
     * 是否该引导用户去系统设置里开无障碍保活。
     *
     * [alreadyPrompted] 是**进程级**的一次性标记（不是存档）：同一进程里最多提示一次，
     * 免得每次开后台播放都糊一张弹窗；服务已经启用则不再提示。任何情况下都不会自动开启。
     */
    fun shouldPromptAccessibility(alreadyPrompted: Boolean, serviceEnabled: Boolean): Boolean =
        !alreadyPrompted && !serviceEnabled

    /**
     * 是否该提示「上次后台播放被系统中断」。
     *
     * [hasMarker] 为真表示活命标记残留，[backgroundPlaying] 为真表示此刻服务确实还在后台播
     * （那就是正常的退后台再回来，不是中断）。
     */
    fun shouldReportInterruption(hasMarker: Boolean, backgroundPlaying: Boolean): Boolean =
        hasMarker && !backgroundPlaying

    /**
     * 判断 Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES 串里是否含有 [componentName]。
     *
     * 系统存的是「包名/类名:包名/类名」这种冒号分隔串（顺序、大小写都不保证），
     * 所以按整串比对、忽略大小写；用 contains 判断子串会被「同类名加后缀」蒙到。
     */
    fun isServiceListed(enabledServices: String?, componentName: String): Boolean {
        if (enabledServices.isNullOrBlank() || componentName.isEmpty()) return false
        return enabledServices.split(':').any { it.trim().equals(componentName, ignoreCase = true) }
    }

    /** 本应用无障碍保活服务的组件名（包名/类名），系统设置串按这个格式比对 */
    fun accessibilityComponentName(context: Context): String =
        ComponentName(context.packageName, PlaybackKeepAliveAccessibilityService::class.java.name).flattenToString()

    /** 无障碍保活服务此刻是否已被用户在系统设置里启用 */
    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val enabled = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (e: Exception) {
            // 少数 ROM 对 Secure 表做了限制，读不到就当未启用（把用户引导过去总比不提示好）
            null
        }
        return isServiceListed(enabled, accessibilityComponentName(context))
    }

    /** 本应用是否已在系统的「电池优化」白名单里（API 23 以下没有这个概念，视为已放行） */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return try {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 「后台/熄屏继续播放」开关被打开时的入口（挂在设置项回调上，见 PlayerSettingsGroups）。
     *
     * 两件事都不阻塞开关本身：用户已经打开了，这里只补上「没有通知就看不到播放条」的说明
     * 与白名单引导。开关的落盘由 SettingsAdapter 先做完，本方法只读不写。
     */
    fun onBackgroundPlaybackEnabled(context: Context) {
        ensureNotifications(context)
        showBatteryGuideIfNeeded(context)
    }

    /**
     * 通知权限自查：缺了就当场申请一次，并说明后果。
     *
     * 口径与 DownloadNotificationGate 一致——POST_NOTIFICATIONS 只决定「通知能不能显示」，
     * 拒绝不影响前台服务本身，所以**不**回滚开关，只用一条短提示讲清代价。
     */
    private fun ensureNotifications(context: Context) {
        if (notificationsReady(context)) return
        val activity = context as? Activity
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_NOTIFICATIONS
                )
            } catch (e: Exception) {
                Logu.w("PlaybackKeepAliveGuide", "申请通知权限失败：" + (e.message ?: ""))
            }
        }
        MsgUtil.showMsg(context.getString(R.string.playback_notification_missing))
    }

    private fun notificationsReady(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun showBatteryGuideIfNeeded(context: Context) {
        val shown = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYBACK_KEEPALIVE_GUIDE_SHOWN, false)
        if (!shouldShowBatteryGuide(shown, isIgnoringBatteryOptimizations(context))) return
        // 先记账再弹：进程在弹窗期间被杀也不会再弹第二次
        SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYBACK_KEEPALIVE_GUIDE_SHOWN, true)
        TerminalDialog.actionList(
            context = context,
            title = context.getString(R.string.playback_keepalive_guide_title),
            message = context.getString(R.string.playback_keepalive_guide_message),
            items = listOf(
                context.getString(R.string.playback_keepalive_guide_battery),
                context.getString(R.string.playback_keepalive_guide_accessibility),
                context.getString(R.string.playback_keepalive_dismiss)
            )
        ) { index ->
            when (index) {
                0 -> openBatteryOptimizationSettings(context)
                1 -> promptAccessibilityIfNeeded(context)
                else -> Unit
            }
        }.show()
    }

    /**
     * 引导去开无障碍保活：同一进程只提示一次，且**从不**替用户开启。
     *
     * 用户从系统设置回来不会自动记账——下次开关被打开时会重新判断
     * [isAccessibilityServiceEnabled]，已启用就不再提示。
     */
    fun promptAccessibilityIfNeeded(context: Context) {
        if (!shouldPromptAccessibility(accessibilityPromptedInProcess, isAccessibilityServiceEnabled(context))) return
        accessibilityPromptedInProcess = true
        TerminalDialog.choice(
            context = context,
            title = context.getString(R.string.playback_keepalive_accessibility_title),
            message = context.getString(R.string.playback_keepalive_accessibility_message),
            primaryText = context.getString(R.string.playback_keepalive_go_settings),
            secondaryText = context.getString(R.string.playback_keepalive_dismiss),
            onPrimary = { openAccessibilitySettings(context) },
            onSecondary = {}
        ).show()
    }

    /** 打开系统的无障碍设置页；打不开就只提示，不崩 */
    private fun openAccessibilitySettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            Logu.w("PlaybackKeepAliveGuide", "没有无障碍设置页：" + (e.message ?: ""))
            MsgUtil.showMsg(context.getString(R.string.playback_keepalive_settings_unavailable))
        } catch (e: Exception) {
            Logu.w("PlaybackKeepAliveGuide", "打开无障碍设置失败：" + (e.message ?: ""))
            MsgUtil.showMsg(context.getString(R.string.playback_keepalive_settings_unavailable))
        }
    }

    /**
     * 打开系统的「电池优化」列表页。
     *
     * 刻意不做「直达本应用的免优化弹窗」（ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS）：
     * 那条要先在清单里声明 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS（敏感权限），本轮只允许
     * 往清单里加无障碍服务声明，所以退一档去列表页，由用户自己把本应用挑出来放行——
     * 效果一样，只是多一次点选。见交付件「改法 2」的落地说明。
     */
    private fun openBatteryOptimizationSettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            Logu.w("PlaybackKeepAliveGuide", "没有电池优化列表页，回落应用详情页：" + (e.message ?: ""))
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                )
            } catch (e2: Exception) {
                MsgUtil.showMsg(context.getString(R.string.playback_keepalive_settings_unavailable))
            }
        } catch (e: Exception) {
            MsgUtil.showMsg(context.getString(R.string.playback_keepalive_settings_unavailable))
        }
    }

    /**
     * 活命标记：在播就写当前时间戳，不在播就清掉。
     *
     * 由 PlaybackService 的每秒 tick 调用。「不在播就清」是这套启发式能用的前提：
     * 用户把播放暂停在后台、过一会儿再回来时，标记已经在暂停后一秒内被清掉，
     * 不会误报成「被掐断」。
     */
    fun markAlive(playing: Boolean) {
        if (playing) {
            SharedPreferencesUtil.putLong(SettingsKeys.PLAYBACK_ALIVE_MARKER, System.currentTimeMillis())
        } else {
            clearAliveMarker()
        }
    }

    /** 清掉活命标记（正常收尾路径与提示过后都要清） */
    fun clearAliveMarker() {
        SharedPreferencesUtil.removeValue(SettingsKeys.PLAYBACK_ALIVE_MARKER)
    }

    /**
     * 回到播放页时调一次：标记残留且此刻没在后台播放，就提示「上次被系统中断」。
     *
     * **调用点必须在 PlaybackService.stop() 之前**——那边会把服务持有的播放页弱引用清掉，
     * 之后 isBackgroundPlaying() 恒为 false，正常退后台回来也会被误报。
     */
    fun reportInterruptionIfNeeded(context: Context) {
        val marker = SharedPreferencesUtil.getLong(SettingsKeys.PLAYBACK_ALIVE_MARKER, 0L)
        val backgroundPlaying = PlaybackService.isBackgroundPlaying()
        if (!shouldReportInterruption(marker > 0L, backgroundPlaying)) return
        clearAliveMarker()
        Logu.w("PlaybackKeepAliveGuide", "检测到后台播放中断（活命标记残留 " + marker + "）")
        MsgUtil.showMsgLong(context.getString(R.string.playback_interrupted_notice))
    }

    private const val REQUEST_NOTIFICATIONS = 4276

    /** 同一进程只提示一次无障碍引导（不落盘：下次启动再判断服务是否已启用） */
    @Volatile
    private var accessibilityPromptedInProcess = false
}
