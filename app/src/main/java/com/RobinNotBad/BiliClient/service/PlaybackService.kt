package com.RobinNotBad.BiliClient.service

import com.RobinNotBad.BiliClient.util.UiText

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.PlaybackKeepAliveGuide
import com.RobinNotBad.BiliClient.util.PlaybackWakeLock
import com.RobinNotBad.BiliClient.util.PlaybackWakeLockPolicy
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.Timer
import java.util.TimerTask

/**
 * 后台/熄屏播放的前台服务与通知栏遥控。
 *
 * 设计上刻意保持"服务是壳、播放器是主"：
 * - 播放器实例（IjkMediaPlayer、弹幕、全部状态）仍然只归 [PlayerActivity] 持有，
 *   本服务不接管、也不重建任何播放逻辑，只在进程被保活期间每秒刷一次通知。
 * - 服务通过 [WeakReference] 反查播放页状态，反过来播放页通过本服务的公开方法
 *   转发"暂停/播放/关闭"指令，全程在主线程执行。
 *
 * 之所以必须用前台服务而不是普通后台线程：Android 8 起后台进程随时可能被回收，
 * 而本服务的目标恰恰是"熄屏后不被回收"。
 *
 * ── 26.11.17 起：启动方式改为 startService，5 秒义务从源头消失 ──────────────
 * 线上崩溃 #354 / #212 / #365 三次都是同一个异常（`startForegroundService() did not then
 * call startForeground()`），且都发生在低配手表上：播放页重建时主线程被占满，
 * `onCreate` / `onStartCommand` 这两条主线程消息迟迟排不上，5 秒计时到期就崩进程。
 * 加埋点、加看门狗、把失败路径改成重试都只能"少崩一点"，挡不住主线程忙。
 * 因此 [start] 改成普通 `startService()`：**不产生这条义务**，服务照样在 `onCreate` 里
 * `startForeground()`（行为不变，仍是前台服务、不再被后台回收），只是不再有"5 秒内不进前台就崩"。
 * 调用点只有 [PlayerActivity.onPause]，那一刻应用仍有可见界面，`startService` 合法；
 * 万一某机型把它判成后台启动（`IllegalStateException`），[start] 退回 `startForegroundService`
 * ——此时义务重新出现，靠下面的 `onCreate` 立刻兑现。
 *
 * ── 历史："5 秒义务"（26.10.11 修线上崩溃时补充，保留作背景）────────────
 * `Context.startForegroundService()` 一旦调用，系统就给这次启动记一笔账：
 * 服务必须在 **5 秒内** 调 `startForeground()`，否则系统直接往 app 主线程抛
 * `RemoteServiceException: Context.startForegroundService() did not then call
 * Service.startForeground()`，**整个进程崩掉**（26.10.10 线上实际发生）。
 * 兑现义务有两条硬性要求，两条都在下面代码里，别改回去：
 * 1. **越早越好**：`onCreate()` 里就进前台（不能只在 `onStartCommand()` 里）。
 *    `onCreate` 与 `onStartCommand` 是主线程上两条**独立的消息**，主线程忙（本机
 *    3906MB/2591MB 的手表上创建服务本来就慢）时两者之间可以隔很久。
 * 2. **进前台之前不许停服务**：见 [stop] 的注释。
 *
 * ── 26.11.17 复核 AOSP 语义（8.1 / 11 两版 `ActiveServices` 一致，别照着旧注释想当然）──
 * - 服务**已经在**前台时又收到一次 `startForegroundService()`：`sendServiceArgsLocked` 里
 *   `if (r.fgRequired && !r.fgWaiting) { if (!r.isForeground) 排计时器 else r.fgRequired = false; }`
 *   ——义务当场作废、根本不排 5 秒计时。所以 [stop] 的 delay 只是防"**新起的**服务还没进来"，
 *   并不需要防"已在台的服务再收一次 start"。
 * - 但"没兑现就把服务销毁"**不是安静作废**：`bringDownServiceLocked` 在 `r.fgRequired` 仍为
 *   true 时会立刻 `sendMessage(SERVICE_FOREGROUND_CRASH_MSG)`，一样崩，只是崩得更快。
 *   所以失败路径（`enterForeground()` 返回 false）同样必须当崩溃路径看待。
 * - 由此剩下两条真实可崩路径：**(a) 主线程被占满/进程被冻结，`onCreate` 迟迟跑不到，5 秒计时到期；
 *   (b) `enterForeground()` 失败**。下面的日志与看门狗就是为 (a) 留证据。
 */
class PlaybackService : Service() {

    companion object {
        const val ACTION_TOGGLE = "com.RobinNotBad.BiliClient.action.PLAYBACK_TOGGLE"
        const val ACTION_STOP = "com.RobinNotBad.BiliClient.action.PLAYBACK_STOP"

        private const val CHANNEL_ID = "playback_channel"
        private const val NOTIFICATION_ID = 1028 // 1027 被 DownloadService 占用，勿改
        private const val REFRESH_INTERVAL_MS = 1000L

        /**
         * 通知指纹里位置的量化粒度（毫秒）。
         *
         * 通知正文只显示到秒，位置每秒一变就等于每秒一次 `notify()`——手表上一次 `notify()`
         * 是一次 binder 调用加一次完整通知重建，播放全程持续如此是实打实的唤醒与耗电。
         * 量化到 10 秒后，播放中大部分 tick 算出来的指纹与上一次相同，直接跳过（26.11.27）。
         */
        private const val NOTICE_POSITION_BUCKET_MS = 10_000

        /** 只持有弱引用：播放页被销毁后服务必须能自己结束，不能把 Activity 泄漏到进程级 */
        @Volatile
        private var playerRef: WeakReference<PlayerActivity>? = null

        /**
         * 服务是否已经成功进入前台，也就是 `startForegroundService()` 的"5 秒义务"是否已兑现。
         * [stop] 靠它决定"现在能不能直接 stopService"。
         *
         * 进程级单实例：`foregrounded == false` 就意味着**当前没有任何前台的服务实例**
         * （服务活着 ⇒ 一定走过 `enterForeground()`），[stop] 的延迟语义建立在这个不变式上。
         */
        @Volatile
        private var foregrounded = false

        /**
         * 在服务进入前台**之前**收到的 [stop] 请求。
         *
         * 此时绝不能 `stopService()`（会把义务作废、5 秒后崩进程，见 [stop]），
         * 于是记一笔，交给 `onStartCommand` 在进场之后立刻消费掉（`stopSelf()`）。
         * 每轮 [start] 都会复位它，所以它永远不会误伤一次新的启动。
         */
        @Volatile
        private var stopPending = false

        /** `start()` 记下的 `SystemClock.uptimeMillis()`，定位"义务为什么没在 5 秒内兑现"用；0 表示当前没有未结的启动请求 */
        @Volatile
        private var lastStartElapsed = 0L

        /** 从 start() 到 onCreate/onStartCommand 超过这个时长（毫秒）就以 W 级记一笔（release 包里 v/d/i 不落缓冲区） */
        private const val START_DELAY_WARN_MS = 1000L

        /** 看门狗：start() 之后这么久还没进前台，就记一条 W */
        private const val START_WATCHDOG_MS = 3000L

        /**
         * [lastStartElapsed] 的保鲜期：超过这个时长就不再拿它算差值。
         * 服务不通过 [start]（比如通知栏按钮的 PendingIntent 直接 startService）启动时，
         * 那个字段可能还是几小时前留下的，算出来的差值毫无意义。
         */
        private const val START_DELAY_MAX_AGE_MS = 30_000L

        /**
         * 启动后台播放保活。调用点只在 [PlayerActivity.onPause]，
         * 此时应用仍处于"有可见界面"的豁免范围内，不会被 Android 12 的后台启动限制拦截。
         *
         * **26.11.17 起用 `startService()`，不再是 `startForegroundService()`**：后者会给这次
         * 启动记一笔"5 秒内必须 startForeground"的义务，低配手表上播放页重建把主线程占满时，
         * 服务还没轮到 `onCreate` 就超时崩进程（崩溃 #354 / #212 / #365）。改用普通启动后
         * 这条义务根本不存在——服务晚一点进前台只是晚一点，不会崩。前台通知由 [onCreate]
         * 里的 `enterForeground()` 照旧挂上，熄屏保活行为不变。
         * 被判成后台启动（`IllegalStateException`）时退回 `startForegroundService`，
         * 那种情形下义务重新出现，交给 `onCreate` 立刻兑现。
         */
        @JvmStatic
        fun start(context: Context, activity: PlayerActivity) {
            playerRef = WeakReference(activity)
            // 新一轮启动作废上一次"进场前收到的 stop"：否则这一轮刚进场就会被自己人 stopSelf 掉
            stopPending = false
            val intent = Intent(context, PlaybackService::class.java)
            val startedAt = SystemClock.uptimeMillis()
            lastStartElapsed = startedAt
            try {
                try {
                    context.startService(intent)
                } catch (e: IllegalStateException) {
                    Logu.w(
                        "PlaybackService.start",
                        "startService 被拒（判成后台启动），退回 startForegroundService：" + (e.message ?: "")
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        throw e
                    }
                }
                armStartWatchdog(startedAt)
            } catch (e: Exception) {
                lastStartElapsed = 0L
                // Android 12+ 的 ForegroundServiceStartNotAllowedException、厂商省电策略等
                playerRef = null
                Logu.e("PlaybackService.start", e.message ?: "启动后台播放服务失败")
                CenterThreadPool.runOnUiThread { MsgUtil.showMsg(UiText.of("后台播放启动失败")) }
            }
        }

        /**
         * 看门狗：`start()` 之后 [START_WATCHDOG_MS] 还没进前台，就以 W 级记一条。
         *
         * 这条日志原本是给「5 秒义务超时」攒证据用的：release 包里只有 w/e/wtf 会进
         * [Logu] 的内存缓冲，而崩溃报告正是把那份缓冲一起带上来的。26.11.17 改用
         * `startService()` 后义务已消失（见 [start]），它降级成"服务起得慢不慢"的观测点：
         * 有这条 ⇒ 低配机上 onCreate 确实被主线程拖住了（用户体验层面仍是问题）；没有 ⇒ 正常。
         *
         * 到期时若已有更新的启动（[lastStartElapsed] 被改写）或服务已销毁（[onDestroy] 清零），静默跳过。
         */
        private fun armStartWatchdog(startedAt: Long) {
            Handler(Looper.getMainLooper()).postDelayed({
                if (lastStartElapsed == startedAt && !foregrounded) {
                    Logu.w(
                        "PlaybackService.start",
                        "启动后 " + START_WATCHDOG_MS + "ms 仍未进入前台（onCreate 可能被主线程拖住，也可能已收到 stop）"
                    )
                }
            }, START_WATCHDOG_MS)
        }

        /**
         * 回到前台或退出播放页时调用，通知栏遥控不应残留。
         *
         * ⚠ 26.10.10 线上崩溃（`RemoteServiceException: Context.startForegroundService()
         * did not then call Service.startForeground()`）的根因就在这几十行里：
         * `start()`（`onPause`）与本方法（`onResume` / `onDestroy`）本来就紧挨着，
         * 用户在起服务后几秒内回到前台、或者页面被快速销毁，都会走到这里。
         * 而"创建服务"是异步的——低内存手表上可能几百毫秒到数秒才轮到 `onCreate`。
         * 若在服务还没进前台时直接 `stopService()`，这次 `startForegroundService()`
         * 留下的义务就**永远没人兑现**，5 秒后系统判定"服务没进前台"，
         * 直接崩掉整个进程（崩的是主线程，用户看到的是应用闪退）。
         *
         * 所以：**没进前台就不发停止指令**，只记一笔 [stopPending]，让服务自己在
         * `onStartCommand` 里先 `startForeground()`（义务兑现）再 `stopSelf()`。
         * 结果一样干净——服务不会残留、通知不会残留——但不会崩。
         *
         * 26.11.17 起 [start] 改走 `startService()`，已经不存在这条义务；这里的延迟语义
         * 保留下来当"兜底"——秒级窗口内服务还没建好时直接 stopService 也没坏处，但留一手更稳。
         */
        @JvmStatic
        fun stop(context: Context) {
            playerRef = null
            if (!foregrounded) {
                stopPending = true
                Logu.d("PlaybackService.stop", "服务尚未进前台，登记 stopPending 交给 onStartCommand 收尾")
                return
            }
            try {
                context.stopService(Intent(context, PlaybackService::class.java))
            } catch (e: Exception) {
                Logu.e("PlaybackService.stop", e.message ?: "停止后台播放服务失败")
            }
        }

        /**
         * 是否正在后台播放（顶栏灵动岛用）。
         *
         * 只读内存字段：服务没进前台、播放页已销毁、或播放器实际没在播，都返回 false。
         * 不做 JNI 调用（[PlayerActivity.serviceIsPlaying] 内部只读 `@Volatile` 字段）。
         */
        @JvmStatic
        fun isBackgroundPlaying(): Boolean {
            val player = playerRef?.get() ?: return false
            return foregrounded && !player.serviceGone() && player.serviceIsPlaying()
        }
    }

    private lateinit var notifyManager: NotificationManager
    private var timer: Timer? = null

    override fun onCreate() {
        super.onCreate()
        logStartDelta("onCreate")
        // 通知管理器与渠道创建都可能因厂商策略在这一步抛异常；它们绝不能挡在 startForeground 前面：
        // 26.11.17 前那会让「5 秒义务」无人兑现直接崩进程，现在虽然义务已消失（start 改走 startService），
        // 但 onCreate 半途抛异常仍会导致服务没进前台、熄屏后被系统回收——同样必须兜住。
        try {
            notifyManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(CHANNEL_ID, UiText.of("后台播放"), NotificationManager.IMPORTANCE_LOW)
                channel.description = UiText.of("后台/熄屏播放时的常驻遥控通知")
                channel.setShowBadge(false)
                channel.setSound(null, null)
                channel.enableVibration(false)
                notifyManager.createNotificationChannel(channel)
            }
        } catch (e: Exception) {
            Logu.e("PlaybackService.onCreate", e.message ?: "初始化通知渠道失败")
        }
        // 越早进前台越好：onStartCommand 是主线程上另一条消息，低配机上可能被拖到几百毫秒甚至数秒之后，
        // 这段时间里服务还是后台服务、随时可能被回收。失败时**不**在这里 stopSelf——onStartCommand
        // 紧接着还会再试一次（重复 startForeground 无害），把第二次机会留给它。
        if (!enterForeground()) Logu.w("PlaybackService.onCreate", "进入前台失败，交给 onStartCommand 重试一次")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        logStartDelta("onStartCommand")
        // onCreate 已经进过一次前台，而 onCreate 只跑一次；onStartCommand 却可能被反复投递
        // （系统重建、通知栏按钮、弱引用重挂），所以这里再进一次，保证每次启动都以"已在前台"收尾
        // （重复 startForeground 无害）。26.11.17 起启动不再记「5 秒义务」，这条失败分支里
        // stopSelf() 只是放弃保活，不再崩进程。
        //
        // START_STICKY（控制台反馈 #476）：服务被系统回收后由系统重建一次，哪怕重建时播放页
        // 已经不在了也无害——重建时 player() 为 null，一秒内 tick 就会自己 stopSelf()。
        // 收益有限（真正被 ROM 整进程掐掉时重建也回不来），但成本只是一次空转，值得试。
        if (!enterForeground()) {
            stopSelf()
            return START_STICKY
        }

        // 进场前就收到过 stop()：义务已经兑现，现在可以安全收尾了。
        // 绝不能提前到 enterForeground() 之前 stopSelf——那正是崩溃的成因。
        if (stopPending) {
            stopPending = false
            stopSelf()
            return START_STICKY
        }

        // 定时器必须等进了前台再开：它 1 秒后就会尝试 stopSelf()，
        // 若在 onCreate 里提前开、又碰上主线程被占满，它会抢在 onStartCommand 之前把服务停掉，
        // 义务同样兑现不了。
        startUpdateTimer()

        when (intent?.action) {
            ACTION_TOGGLE -> player()?.serviceTogglePlay()
            ACTION_STOP -> {
                player()?.serviceStopPlayback()
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 从最近任务里划掉时进程可能很快被杀，先补一次进度上报
        player()?.serviceReportNow()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        timer?.cancel()
        timer = null
        // 服务工作期间持着 CPU 锁（反馈 #305）：这里是所有收尾路径的汇合点
        // （播放页没了 / 通知栏关闭 / 划掉任务 / 进前台失败 stopSelf），必须放掉。
        PlaybackWakeLock.release()
        // 服务正常收尾：清掉活命标记，免得下次回到播放页把它误报成「被系统中断」
        PlaybackKeepAliveGuide.clearAliveMarker()
        playerRef = null
        // 复位进程级状态：服务已销毁，下一次 start() 从零开始
        foregrounded = false
        stopPending = false
        // 清零后，尚未到期的看门狗不会再为这一次启动报警（服务确实起过了）
        lastStartElapsed = 0L
        super.onDestroy()
    }

    private fun player(): PlayerActivity? = playerRef?.get()

    /**
     * 打一条「距 [start] 请求过了多久」的日志。
     *
     * 正常情况（不到 [START_DELAY_WARN_MS]）只走 d 级，release 包不落盘、崩溃报告里也不会多出噪声；
     * 超时才升到 W 级——而 W 才会进 [Logu] 的内存缓冲，随崩溃报告一起上传。
     * 「5 秒义务」超时的现场证据就靠这几行。
     */
    private fun logStartDelta(stage: String) {
        val startedAt = lastStartElapsed
        if (startedAt <= 0L) {
            Logu.d("PlaybackService." + stage, "无未结的 start() 请求")
            return
        }
        val cost = SystemClock.uptimeMillis() - startedAt
        if (cost > START_DELAY_MAX_AGE_MS) {
            // 记录过期：这次启动不是 start() 发起的（通知栏按钮 / 系统重启服务等）
            Logu.d("PlaybackService." + stage, "无未结的 start() 请求（记录已过期）")
            return
        }
        if (cost >= START_DELAY_WARN_MS) {
            Logu.w("PlaybackService." + stage, "距 start() 请求已过 " + cost + "ms")
        } else {
            Logu.d("PlaybackService." + stage, "距 start() 请求 " + cost + "ms")
        }
    }

    /**
     * 兑现"5 秒义务"：把通知挂上去、把服务推进前台。
     *
     * @return 是否成功进入前台。失败同样是一条崩溃路径：按 AOSP `bringDownServiceLocked`，
     *         带着未兑现的义务销毁服务会**立刻**抛 `SERVICE_FOREGROUND_CRASH_MSG`（不是安静作废）。
     *         所以现在先让 `onStartCommand` 再试一次，两处都失败才 `stopSelf()` 收尾。
     */
    private fun enterForeground(): Boolean {
        val notification = try {
            buildNotification()
        } catch (e: Exception) {
            // 组装通知（读播放页状态、查 launchIntent）失败也绝不能挡在 startForeground 前面：
            // 宁可先挂一条兜底通知把义务兑现掉，也不能让系统 5 秒后崩掉整个进程。
            Logu.e("PlaybackService.buildNotification", e.message ?: "组装播放通知失败")
            buildFallbackNotification()
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregrounded = true
            // 反馈 #621：进后台的一瞬间直接熄屏时，等不到定时器 1 秒后的第一跳，
            // 设备已经休眠、解码线程停摆。进前台就立刻按当前是否在播取锁。
            player()?.let { syncWakeLock(it) }
            logStartDelta("enterForeground")
            true
        } catch (e: Exception) {
            // Android 14+ 缺 FOREGROUND_SERVICE_MEDIA_PLAYBACK 权限/清单类型、厂商策略拦截等
            Logu.e("PlaybackService.startForeground", e.message ?: "进入前台失败")
            false
        }
    }

    /**
     * 上一次真正发出去的通知内容指纹；null 表示"下一 tick 一定要发一次"。
     *
     * 只在定时器线程读写（[startUpdateTimer] 里被重置，定时器任务里被比较），故不必加锁；
     * 用 volatile 只是防止以后被挪到别的线程上出可见性问题。
     */
    @Volatile
    private var lastNoticeSnapshot: String? = null

    /**
     * 通知内容的指纹：它没变，重建出来的通知就与屏幕上那条一模一样，没有必要再送一次。
     *
     * 位置按 [NOTICE_POSITION_BUCKET_MS] 量化；时长、标题、播放/暂停状态任一变化都会改变指纹，
     * 所以暂停、切集、播完这些真正需要刷新通知的时刻不受影响。
     */
    private fun noticeSnapshot(a: PlayerActivity): String {
        val playing = if (a.serviceIsPlaying()) "1" else "0"
        val positionBucket = a.servicePositionMs() / NOTICE_POSITION_BUCKET_MS
        val duration = a.serviceDurationMs()
        val title = a.serviceTitle()?.takeIf { it.isNotBlank() } ?: ""
        return playing + "|" + positionBucket + "|" + duration + "|" + title
    }

    /**
     * 按当前状态同步「CPU 不休眠」锁（反馈 #305）。
     *
     * 进前台时立即调一次（[enterForeground]），之后定时器每秒再调：服务活着**且确实在放**
     * 才持锁，暂停就放掉。以前只在定时器第一跳（1 秒后）取锁，用户在直播画面直接按电源键
     * 熄屏时 CPU 在那一跳之前就睡了，后台播放随之中断（反馈 #621）；先按表冠回表盘再熄屏时
     * 表盘亮着一秒，定时器已经取到锁，所以那种做法没事。
     * 释放的唯一兜底是 [onDestroy]，服务怎么结束都会走到。
     */
    private fun syncWakeLock(a: PlayerActivity) {
        if (PlaybackWakeLockPolicy.shouldHold(serviceAlive = foregrounded, playing = a.serviceIsPlaying())) {
            PlaybackWakeLock.acquire(this)
        } else {
            PlaybackWakeLock.release()
        }
    }

    private fun startUpdateTimer() {
        if (timer != null) return
        // 进场时那条通知可能是兜底构造（组装抛异常时的退路），内容与真实状态未必一致，
        // 所以每次重新启动都清空指纹，让第一个 tick 无条件重发一次。
        lastNoticeSnapshot = null
        timer = Timer().apply {
            schedule(object : TimerTask() {
                override fun run() {
                    try {
                        val a = player()
                        if (a == null || a.isFinishing || a.serviceGone()) {
                            // 播放页没了，服务自己收尾（此时早已在前台，stopSelf 是安全的）
                            stopSelf()
                            cancel()
                        } else {
                            syncWakeLock(a)
                            // 活命标记（控制台反馈 #476）：在播就记时间戳，不在播就清掉。
                            // 进程被掐时来不及清，这个残留就是「上次被中断」的判据。
                            PlaybackKeepAliveGuide.markAlive(a.serviceIsPlaying())
                            // 内容没变就不重发：播放中大部分 tick 的指纹相同，每跳过一次就省一次
                            // binder 调用与一次完整通知重建（26.11.27，见 NOTICE_POSITION_BUCKET_MS）
                            val snapshot = noticeSnapshot(a)
                            if (snapshot != lastNoticeSnapshot) {
                                lastNoticeSnapshot = snapshot
                                notifyManager.notify(NOTIFICATION_ID, buildNotification())
                            }
                        }
                    } catch (e: Exception) {
                        // TimerTask 抛未捕获异常会永久终止整个 Timer，通知从此静默失效
                        Logu.e("PlaybackService.timer", e.message ?: "刷新播放通知失败")
                    }
                }
            }, REFRESH_INTERVAL_MS, REFRESH_INTERVAL_MS)
        }
    }

    private fun buildNotification(): Notification {
        val a = player()
        val playing = a?.serviceIsPlaying() == true
        val position = a?.servicePositionMs() ?: 0
        val duration = a?.serviceDurationMs() ?: 0
        val title = a?.serviceTitle()?.takeIf { it.isNotBlank() } ?: UiText.of("RE：哔哩终端正在播放")

        val toggleIntent = PendingIntent.getService(
            this, 0,
            Intent(this, PlaybackService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, PlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // 用 FLAG_ACTIVITY_REORDER_TO_FRONT 复用已有任务，尽量不新建播放页实例；
        // 回到前台后 onResume 会自行停掉本服务。
        val contentIntent = PendingIntent.getActivity(
            this, 2,
            (packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, PlayerActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentTitle(title)
            .setContentText("${formatTime(position)} / ${formatTime(duration)}")
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply { if (duration > 0) setProgress(duration, position.coerceIn(0, duration), false) }
            .clearActions()
            .addAction(
                // 动作图标走别名：API 19 的 RemoteViews 不能展开矢量图，只能回退到位图。
                if (playing) R.drawable.notification_action_pause else R.drawable.notification_action_play,
                if (playing) UiText.of("暂停") else UiText.of("播放"), toggleIntent
            )
            .addAction(0, UiText.of("关闭"), stopIntent)
            .build()
    }

    /**
     * 兜底通知：只保证"能挂上去把 5 秒义务兑现"。
     * 不含 `PendingIntent`，因为组装通知时崩的往往就是查 `launchIntent` 那一步。
     */
    private fun buildFallbackNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentTitle(UiText.of("RE：哔哩终端正在播放"))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", totalSec / 60, totalSec % 60)
    }
}
