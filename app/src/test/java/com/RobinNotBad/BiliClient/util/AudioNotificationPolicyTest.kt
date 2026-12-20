package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 钉住反馈 #655「听歌模式通知条」开关的决策规则：
 * - 默认开，保持老行为；
 * - 关通知在 Android 8+ 走静默渠道继续保活，Android 8 以下退成普通后台服务；
 * - 通知的刷新键不含播放进度，播放中不会隔 10 秒重复 notify。
 *
 * 这里只钉纯函数，不证明通知真的被系统隐藏/真的不响——那要到真机上看（L2 交接单）。
 */
class AudioNotificationPolicyTest {

    @Test
    fun `默认开启且落盘键与设置页同源`() {
        assertTrue(AudioNotificationPolicy.DEFAULT_ENABLED)
        assertEquals(SettingsKeys.AUDIO_NOTIFICATION, AudioNotificationPolicy.KEY)
        assertEquals("audio_notification", AudioNotificationPolicy.KEY)
    }

    @Test
    fun `开通知用原渠道关通知改用静默渠道`() {
        assertEquals("audio_playback_channel", AudioNotificationPolicy.CHANNEL_ID)
        assertEquals(AudioNotificationPolicy.CHANNEL_ID, AudioNotificationPolicy.channelId(true))
        assertEquals(AudioNotificationPolicy.SILENT_CHANNEL_ID, AudioNotificationPolicy.channelId(false))
        assertNotEquals(AudioNotificationPolicy.CHANNEL_ID, AudioNotificationPolicy.SILENT_CHANNEL_ID)
    }

    @Test
    fun `Android 8 及以上关通知仍以前台服务保活`() {
        assertTrue(AudioNotificationPolicy.shouldEnterForeground(true, 23))
        assertTrue(AudioNotificationPolicy.shouldEnterForeground(true, 26))
        assertTrue(AudioNotificationPolicy.shouldEnterForeground(false, 26))
        assertTrue(AudioNotificationPolicy.shouldEnterForeground(false, 33))
    }

    @Test
    fun `Android 7 及以下关通知不进入前台服务`() {
        assertFalse(AudioNotificationPolicy.shouldEnterForeground(false, 23))
        assertFalse(AudioNotificationPolicy.shouldEnterForeground(false, 25))
    }

    @Test
    fun `通知刷新键随曲目与播放态变化`() {
        val base = AudioNotificationPolicy.notificationKey("BV1xx|1", true, false, 0, 10, "收藏夹")
        assertNotEquals(
            base,
            AudioNotificationPolicy.notificationKey("BV1yy|2", true, false, 0, 10, "收藏夹")
        )
        assertNotEquals(
            base,
            AudioNotificationPolicy.notificationKey("BV1xx|1", false, false, 0, 10, "收藏夹")
        )
        assertNotEquals(
            base,
            AudioNotificationPolicy.notificationKey("BV1xx|1", true, true, 0, 10, "收藏夹")
        )
        assertNotEquals(
            base,
            AudioNotificationPolicy.notificationKey("BV1xx|1", true, false, 1, 10, "收藏夹")
        )
        assertNotEquals(
            base,
            AudioNotificationPolicy.notificationKey("BV1xx|1", true, false, 0, 9, "收藏夹")
        )
        assertNotEquals(
            base,
            AudioNotificationPolicy.notificationKey("BV1xx|1", true, false, 0, 10, "另一个收藏夹")
        )
    }

    @Test
    fun `同一首同一状态播放很久也不会重复notify`() {
        val first = AudioNotificationPolicy.notificationKey("BV1xx|1", true, false, 3, 20, "收藏夹")
        // onTick 每 400ms 都会拿最新的 snapshot 重算 key；位置/进度不在 key 里，所以整首播完都相同
        var posted = first
        var notifyCount = 0
        repeat(1500) { // 10 分钟
            val key = AudioNotificationPolicy.notificationKey("BV1xx|1", true, false, 3, 20, "收藏夹")
            if (AudioNotificationPolicy.shouldNotify(false, key, posted)) {
                posted = key
                notifyCount++
            }
        }
        assertEquals(0, notifyCount)
        // force 的调用（暂停/切歌）仍然会刷新
        assertTrue(AudioNotificationPolicy.shouldNotify(true, first, first))
        // 状态变了（比如暂停）才会再 notify 一次
        val paused = AudioNotificationPolicy.notificationKey("BV1xx|1", false, false, 3, 20, "收藏夹")
        assertTrue(AudioNotificationPolicy.shouldNotify(false, paused, posted))
    }

    @Test
    fun `空曲目键不出错`() {
        val key = AudioNotificationPolicy.notificationKey(null, false, false, 0, 0, "")
        assertEquals("|false|false|0/0|", key)
    }
}
