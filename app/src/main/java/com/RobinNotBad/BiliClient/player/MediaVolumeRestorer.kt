package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.media.AudioManager
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「静音播放方式 = 系统音量置零」时的整机媒体音量还原。
 *
 * 静音播放把 STREAM_MUSIC 归零，**必须**在用户离开时还原，否则用户会以为「手机 / 手表突然没声音了」。
 * 还原点有三条，前两条靠播放页自己，第三条是这里存在的理由：
 * 1. 播放页 onDestroy（正常退出 / 返回列表）；
 * 2. 播放页里用户主动调了系统音量（changeVolume）——此时用户已经接管音量，放弃还原；
 * 3. 进程被杀 / 崩溃 / 「退出软件」直接 killProcess，onDestroy 根本不会跑。
 *
 * 所以把原值同步落盘（SharedPreferencesUtil.putIntSync，不能排在 killProcess 之后异步写），
 * 进程每次启动在 BiliTerminal.onCreate 里先试着还原一次（restoreIfPending）。
 *
 * 与参考实现的差别：还原**成功**之后才清记录。那边是先清后设，setStreamVolume 抛异常时
 * 记录已经没了，用户下次启动也不会再被还原，音量一直停在 0。
 */
object MediaVolumeRestorer {

    /** 仅清理旧版升级时遗留的媒体音量，不覆盖用户已经主动调整的音量。 */
    fun restoreLegacyDisguiseVolume(context: Context) {
        val key = "disguise_saved_volume"
        try {
            val saved = SharedPreferencesUtil.getInt(key, NO_PENDING)
            if (saved >= 0) {
                val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                if (manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 && saved > 0) {
                    val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    manager.setStreamVolume(AudioManager.STREAM_MUSIC, saved.coerceIn(0, max), 0)
                }
                SharedPreferencesUtil.putIntSync(key, NO_PENDING)
            }
        } catch (t: Throwable) {
            Logu.e("音量迁移", "恢复旧版媒体音量失败：" + t.message)
        }
    }

    /** 待还原的系统媒体音量；-1 表示没有待还原的值。 */
    const val KEY_PENDING_VOLUME = "player_mute_pending_volume"

    private const val NO_PENDING = -1

    /** 记下「置零前是多少」，供后续还原。volume 小于 0 视为无效（调用方已知置零失败）。 */
    fun remember(volume: Int) {
        if (volume < 0) return
        SharedPreferencesUtil.putIntSync(KEY_PENDING_VOLUME, volume)
    }

    /** 放弃还原（用户自己接管了音量，或已经还原过）。 */
    fun clear() {
        SharedPreferencesUtil.putIntSync(KEY_PENDING_VOLUME, NO_PENDING)
    }

    /** 当前待还原的值，-1 表示没有。读不到（偏好未初始化）同样按「没有」处理。 */
    fun pending(): Int = try {
        SharedPreferencesUtil.getInt(KEY_PENDING_VOLUME, NO_PENDING)
    } catch (t: Throwable) {
        NO_PENDING
    }

    /**
     * 有遗留的「静音置零」就还原，返回还原后的音量；没有待还原值或还原失败返回 -1。
     *
     * 取 AudioManager 失败（极端时刻服务未就绪）时不清记录：下次启动还能再试一次。
     */
    fun restoreIfPending(context: Context?): Int {
        val pendingVolume = pending()
        if (pendingVolume < 0) return NO_PENDING
        val manager = try {
            context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        } catch (t: Throwable) {
            null
        } ?: return NO_PENDING
        return try {
            val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = pendingVolume.coerceIn(0, max)
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            // 还原成功才清记录：清早了、下面抛异常，用户就再也回不到原来的音量
            clear()
            target
        } catch (t: Throwable) {
            Logu.e("静音播放", "还原系统媒体音量失败：" + t.message)
            NO_PENDING
        }
    }
}
