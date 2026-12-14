package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.util.UiText

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.message.MessageActivity
import com.RobinNotBad.BiliClient.activity.user.FollowingBangumisActivity
import com.RobinNotBad.BiliClient.player.PlaybackVolumeMode

/**
 * 新消息的通知栏通知（26.10.04 批次 5 的 C14）。
 *
 * 设计取舍：
 * - **只做通知栏提醒，不做 RemoteInput 速回**（用户拍板）：速回要额外申请权限、
 *   处理跨进程回复广播，而手表上打字成本本身就高，收益不抵复杂度。点通知＝打开消息页。
 * - **只在打开应用时检查，不做后台定时**（用户拍板）：项目里没有 WorkManager /
 *   AlarmManager 依赖，也不为此新增（见 `AGENTS.md`「不轻易引入新第三方库」）。
 *   触发点是 `BiliTerminal.onCreate` 里既有的未读检查。
 * - 通知 ID 避开既有两个：1027 = `DownloadService`、1028 = `PlaybackService`。
 */
object MsgNotifier {

    const val CHANNEL_ID = "private_msg_channel"

    /** 1027 被 DownloadService 占用、1028 被 PlaybackService 占用，勿改。 */
    private const val NOTIFICATION_ID = 1029

    /**
     * 是否该弹通知：开关打开、当前有未读、且未读比上次检查时变多。
     *
     * 抽成纯函数是因为错判的后果一头是"该提醒不提醒"，另一头是"每次打开应用都被骚扰"，
     * 两种都不会报错，只能靠单测锁死。
     */
    fun shouldNotify(previousUnread: Int, currentUnread: Int, enabled: Boolean): Boolean =
        enabled && currentUnread > 0 && currentUnread > previousUnread

    /**
     * 通知正文：私信与其它未读（回复/点赞/@）分开报，便于一眼判断值不值得点进去。
     */
    fun summaryText(privateMsgUnread: Int, otherUnread: Int): String {
        val parts = ArrayList<String>(2)
        if (privateMsgUnread > 0) parts.add(UiText.fmt(UiText.of("%1\$d 条新私信"), privateMsgUnread))
        if (otherUnread > 0) parts.add(UiText.fmt(UiText.of("%1\$d 条新消息"), otherUnread))
        return if (parts.isEmpty()) UiText.of("有新消息") else parts.joinToString("、")
    }

    /**
     * 发通知。任何异常都只记日志——通知失败绝不能影响未读检查本身。
     */
    fun notifyNewMessages(context: Context, privateMsgUnread: Int, otherUnread: Int) {
        // 伪装页在前台时一律不弹（26.12.13）：通知栏里冒出"有新私信"比屏幕内容更容易露馅，
        // 通知本身也不补发——退出伪装后未读数仍在，下次检查自然会再提醒。
        if (DisguiseSilencer.isActive()) return
        try {
            val manager = NotificationManagerCompat.from(context)
            // 13+ 未授予 POST_NOTIFICATIONS，或用户在系统设置里关掉了，直接放弃
            if (!manager.areNotificationsEnabled()) return

            ensureChannel(
                context, CHANNEL_ID, UiText.of("新消息"),
                UiText.of("收到新私信 / 新消息时的提醒")
            )

            val intent = Intent(context, MessageActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            val pendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.notification_small_icon)
                .setContentTitle(UiText.of("有新消息喵~"))
                .setContentText(summaryText(privateMsgUnread, otherUnread))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Logu.e("MsgNotifier", "发送通知失败: ${e.message}")
        }
    }

    /**
     * 撤销通知。进入消息页把未读清零时调用，否则"看过了通知还挂着"。
     */
    fun cancel(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        } catch (e: Exception) {
            Logu.e("MsgNotifier", "撤销通知失败: ${e.message}")
        }
    }

    // ==================== 追番更新提醒（26.10.04 批次 5 的 C16） ====================

    const val BANGUMI_CHANNEL_ID = "bangumi_update_channel"

    /**
     * 「完全静音」档专用的静默通道（26.12.08，反馈 #460）。
     *
     * 通道的响铃属性建好之后改不了，所以不能复用 [BANGUMI_CHANNEL_ID]：另起一个
     * IMPORTANCE_LOW + 无声无震的通道，静音档通知走它，通知本身照常显示。
     */
    const val SILENT_CHANNEL_ID = "biliterminal_silent"

    /** 1027 下载 / 1028 播放 / 1029 新消息已占用，追番更新用 1030，勿改。 */
    private const val BANGUMI_NOTIFICATION_ID = 1030

    /**
     * 追番更新通知正文：一部就报名字，多部报第一部 + 总数，避免手表上一屏塞不下。
     */
    fun bangumiSummaryText(titles: List<String>): String = when {
        titles.isEmpty() -> UiText.of("有追番更新了")
        titles.size == 1 -> UiText.fmt(UiText.of("《%1\$s》更新了"), titles[0])
        else -> UiText.fmt(UiText.of("《%1\$s》等 %2\$d 部追番更新了"), titles[0], titles.size)
    }

    /**
     * 追番更新通知。点通知进「追番列表」页（`FollowingBangumisActivity`）。
     *
     * 与 `notifyNewMessages` 分开是因为两者生命周期不同：消息通知会在进消息页时被撤销，
     * 追番通知没有对应的"已读"动作，只能等下次检查覆盖或用户手动划掉。
     */
    fun notifyBangumiUpdates(context: Context, titles: List<String>) {
        if (titles.isEmpty()) return
        // 伪装期间不弹（同 notifyNewMessages）；追番快照已经写过，退出后不会重复提醒
        if (DisguiseSilencer.isActive()) return
        try {
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return

            // 声音输出 = 完全静音时，通知照常显示但不该出声（反馈 #460）
            val silent = PlaybackVolumeMode.isSilenced(context)
            val channelId = if (silent) SILENT_CHANNEL_ID else BANGUMI_CHANNEL_ID
            ensureChannel(
                context, channelId, UiText.of("追番更新"),
                UiText.of("追的番剧有更新时提醒（只在打开应用时检查）"),
                silent = silent
            )

            val intent = Intent(context, FollowingBangumisActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            val pendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.notification_small_icon)
                .setContentTitle(UiText.of("追番更新啦~"))
                .setContentText(bangumiSummaryText(titles))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(BANGUMI_NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Logu.e("MsgNotifier", "发送追番更新通知失败: ${e.message}")
        }
    }

    /**
     * Android 8.0+ 必须先把通道建出来，重复创建同名通道是幂等的。
     *
     * [silent] = true 时建一个不发声、不震动的低优先级通道（完全静音档用）。
     */
    private fun ensureChannel(
        context: Context, id: String, name: String, description: String, silent: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val importance = if (silent) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT
        val channel = NotificationChannel(id, name, importance)
        channel.description = description
        if (silent) {
            channel.setSound(null, null)
            channel.enableVibration(false)
        }
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }
}