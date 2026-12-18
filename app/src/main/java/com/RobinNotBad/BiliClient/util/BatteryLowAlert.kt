package com.RobinNotBad.BiliClient.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity

/**
 * 低电量提醒的**纯逻辑**（26.12.08，语义对齐 cyq114514/Re-BiliTerminal 的 util/BatteryLowAlert.java，
 * 只移植语义、不搬代码）。
 *
 * 抽成纯函数是因为这里每一处错判都不报错、只表现为「该提醒不提醒」或「电量抖一下就刷一条通知」，
 * 只能靠 JVM 单测锁住口径（见 `util/BatteryLowAlertTest`）。开关不在这里判——开关是运行期现读的，
 * 判在 [BatteryLowAlert.handle]，纯函数只管「电量 / 充电 / 阈值 / 是否已提醒」四件事。
 */
internal object BatteryLowPolicy {

    /** 默认阈值（百分数本身，不是 0~1 的小数）。与 [SettingsKeys.BATTERY_LOW_THRESHOLD] 的 "20" 同源。 */
    const val DEFAULT_THRESHOLD = 20

    /** 合法阈值区间：只认 5~100 的整数，其它一律回落 [DEFAULT_THRESHOLD]。 */
    const val MIN_THRESHOLD = 5
    const val MAX_THRESHOLD = 100

    /**
     * 滞回回差：提醒过一次后，电量要回到「阈值 + 5%」**以上**（严格大于）才允许再次提醒。
     *
     * 没有这道回差时，电量在 19%/20% 之间抖两下就会连发两条通知；手表上这种刷屏尤其烦人。
     */
    const val HYSTERESIS = 5

    /**
     * 解析阈值存档：[SettingsKeys.BATTERY_LOW_THRESHOLD] 里按**字符串**存百分数本身（"5"/"10"/"15"/"20"/"30"）。
     *
     * null / 空串 / 非数字 / 越界（<5 或 >100）一律回落 [DEFAULT_THRESHOLD]：
     * 阈值读错只会让提醒来得早晚不同，不值得为此崩在启动路径上，但**绝不能**把非法值当 0
     * （阈值 0 等于永不提醒）。
     */
    fun parseThreshold(raw: String?): Int {
        val value = raw?.toIntOrNull() ?: return DEFAULT_THRESHOLD
        return if (value in MIN_THRESHOLD..MAX_THRESHOLD) value else DEFAULT_THRESHOLD
    }

    /**
     * 把电量广播里的两个 extra 换成百分比。
     *
     * **坑就在这里**：[BatteryManager.EXTRA_LEVEL] 是当前电量、[BatteryManager.EXTRA_SCALE] 是满值
     * （常见都是 100，但规范上不保证），所以百分比 = level * 100 / scale；
     * 不是「level / scale 再乘 100」拍脑袋拼，也不是把 level 直接当百分比。
     *
     * @return 0~100；取不到（level < 0 或 scale <= 0）返回 -1，调用方必须跳过而不是当成 0%
     */
    fun percentOf(level: Int, scale: Int): Int {
        if (level < 0 || scale <= 0) return -1
        // 四舍五入（+ scale/2）而不是截断：scale 不是 100 时才不会总是少 1 个百分点
        val percent = (level * 100 + scale / 2) / scale
        return percent.coerceIn(0, 100)
    }

    /** 外观降级与通知阈值分离；未知电量和接电状态都不降级。 */
    fun reduceThemeEffects(level: Int, externallyPowered: Boolean): Boolean =
        level in 0..15 && !externallyPowered

    /**
     * 该不该提醒：开关单独判，这里只管状态。
     *
     * - `alerted` 为 true = 这一段低电量已经提醒过了，等 [shouldReset] 清掉之前不再重复；
     * - 充电中不提醒（插着电的 15% 不是「该充电了」）；
     * - `level <= threshold`：到点即提醒（设置页文案写的是「掉到这个值以下」，差 1% 对用户无感），
     *   这样正好与回差判据 `level > threshold + HYSTERESIS` 把死区从两侧夹住，不会漏也不会重复。
     */
    fun shouldAlert(level: Int, charging: Boolean, threshold: Int, alerted: Boolean): Boolean =
        !alerted && !charging && level <= threshold

    /**
     * 该不该解除「已提醒」标记：电量回到「阈值 + 5%」以上，或者插上了电。
     *
     * 严格大于：恰好等于阈值 + 5% 时仍算「没离开低电量区」，否则 25% 插拔一下就开始新一轮刷屏。
     */
    fun shouldReset(level: Int, charging: Boolean, threshold: Int): Boolean =
        charging || level > threshold + HYSTERESIS
}

/**
 * 低电量提醒（26.12.08，语义对齐 cyq114514/Re-BiliTerminal 的 util/BatteryLowAlert.java）。
 *
 * 电量掉到用户设的阈值时发一条通知，点开进主界面（[MenuActivity]）。三条硬约束：
 *
 * - **只注册 [Intent.ACTION_BATTERY_CHANGED] 粘性广播**：系统在电量变化时主动发它，注册一次就一直收；
 *   不写清单、不用 AlarmManager / WorkManager 轮询、不新增权限。注册瞬间系统会回填当前电量（粘性），
 *   所以「装上时电量已经低于阈值」也能当场提醒一次，不用等下一次变化。
 * - **开关与阈值都现读**：设置页改完即生效，不需要重启应用。
 * - **滞回**：提醒过一次就把标记落进 SP，只有电量回到「阈值 + 5%」以上或开始充电才清掉
 *   （判据是 [BatteryLowPolicy.shouldReset]），否则电量在阈值上下抖动会一串通知刷屏。
 *
 * 安装点在 `BiliTerminal.onCreate` 的主进程初始化段里，[install] 幂等，重复调用无副作用。
 */
object BatteryLowAlert {

    /** 复用现有系统粘性广播，只向界面公开降级布尔量，不再注册或轮询电量。 */
    @Volatile var lowForThemeEffects: Boolean = false
        private set

    private const val TAG = "BatteryLowAlert"

    /** 通知渠道 id（Android 8.0+ 必须先把渠道建出来；重复建同名渠道是幂等的）。 */
    const val CHANNEL_ID = "battery_low_channel"

    /**
     * 通知 id（**1030 / 1031 都已被占**，见下）。
     *
     * 1027 = `DownloadService`、1028 = `PlaybackService`、1029 = 新私信、1030 = 追番更新
     * （`util/MsgNotifier.kt`）、1031 = 播放器媒体控件（`PlayerActivity.NOTIFY_ID_MEDIA_CONTROL`）。
     * 同 id 的通知会互相顶掉：低电量若用 1030 会顶掉追番提醒、用 1031 会顶掉播放器的媒体控件，
     * 所以取下一个空号 1032。
     */
    private const val NOTIFICATION_ID = 1032

    /**
     * 「这一段低电量已经提醒过」的标记（**内部状态，不是设置项**，所以不进 [SettingsKeys]）。
     *
     * 落 SP 而不是内存变量：手表上应用常驻，但进程被系统杀掉再起来时，若只记在内存里就会把同一次
     * 低电量重报一遍；反过来，用户清掉通知也不该让它在下一个电量广播时又冒出来——滞回靠的是这个标记。
     */
    private const val KEY_ALERTED = "battery_low_alerted"

    /** 只允许装一次（BroadcastReceiver 装两份会收到两次广播、发两条通知）。 */
    @Volatile
    private var installed = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val raw = intent ?: return
            // 广播回调跑在主线程，任何意外都不能拖垮应用：这里兜住并只记日志
            try {
                handle(context.applicationContext ?: context, raw)
            } catch (e: Exception) {
                Logu.e(TAG, "处理电量广播失败：${e.message}")
            }
        }
    }

    /**
     * 装上监听。应用启动时调用一次，幂等。
     *
     * **只用 applicationContext**（调用方传 Activity 进来也不会泄漏）；这里不做任何 IO 轮询，
     * 后续全部由系统电量广播驱动。
     */
    @Synchronized
    fun install(context: Context) {
        if (installed) return
        try {
            val appContext = context.applicationContext ?: context
            // 粘性广播：返回值就是当前电量的那次广播，注册成功时系统立刻回填
            val sticky = registerBatteryReceiver(appContext)
            installed = true
            // 注册瞬间系统就会回填当前电量（粘性广播）：应用启动时电量已经低于阈值也能当场提醒一次。
            // 单独兜一层，免得首帧判定失败被记成「注册失败」
            try {
                sticky?.let { handle(appContext, it) }
            } catch (e: Exception) {
                Logu.e(TAG, "首帧电量判定失败：${e.message}")
            }
        } catch (e: Exception) {
            // 部分手表框架对广播注册有自己的限制；注册失败只记日志，不能把启动流程带崩
            Logu.e(TAG, "注册电量广播失败：${e.message}")
        }
    }

    /**
     * 注册电量广播，返回注册瞬间的粘性 Intent（可能为 null）。
     *
     * 默认走不带 flag 的写法：Android 14（targetSdk 34）只在「注册的不全是系统广播」时才强制要求
     * RECEIVER_EXPORTED / RECEIVER_NOT_EXPORTED，而 [Intent.ACTION_BATTERY_CHANGED] 是系统保护广播，
     * 属于豁免范围，仓内 [IslandStatus] 读电量也是同一写法。万一某个 ROM 不认这个豁免，再补上
     * NOT_EXPORTED 重试一次——未导出的接收器仍然收得到系统广播，只是第三方应用发不进来了。
     */
    private fun registerBatteryReceiver(appContext: Context): Intent? {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        return try {
            appContext.registerReceiver(receiver, filter)
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) throw e
            Logu.e(TAG, "不带 flag 注册被拒绝，改用 RECEIVER_NOT_EXPORTED 重试：${e.message}")
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        }
    }

    /**
     * 一次电量变化的完整判定：开关 → 百分比 → 充电态 → 阈值 → 滞回。
     *
     * 提醒开关只决定是否检查提醒阈值和发通知；主题复用广播只得到一个降级布尔值。
     */
    private fun handle(context: Context, intent: Intent) {
        val percent = BatteryLowPolicy.percentOf(
            intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        )

        val status = intent.getIntExtra(
            BatteryManager.EXTRA_STATUS,
            BatteryManager.BATTERY_STATUS_UNKNOWN
        )
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        lowForThemeEffects = BatteryLowPolicy.reduceThemeEffects(percent, charging || plugged)

        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.BATTERY_LOW_ALERT_ENABLE, true)) {
            // 关掉开关时把已经挂着的那条也撤掉，否则「关了还在」看起来像没生效
            cancelIfShown(context)
            // 顺手清掉「已提醒」标记：否则关掉开关时若正处在已提醒状态，重新打开后要等回充才会响，
            // 用户会觉得「开了也不提醒」。只在真的为 true 时写盘，避免每次电量变化都白写一遍
            if (SharedPreferencesUtil.getBoolean(KEY_ALERTED, false)) {
                SharedPreferencesUtil.putBoolean(KEY_ALERTED, false)
            }
            return
        }

        // 未知电量不能当作 0% 触发提醒。
        if (percent < 0) return

        // 默认值传 null，由 parseThreshold 统一兜到 20——默认值只在一处写，避免两处漂移
        val threshold = BatteryLowPolicy.parseThreshold(
            SharedPreferencesUtil.getString(SettingsKeys.BATTERY_LOW_THRESHOLD, null)
        )
        val alerted = SharedPreferencesUtil.getBoolean(KEY_ALERTED, false)

        if (BatteryLowPolicy.shouldReset(percent, charging, threshold)) {
            // 只在真的变过时才写盘：插着电时每次电量变化都会走到这里，没必要反复写同一个 false
            if (alerted) SharedPreferencesUtil.putBoolean(KEY_ALERTED, false)
            return
        }

        if (!BatteryLowPolicy.shouldAlert(percent, charging, threshold, alerted)) return

        // 通知没发出去（通知权限被关、渠道异常）时不落状态：用户打开通知权限后，下一次电量变化还能补上
        if (notifyLow(context, percent)) {
            SharedPreferencesUtil.putBoolean(KEY_ALERTED, true)
            Logu.i(TAG, "电量 $percent% 已达阈值 $threshold%，已提醒")
        }
    }

    /**
     * 发低电量通知。点通知进主界面：跳转写法沿用 `util/MsgNotifier` 那套
     * （`Intent(context, 目标 Activity)` + `FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP`
     * + `PendingIntent.getActivity` 配 `FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE`）——
     * 通知可能在任何界面（甚至没界面）时被点，所以必须带 NEW_TASK；CLEAR_TOP 与
     * `MenuActivity` 的 `launchMode="singleTask"` 配起来，回到主界面而不是叠第二个。
     *
     * @return 是否真的交给了系统（没通知权限时返回 false，调用方据此决定要不要落「已提醒」）
     */
    private fun notifyLow(context: Context, percent: Int): Boolean {
        // 伪装期间不弹（26.12.13）。返回 false 的后果与"没通知权限"相同：调用方不落
        // 「已提醒」标记，退出伪装后下一次电量变化还会补一次，不会把这条提醒吞掉。
        if (DisguiseSilencer.isActive()) return false
        return try {
            val manager = NotificationManagerCompat.from(context)
            // 13+ 未授予 POST_NOTIFICATIONS、或用户在系统设置里关掉了，直接放弃
            if (!manager.areNotificationsEnabled()) return false

            ensureChannel(context)

            val intent = Intent(context, MenuActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            val pendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                // 小图标沿用仓库既有通知的 mipmap 位图：矢量图在 minSdk 19 的状态栏上画不出来
                .setSmallIcon(R.drawable.notification_small_icon)
                .setContentTitle(context.getString(R.string.battery_low_notify_title))
                .setContentText(context.getString(R.string.battery_low_notify_text, percent))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (e: Exception) {
            // 通知失败绝不能影响电量判定本身
            Logu.e(TAG, "发送低电量通知失败：${e.message}")
            false
        }
    }

    /** 撤掉已挂着的低电量通知（用户关掉开关时用），还没发过就是空操作。 */
    private fun cancelIfShown(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        } catch (e: Exception) {
            Logu.e(TAG, "撤销低电量通知失败：${e.message}")
        }
    }

    /** Android 8.0+ 必须先把通道建出来，重复创建同名通道是幂等的。 */
    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.battery_low_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        channel.description = context.getString(R.string.battery_low_channel_desc)
        channel.setShowBadge(false)
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }
}
