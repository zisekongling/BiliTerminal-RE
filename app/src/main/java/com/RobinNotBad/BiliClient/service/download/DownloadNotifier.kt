package com.RobinNotBad.BiliClient.service.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.util.DisguiseSilencer
import com.RobinNotBad.BiliClient.util.DownloadNotificationPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.util.Timer
import java.util.TimerTask

/**
 * 下载服务的通知栏逻辑：通道、两个 Builder、进度定时刷新、退出与完成通知。
 *
 * 刻意写成**普通 class 并持有 Service 引用**，而不是 object。
 * object 是进程级单例，它会跨批次抓住第一个 Service 的 Context 与 Timer：
 * 服务销毁后定时器还在跑（线程泄漏），并且继续往通知栏写一个已经死掉的服务的内容。
 * 本类由 DownloadService 在 onCreate 里 new 出来、放在 Service 的实例字段上，随 Service 一起回收。
 *
 * 通知相关的可变状态（statusBuilder / completionBuilder / notifyManager / notifyTimer）
 * **仍然声明在 DownloadService 实例上**，这里只读写、不另存一份，
 * 避免出现"两处真相"（谁是当前 Builder 取决于谁先写）。
 */
internal class DownloadNotifier(private val service: DownloadService) {

    private companion object {
        /**
         * 失败提醒的通知 id 基数（反馈 #468）。实际 id 取 `900 + 任务 id % 100`：
         * 避开前台进度通知（1027）与批次收尾通知（2），也不会和单个任务完成通知（100~199）撞号。
         */
        const val FAIL_ID_BASE = 900
    }

    /** 失败提醒的 Builder。惰性创建（见 [ensureFailBuilder]），本 Service 生命周期内复用。 */
    private var failBuilder: NotificationCompat.Builder? = null

    /** 当前是否开启「下载进度与完成通知」。现读存档，设置页改动后实时生效。 */
    fun isProgressNotifyEnabled(): Boolean = SharedPreferencesUtil.getBoolean(
        DownloadNotificationPolicy.KEY,
        DownloadNotificationPolicy.DEFAULT_ENABLED
    )

    /**
     * 创建通知通道与两个 Builder（原 DownloadService.onCreate 的通知部分）。
     * 只在 Service.onCreate 里调用一次。
     */
    fun init() {
        service.notifyManager = service.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                DownloadNotificationPolicy.CHANNEL_ID,
                service.getString(R.string.channel_download),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            channel.description = service.getString(R.string.channel_download)
            channel.setSound(null, null)
            channel.enableVibration(false)
            service.notifyManager.createNotificationChannel(channel)

            // 关闭「下载进度与完成通知」后，Android 8+ 仍用 IMPORTANCE_NONE 的静默渠道占位保活
            val silent = NotificationChannel(
                DownloadNotificationPolicy.SILENT_CHANNEL_ID,
                service.getString(R.string.channel_download_silent),
                NotificationManager.IMPORTANCE_NONE
            ).apply {
                description = service.getString(R.string.channel_download_silent_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            service.notifyManager.createNotificationChannel(silent)
        }

        val intent = Intent(service, DownloadListActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(service, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val enabled = isProgressNotifyEnabled()
        service.statusBuilder = NotificationCompat.Builder(service, DownloadNotificationPolicy.channelId(enabled))
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentTitle(service.getString(R.string.text_download_video))
            .setProgress(100, 0, false)
            .setContentIntent(pendingIntent)
            .setSound(null)
            .setVibrate(null)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        service.completionBuilder = NotificationCompat.Builder(service, DownloadNotificationPolicy.CHANNEL_ID)
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentTitle(service.getString(R.string.text_update_download_complete))
            .setContentIntent(pendingIntent)
            .setOngoing(false)
            .setSound(null)
            .setVibrate(null)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
    }

    /** 按当前开关状态构建前台通知（开启用正常渠道，关闭用静默保活渠道）。 */
    fun buildStatusNotification(enabled: Boolean): Notification {
        service.statusBuilder.setChannelId(DownloadNotificationPolicy.channelId(enabled))
        return service.statusBuilder.build()
    }

    /** 上次已发出的进度通知指纹，避免百分比与任务名未变化时每秒重复跨进程 notify()。 */
    @Volatile
    private var lastNotifyPercent = -1
    @Volatile
    private var lastNotifyTitle: String? = null

    /** 停止进度通知刷新定时器。 */
    fun stopNotifyProgress() {
        service.notifyTimer?.cancel()
        service.notifyTimer = null
        lastNotifyPercent = -1
        lastNotifyTitle = null
    }

    /**
     * 启动每 1.5 秒刷新一次的通知栏进度。
     * 定时器本身挂在 Service 的 notifyTimer 上，由 Service.onDestroy 负责 cancel。
     */
    fun startNotifyProgress() {
        if (!DownloadNotificationPolicy.shouldPostProgress(isProgressNotifyEnabled())) return
        // 幂等（审计 M11-d）：重复进入时不能无条件新建 Timer，否则旧 Timer 既没 cancel
        // 又丢掉了引用，泄漏一个线程并让它每秒继续往通知栏写。
        if (service.notifyTimer != null) return
        lastNotifyPercent = -1
        lastNotifyTitle = null
        service.notifyTimer = Timer()
        service.notifyTimer!!.schedule(object : TimerTask() {
            override fun run() {
                try {
                    if (DownloadService.section == null || service.notifyTimer == null)
                        return
                    if (!DownloadNotificationPolicy.shouldPostProgress(isProgressNotifyEnabled()))
                        return

                    val overall = DownloadService.computeOverallProgress(
                        DownloadRepository.getAll() ?: emptyList()
                    )
                    val percent = (overall * 100).toInt()
                    val title = DownloadService.section?.name_short
                        ?: service.getString(R.string.text_download_in_progress)
                    if (percent == lastNotifyPercent && title == lastNotifyTitle) return
                    lastNotifyPercent = percent
                    lastNotifyTitle = title

                    service.statusBuilder.setChannelId(DownloadNotificationPolicy.CHANNEL_ID)
                    service.statusBuilder.setContentText(
                        service.getString(R.string.text_download_total_progress, percent, title)
                    )
                    service.statusBuilder.setProgress(100, percent, false)
                    service.notifyManager.notify(service.FOREGROUND_ID, service.statusBuilder.build())
                } catch (e: Throwable) {
                    // TimerTask 抛出的未捕获异常会永久终止整个 Timer，进度通知从此静默失效且无任何提示。
                    // 这里必须吞掉异常让 Timer 继续跑，但要留下日志便于定位。
                    Logu.e("DownloadService", "刷新下载通知失败：${e.message}")
                }
            }
        }, 500, 1500)
    }

    /**
     * 缓存失败提醒用的通道与 Builder（反馈 #468）。
     *
     * 进度 / 完成通知从第一天起就 `.setSound(null).setVibrate(null)`（每次下载都响会烦死人），
     * 而用户要的恰恰是"失败了叫我一声"，两者不可能共用一条通道，故失败单开一条 IMPORTANCE_HIGH 通道。
     *
     * 惰性创建而不是放进 [init]：开关是运行期可改的，而 [init] 只在 Service.onCreate 跑一次。
     * 关掉开关时**既不建通道也不发通知**——否则系统通知设置里会多出一条能响的通道。
     *
     * 返回 null 表示这条提醒不该发（开关关闭）。
     */
    private fun ensureFailBuilder(): NotificationCompat.Builder? {
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE, true)) return null
        failBuilder?.let { return it }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(service.NOTIFICATION_CHANNEL_ID_FAIL,
                service.getString(R.string.channel_download_fail), NotificationManager.IMPORTANCE_HIGH)
            channel.description = service.getString(R.string.channel_download_fail)
            // 这条就是要响：系统默认通知音 + 振动
            channel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
            channel.enableVibration(true)
            service.notifyManager.createNotificationChannel(channel)
        }

        // 请求码用 1、与进度 / 完成通知那条（0）错开，两条 PendingIntent 才不会互相覆盖
        val intent = Intent(service, DownloadListActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(service, 1, intent, PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(service, service.NOTIFICATION_CHANNEL_ID_FAIL)
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentTitle(service.getString(R.string.channel_download_fail))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // API 26 以下没有通道，声音与振动只能写在 Builder 上；26+ 由通道决定
            .setDefaults(NotificationCompat.DEFAULT_ALL)
        failBuilder = builder
        return builder
    }

    /**
     * 发一条「缓存失败」提醒：带提示音与振动的通知 + 应用内 toast。
     *
     * @param content 正文（单任务时是「xxx 下载失败」，批次收尾时是「N 个任务下载失败」）
     * @param failId  任务 id，通知 id 取 `900 + failId % 100`
     */
    fun notifyFailure(content: String, failId: Int) {
        // 伪装期间连提示语都不许冒出来（toast 会盖在伪装页上），通知也不补发——
        // 失败的任务留在下载列表里，用户退出伪装后自己看得到。
        if (DisguiseSilencer.isActive()) return
        MsgUtil.showMsg(content)
        postFailure(content, FAIL_ID_BASE + failId % 100)
    }

    /**
     * 批次收尾的失败汇总提醒（「N 个任务下载失败」）。
     *
     * 与 [notifyFailure] 分开是因为它没有单个任务可挂：id 固定取 [FAIL_ID_BASE]，
     * 每次收尾覆盖上一条，不会在通知栏里堆一串总结。
     */
    fun notifyBatchFailure(content: String) {
        if (DisguiseSilencer.isActive()) return
        MsgUtil.showMsg(content)
        postFailure(content, FAIL_ID_BASE)
    }

    /** 真正落通知。开关关掉时返回 false，调用方自行决定是否退回静音通知。 */
    private fun postFailure(content: String, id: Int): Boolean {
        val builder = ensureFailBuilder() ?: return false
        builder.setContentText(content)
        service.notifyManager.notify(id, builder.build())
        return true
    }

    /**
     * 批次结束（无论成败）时的通知：撤掉前台通知。
     *
     * - 没有失败：仍是固定 id 2 的静音「下载结束」（成功下载不该吵人）；
     * - 有失败（[failCount] > 0）：改发带提示音 / 振动的失败提醒（反馈 #468）——
     *   失败的任务可能离用户开始缓存已经过了很久，只在任务当时响一次容易漏掉；
     * - 失败提醒被用户关掉时退回原来那条静音通知，别让人连"这批结束了、失败了几条"都看不到；
     * - 若「下载进度与完成通知」也关着，则不再发这条静音收尾通知。
     */
    fun notifyExit(content: String, failCount: Int = 0) {
        // 前台通知必须撤掉（服务已经结束，留着就是一条僵尸通知），哪怕是伪装期间
        service.notifyManager.cancel(service.FOREGROUND_ID)
        // 收尾的完成 / 失败提醒 + toast 在伪装期间全部跳过，理由同 notifyFailure
        if (DisguiseSilencer.isActive()) return
        MsgUtil.showMsg(content)
        if (failCount > 0 && postFailure(content, FAIL_ID_BASE)) return
        if (!DownloadNotificationPolicy.shouldPostCompletion(isProgressNotifyEnabled())) return
        service.completionBuilder.setContentTitle(service.getString(R.string.text_download_end))
        service.completionBuilder.setContentText(content)
        service.completionBuilder.setProgress(0, 0, false)
        service.notifyManager.notify(2, service.completionBuilder.build())
    }

    /** 混合批次的分段汇总使用独立 tag，不会覆盖普通任务 id 落在相同数值的通知。 */
    fun notifyGroupedCompletion(content: String) {
        if (DisguiseSilencer.isActive()) return
        MsgUtil.showMsg(content)
        if (!DownloadNotificationPolicy.shouldPostCompletion(isProgressNotifyEnabled())) return
        service.completionBuilder.setContentText(content)
        service.notifyManager.notify("grouped-pages", 0, service.completionBuilder.build())
    }

    /** 单个任务完成时的通知，id 由任务 id 派生（`id % 100 + 100`）；自动缓存（智能缓存）成功时不提醒。 */
    fun notifyCompletion(content: String, id: Int, automatic: Boolean = false) {
        if (automatic || DisguiseSilencer.isActive()) return
        MsgUtil.showMsg(content)
        if (!DownloadNotificationPolicy.shouldPostCompletion(isProgressNotifyEnabled())) return
        service.completionBuilder.setContentText(content)
        service.notifyManager.notify(id % 100 + 100, service.completionBuilder.build())
    }
}
