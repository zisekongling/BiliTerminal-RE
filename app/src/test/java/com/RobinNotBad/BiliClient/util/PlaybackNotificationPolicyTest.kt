package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.util.PlaybackNotificationPolicy.BackgroundAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 钉住反馈 #241「后台播放通知条」开关的决策规则。
 *
 * 这里只钉纯函数，不证明通知真的挂出来/收回去——那要到真机上看（见 l2-pending）。
 */
class PlaybackNotificationPolicyTest {
    @Test fun serviceRejectionDoesNotRetryOrKeepPlaying() {
        for (failure in listOf(IllegalStateException(), SecurityException())) {
            var attempts = 0
            var rejected: Exception? = null
            assertFalse(PlaybackNotificationPolicy.tryStartService({
                attempts++
                throw failure
            }) { rejected = it })
            assertEquals(1, attempts)
            assertEquals(failure, rejected)
        }
    }

    @Test fun noComponentMeansNoKeepAlive() {
        assertFalse(PlaybackNotificationPolicy.tryStartService({ false }) { throw it })
    }

    @Test fun repeatedHomeAcceptedOncePerRequest() {
        var starts = 0
        repeat(20) {
            assertTrue(PlaybackNotificationPolicy.tryStartService({ starts++; true }) { throw it })
        }
        assertEquals(20, starts)
    }


    @Test
    fun `后台播放开关关着时一律暂停`() {
        // 通知开着也不改变结论：后台播放本来就是关的
        assertEquals(
            BackgroundAction.PAUSE,
            PlaybackNotificationPolicy.decideOnPause(
                backgroundPlaybackEnabled = false,
                notificationEnabled = true,
                canKeepAlive = true
            )
        )
        assertEquals(
            BackgroundAction.PAUSE,
            PlaybackNotificationPolicy.decideOnPause(
                backgroundPlaybackEnabled = false,
                notificationEnabled = false,
                canKeepAlive = false
            )
        )
    }

    @Test
    fun `通知开关关着时连保活一起关`() {
        // 用户选的口径：关掉通知就把后台保活一起关，退后台即暂停；
        // 即使正在播、完全具备保活条件，也不起前台服务。
        assertEquals(
            BackgroundAction.PAUSE,
            PlaybackNotificationPolicy.decideOnPause(
                backgroundPlaybackEnabled = true,
                notificationEnabled = false,
                canKeepAlive = true
            )
        )
    }

    @Test
    fun `两个开关都开着且正在播放时起前台服务保活`() {
        assertEquals(
            BackgroundAction.KEEP_ALIVE,
            PlaybackNotificationPolicy.decideOnPause(
                backgroundPlaybackEnabled = true,
                notificationEnabled = true,
                canKeepAlive = true
            )
        )
    }

    @Test
    fun `两个开关都开着但没在播时不多做一次暂停`() {
        // 旧行为：暂停态退后台不动（起了服务也会被 onResume 立刻停掉，白起白停还闪通知）
        assertEquals(
            BackgroundAction.KEEP,
            PlaybackNotificationPolicy.decideOnPause(
                backgroundPlaybackEnabled = true,
                notificationEnabled = true,
                canKeepAlive = false
            )
        )
    }

    @Test
    fun `默认开启以保持老行为`() {
        assertTrue(PlaybackNotificationPolicy.DEFAULT_ENABLED)
        assertEquals(SettingsKeys.PLAYBACK_NOTIFICATION, PlaybackNotificationPolicy.KEY)
        assertEquals("playback_notification", PlaybackNotificationPolicy.KEY)
    }

    @Test
    fun `媒体控件通知跟随开关`() {
        assertFalse(PlaybackNotificationPolicy.shouldPostMediaControl(notificationEnabled = false))
        assertTrue(PlaybackNotificationPolicy.shouldPostMediaControl(notificationEnabled = true))
    }
}
