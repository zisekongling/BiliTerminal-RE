package com.RobinNotBad.BiliClient.util

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.service.notification.StatusBarNotification

/**
 * 「伪装时静音并隐藏通知」（26.12.13，默认开，可在「设置 → 伪装与安全」关掉）。
 *
 * <h3>为什么要做</h3>
 * 伪装页只换了屏幕内容：别人走近时看不到搜索页/播放页了，但
 * **声音照旧从扬声器出来**、**通知照旧从通知栏弹出来**——这两样比屏幕更容易露馅。
 *
 * <h3>口径</h3>
 * - 静音**只把系统媒体音量（STREAM_MUSIC）置 0**，不碰铃声/闹钟，更不去动勿扰
 *   （伪装一次不许要无扰授权，那是很重的权限）。原值单独落盘，退出时还原。
 * - 隐藏通知**只撤本应用的通知**，而且**不撤前台服务通知**（下载进度、后台播放）：
 *   撤掉等于让系统以为服务不再前台，有的 ROM 会把服务顺手杀掉，见
 *   [DisguiseSilencePolicy.canHideNotification]。判断全在纯函数里，有 JVM 单测。
 *
 * <h3>三个入口</h3>
 * - [enter]：伪装页 `onCreate` 调，幂等；
 * - [exit]：伪装页 `onDestroy` 调（配置变更不算）；
 * - [resetOnProcessStart]：`BiliTerminal.onCreate` 调。进程被杀 / 崩溃时 `onDestroy` 不会跑，
 *   靠它把遗留的置零还原回去，否则用户会遇到「应用一启动就没声音」。
 *
 * <h3>与播放页「系统音量置零」的关系</h3>
 * 那边用 [com.RobinNotBad.BiliClient.player.MediaVolumeRestorer] 记原值，这里用**自己的键**：
 * 共用一份记录的话，用户在「系统音量静音」的播放页里进入伪装，伪装会把"原值"改写成 0，
 * 退出后播放页的静音就再也还原不回来了。
 */
object DisguiseSilencer {

    private const val TAG = "DisguiseSilencer"

    /** 置零前的媒体音量（内部状态，不是设置项，所以不进 [SettingsKeys]）。-1 = 没有待还原的值。 */
    const val KEY_SAVED_VOLUME = "disguise_saved_volume"

    /** 当前是否处于「伪装已静音」状态（内部状态，不是设置项）。 */
    private const val KEY_ACTIVE = "disguise_silence_active"

    /** 「没有待还原的音量」哨兵值。对外只为了单测能钉住它，业务侧别拿它当音量用。 */
    const val NO_VOLUME = -1

    /**
     * 现在是否处在伪装静音状态。
     *
     * 各处通知点用它决定「这条不许发」。从 SP 现读：伪装页 `onCreate` 里写、别处可能在任意线程读，
     * 内存变量会漏掉 apply() 之前的那一小段窗口。
     */
    @JvmStatic
    fun isActive(): Boolean = SharedPreferencesUtil.getBoolean(KEY_ACTIVE, false)

    /**
     * 进入伪装页时调。子开关关着时什么都不做（既不动音量也不动通知）。
     *
     * 整个流程吞掉异常：安静失败（比如音量服务还没就绪）最多少静音一次，
     * 绝不能因为静音失败把伪装页拦在门外——那样比露馅更糟。
     */
    @JvmStatic
    fun enter(context: Context) {
        if (!DisguisePrefs.silentEnabled()) return
        if (isActive()) return
        SharedPreferencesUtil.putBooleanSync(KEY_ACTIVE, true)
        muteVolume(context.applicationContext ?: context)
        hideNotifications(context.applicationContext ?: context)
    }

    /**
     * 退出伪装页时调：还原媒体音量。
     *
     * **通知不补挂**：被撤掉的通知（媒体控件等）会在下一次内容变化时自己回来，
     * 这里不挨个重发——伪装点可能来自任何页面，硬补只会补出一堆过期通知。
     */
    @JvmStatic
    fun exit(context: Context) {
        val appContext = context.applicationContext ?: context
        val wasActive = isActive()
        // 没进过伪装（子开关关着 / onDestroy 在 enter 之前就来了）就不动音量，
        // 免得到了这里凭空"还原"成某个旧值
        if (wasActive) SharedPreferencesUtil.putBoolean(KEY_ACTIVE, false)
        val restored = restoreVolume(appContext)
        if (wasActive && restored >= 0) {
            Logu.d(TAG, "退出伪装，媒体音量已还原到 $restored")
        }
    }

    /**
     * 进程启动时调：把上一次「还在伪装」遗留的置零还原掉。
     *
     * 正常退出伪装会走 [exit]，这里只兜进程被杀 / 崩溃 / 直接 killProcess 的情况
     * （同上，`onDestroy` 根本不会跑）。
     */
    @JvmStatic
    fun resetOnProcessStart(context: Context) {
        val appContext = context.applicationContext ?: context
        val wasActive = isActive()
        val leftover = SharedPreferencesUtil.getInt(KEY_SAVED_VOLUME, NO_VOLUME)
        if (!wasActive && leftover < 0) return
        if (wasActive) SharedPreferencesUtil.putBoolean(KEY_ACTIVE, false)
        val restored = restoreVolume(appContext)
        Logu.i(
            TAG,
            "上次伪装未正常退出（active=$wasActive 记录=$leftover），媒体音量还原结果=$restored"
        )
    }

    /** 把媒体音量置 0，并记下原值。原值为 0 或取不到时不动。 */
    private fun muteVolume(context: Context) {
        try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (!DisguiseSilencePolicy.shouldMute(current)) return
            // 先落盘再置零：置零成功后进程被杀，下次启动才知道该还原到多少
            SharedPreferencesUtil.putIntSync(KEY_SAVED_VOLUME, current)
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            Logu.d(TAG, "进入伪装，媒体音量 $current -> 0（上限 $max）")
        } catch (t: Throwable) {
            Logu.e(TAG, "进入伪装时静音失败：${t.message}")
        }
    }

    /**
     * 还原媒体音量，返回还原后的值；没有待还原记录、用户已经调过音量、或还原失败时返回 -1。
     *
     * 无论成败都清掉记录：留着的话下次启动会再"还原"一遍，而那时音量早就是用户想要的值了。
     */
    private fun restoreVolume(context: Context): Int {
        val saved = SharedPreferencesUtil.getInt(KEY_SAVED_VOLUME, NO_VOLUME)
        if (saved < 0) return NO_VOLUME
        return try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            var restored = NO_VOLUME
            if (manager != null) {
                val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (DisguiseSilencePolicy.shouldRestore(current, saved)) {
                    val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val target = saved.coerceIn(0, max)
                    manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    restored = target
                }
            }
            SharedPreferencesUtil.putIntSync(KEY_SAVED_VOLUME, NO_VOLUME)
            restored
        } catch (t: Throwable) {
            Logu.e(TAG, "还原媒体音量失败：${t.message}")
            NO_VOLUME
        }
    }

    /**
     * 撤掉当前挂着的本应用通知（前台服务通知除外）。
     *
     * `activeNotifications` 只返回**本应用自己的**通知，不需要任何权限，也看不到别人的——
     * 这正是"只隐藏本应用通知"的实现基础。API 22 及以下没有这个 API，只能整体撤销；
     * 少数 ROM 上它也可能抛 SecurityException，那就退回整体撤销。
     */
    private fun hideNotifications(context: Context) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                manager.cancelAll()
                return
            }
            val shown: Array<StatusBarNotification>? = try {
                manager.activeNotifications
            } catch (t: Throwable) {
                Logu.e(TAG, "读取通知列表失败，改为整体撤销：${t.message}")
                null
            }
            if (shown == null) {
                manager.cancelAll()
                return
            }
            var hidden = 0
            for (entry in shown) {
                if (!DisguiseSilencePolicy.canHideNotification(entry.notification.flags)) continue
                try {
                    manager.cancel(entry.tag, entry.id)
                    hidden++
                } catch (t: Throwable) {
                    // 单条撤不掉不影响其它通知，记一行就够
                    Logu.e(TAG, "撤销通知 ${entry.id} 失败：${t.message}")
                }
            }
            Logu.d(TAG, "进入伪装，已撤销 $hidden 条本应用通知")
        } catch (t: Throwable) {
            Logu.e(TAG, "隐藏通知失败：${t.message}")
        }
    }
}
