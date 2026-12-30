package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 钉住「下载进度与完成通知」开关决策以及全仓通知设置/通知 ID 一致性：
 * - 默认开，保持既有行为；
 * - 关通知在 Android 8+ 走静默渠道继续保活，Android 8 以下退成普通后台服务；
 * - 关通知后停掉进度刷新、完成/收尾通知和通知权限引导；
 * - 所有系统通知都在「消息与通知」里有关闭入口，且下载/播放通知与对应业务设置页共用同一键；
 * - 全仓各固定通知 ID 互不撞号（修复听歌通知 1029 与新消息 1029 撞号）。
 */
class DownloadNotificationPolicyTest {

    @Test
    fun `默认开启且落盘键与设置页同源`() {
        assertTrue(DownloadNotificationPolicy.DEFAULT_ENABLED)
        assertEquals(SettingsKeys.DOWNLOAD_PROGRESS_NOTIFY_ENABLE, DownloadNotificationPolicy.KEY)
        assertEquals("download_progress_notify_enable", DownloadNotificationPolicy.KEY)
    }

    @Test
    fun `开通知用原渠道关通知改用静默渠道`() {
        assertEquals("biliterminal_download", DownloadNotificationPolicy.CHANNEL_ID)
        assertEquals(DownloadNotificationPolicy.CHANNEL_ID, DownloadNotificationPolicy.channelId(true))
        assertEquals(DownloadNotificationPolicy.SILENT_CHANNEL_ID, DownloadNotificationPolicy.channelId(false))
        assertNotEquals(DownloadNotificationPolicy.CHANNEL_ID, DownloadNotificationPolicy.SILENT_CHANNEL_ID)
    }

    @Test
    fun `Android 8 及以上关通知仍以前台服务保活`() {
        assertTrue(DownloadNotificationPolicy.shouldEnterForeground(true, 19))
        assertTrue(DownloadNotificationPolicy.shouldEnterForeground(true, 26))
        assertTrue(DownloadNotificationPolicy.shouldEnterForeground(false, 26))
        assertTrue(DownloadNotificationPolicy.shouldEnterForeground(false, 34))
    }

    @Test
    fun `Android 7 及以下关通知不进入前台服务`() {
        assertFalse(DownloadNotificationPolicy.shouldEnterForeground(false, 19))
        assertFalse(DownloadNotificationPolicy.shouldEnterForeground(false, 25))
    }

    @Test
    fun `关闭开关后不再刷进度、不发完成通知、不弹权限引导`() {
        assertTrue(DownloadNotificationPolicy.shouldPostProgress(true))
        assertTrue(DownloadNotificationPolicy.shouldPostCompletion(true))
        assertTrue(DownloadNotificationPolicy.shouldRequestPermission(true))

        assertFalse(DownloadNotificationPolicy.shouldPostProgress(false))
        assertFalse(DownloadNotificationPolicy.shouldPostCompletion(false))
        assertFalse(DownloadNotificationPolicy.shouldRequestPermission(false))
    }

    @Test
    fun `全仓固定通知 ID 互不撞号`() {
        val sources = mapOf(
            "DownloadService" to ("src/main/java/com/RobinNotBad/BiliClient/service/DownloadService.kt" to Regex("""val\s+FOREGROUND_ID\s*=\s*(\d+)""")),
            "PlaybackService" to ("src/main/java/com/RobinNotBad/BiliClient/service/PlaybackService.kt" to Regex("""const\s+val\s+NOTIFICATION_ID\s*=\s*(\d+)""")),
            "MsgNotifier.msg" to ("src/main/java/com/RobinNotBad/BiliClient/util/MsgNotifier.kt" to Regex("""const\s+val\s+NOTIFICATION_ID\s*=\s*(\d+)""")),
            "MsgNotifier.bangumi" to ("src/main/java/com/RobinNotBad/BiliClient/util/MsgNotifier.kt" to Regex("""const\s+val\s+BANGUMI_NOTIFICATION_ID\s*=\s*(\d+)""")),
            "PlayerMediaControls" to ("src/main/java/com/RobinNotBad/BiliClient/activity/player/PlayerMediaControls.kt" to Regex("""const\s+val\s+NOTIFY_ID_MEDIA_CONTROL\s*=\s*(\d+)""")),
            "BatteryLowAlert" to ("src/main/java/com/RobinNotBad/BiliClient/util/BatteryLowAlert.kt" to Regex("""const\s+val\s+NOTIFICATION_ID\s*=\s*(\d+)""")),
            "AudioPlayerService" to ("src/main/java/com/RobinNotBad/BiliClient/service/AudioPlayerService.kt" to Regex("""const\s+val\s+NOTIFICATION_ID\s*=\s*(\d+)"""))
        )
        val ids = linkedMapOf<String, Int>()
        for ((label, spec) in sources) {
            val content = File(spec.first).readText()
            val match = spec.second.find(content)
            assertTrue("未找到 $label 的通知 ID 定义", match != null)
            ids[label] = match!!.groupValues[1].toInt()
        }
        val duplicated = ids.entries.groupBy { it.value }.filterValues { it.size > 1 }
        assertTrue("发现重复的通知 ID：$duplicated", duplicated.isEmpty())
    }

    @Test
    fun `通知设置页覆盖全部通知开关且下载设置页同步关联下载通知`() {
        val groupSource = File(
            "src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt"
        ).readText()
        val notifyBody = extractMethod(groupSource, "private fun buildNotifyGroup()")
        val expectedNotifyKeys = listOf(
            "SettingsKeys.PRIVATE_MSG_NOTIFY_ENABLE",
            "SettingsKeys.BANGUMI_UPDATE_NOTIFY_ENABLE",
            "SettingsKeys.DOWNLOAD_PROGRESS_NOTIFY_ENABLE",
            "SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE",
            "SettingsKeys.PLAYBACK_NOTIFICATION",
            "SettingsKeys.AUDIO_NOTIFICATION",
            "SettingsKeys.PLAYER_ACTUAL_QUALITY_NOTIFY_ENABLE",
            "SettingsKeys.BATTERY_LOW_ALERT_ENABLE"
        )
        for (key in expectedNotifyKeys) {
            assertTrue("buildNotifyGroup 缺少通知开关：$key", notifyBody.contains(key))
        }

        val downloadBody = extractMethod(groupSource, "private fun buildDownloadGroup()")
        assertTrue(
            "buildDownloadGroup 缺少下载进度与完成通知开关",
            downloadBody.contains("SettingsKeys.DOWNLOAD_PROGRESS_NOTIFY_ENABLE")
        )
        assertTrue(
            "buildDownloadGroup 缺少下载失败提示开关",
            downloadBody.contains("SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE")
        )
    }

    private fun extractMethod(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("未找到方法 $signature", start >= 0)
        val openBrace = source.indexOf('{', start)
        assertTrue("未找到方法体左括号 $signature", openBrace >= 0)
        var depth = 0
        for (i in openBrace until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(openBrace, i + 1)
                }
            }
        }
        throw AssertionError("方法 $signature 大括号未闭合")
    }
}
