package com.RobinNotBad.BiliClient.player.audio

import android.app.Application
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 真实存储、服务切换与销毁路径；只装入播放树，不启动播放器或请求线上音源。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class AudioMultiQueueStoreTest {
    private val store = AudioMultiQueueStore
    private lateinit var app: Application

    @Before fun setup() {
        app = RuntimeEnvironment.getApplication()
        BiliTerminal.context = app
        SharedPreferencesUtil.sharedPreferences = app.getSharedPreferences("audio-queues", 0)
        assertTrue(SharedPreferencesUtil.sharedPreferences.edit().clear().commit())
    }

    /** 只搬运原始首选项到新实例，再经生产解码器读取，不沿用服务快照或测试构造的槽位对象。 */
    private fun reload() {
        val raw = SharedPreferencesUtil.sharedPreferences.all
        val prefs = app.getSharedPreferences("audio-queues-reloaded", 0)
        val editor = prefs.edit().clear()
        for ((key, value) in raw) if (value is String) editor.putString(key, value)
        assertTrue(editor.commit())
        SharedPreferencesUtil.sharedPreferences = prefs
    }

    private fun withService(block: (AudioPlayerService) -> Unit) {
        val controller = Robolectric.buildService(AudioPlayerService::class.java).create()
        try { block(controller.get()) } finally { controller.destroy() }
    }

    private fun track(n: Int) = AudioTrack(aid = n.toLong(), title = "曲目$n")

    private fun create(name: String, tracks: List<AudioTrack> = emptyList()): AudioQueueWriteResult.Success {
        val result = store.createQueue(name, tracks)
        check(result is AudioQueueWriteResult.Success)
        return result
    }

    @Test fun deleteActiveDoesNotResurrectOnSwitchOrShutdown() {
        val fallback = store.getActiveQueue()
        val old = create("待删", listOf(track(1))).slot
        withService { svc ->
            assertTrue(svc.switchQueue(old.id, autoPlay = false))
            assertEquals(old.tracks, AudioPlayerService.currentLayerTracks())
            assertTrue(AudioPlayerService.deleteTargetQueue(old.id))
            assertEquals(fallback.id, AudioPlayerService.snapshot.value.queueId)
            assertNull(AudioPlayerService.activeTree)
            assertFalse(store.syncProgress(old.id, 0, old.mode, old.tracks))
            assertFalse(store.saveQueue(old))
        }
        reload()
        assertEquals(listOf(fallback.id), store.listQueues().map { it.id })
        assertEquals(fallback.id, SharedPreferencesUtil.getString("audio_active_queue_id_v1", ""))
        assertTrue(store.getActiveQueue().tracks.isEmpty())
    }

    @Test fun clearOnlySlotRejectsLateProgressButAllowsExplicitNewPlayback() {
        val id = store.activeQueueId()
        val old = listOf(track(1), track(2))
        assertTrue(store.syncProgress(id, 1, PlayQueueMode.SHUFFLE, old, startingQueue = true))
        withService { svc ->
            assertTrue(svc.switchQueue(id, autoPlay = false))
            assertEquals(1, AudioPlayerService.snapshot.value.currentIndex)
            assertTrue(AudioPlayerService.deleteTargetQueue(id))
            assertNull(AudioPlayerService.activeTree)
            assertEquals(0, AudioPlayerService.snapshot.value.layerSize)
            assertFalse(store.syncProgress(id, 1, PlayQueueMode.SHUFFLE, old))
        }
        reload()
        val empty = store.listQueues().single()
        assertEquals(id, empty.id)
        assertTrue(empty.tracks.isEmpty())
        assertEquals(0, empty.currentIndex)
        assertTrue(store.syncProgress(id, 0, empty.mode, listOf(track(3)), startingQueue = true))
        assertEquals(listOf(track(3)), store.getActiveQueue().tracks)
    }

    @Test fun deleteInactiveKeepsActiveTreeAndProgress() {
        val inactive = store.activeQueueId()
        val active = create("保留", listOf(track(1), track(2))).slot
        assertTrue(store.syncProgress(active.id, 1, PlayQueueMode.SHUFFLE))
        withService { svc ->
            assertTrue(svc.switchQueue(active.id, autoPlay = false))
            val tree = checkNotNull(AudioPlayerService.activeTree)
            assertTrue(AudioPlayerService.deleteTargetQueue(inactive))
            assertSame(tree, AudioPlayerService.activeTree)
            assertEquals(1, AudioPlayerService.snapshot.value.queueCount)
            assertEquals(active.id, store.activeQueueId())
        }
        reload()
        val only = store.listQueues().single()
        assertEquals(active.id, only.id)
        assertEquals(active.tracks, only.tracks)
        assertEquals(1, only.currentIndex)
        assertEquals(PlayQueueMode.SHUFFLE, only.mode)
    }

    @Test fun missingIdNeverModifiesOnlyQueue() {
        val id = store.activeQueueId()
        assertTrue(store.syncProgress(id, 0, PlayQueueMode.SEQUENTIAL, listOf(track(1)), startingQueue = true))
        val before = store.getActiveQueue()
        assertFalse(AudioPlayerService.deleteTargetQueue("missing"))
        assertFalse(store.setActiveQueueId("missing"))
        assertFalse(store.syncProgress("missing", 0, before.mode, listOf(track(2))))
        assertSame(AudioQueueWriteResult.MissingQueue, AudioPlayerService.enqueueTracksToQueue("missing", listOf(track(2))))
        reload()
        assertEquals(before, store.listQueues().single())
    }

    @Test fun thirteenthQueueCannotEvictEvenTheOldestCustomQueue() {
        val first = create("最早", listOf(track(1))).slot
        assertTrue(store.setActiveQueueId(first.id))
        repeat(10) { create("队列$it") }
        val before = store.listQueues()
        assertEquals(12, before.size)
        assertSame(AudioQueueWriteResult.QueueLimit, store.createQueue("额外", listOf(track(2))))
        reload()
        assertEquals(before, store.listQueues())
        assertEquals(first.id, store.activeQueueId())
        assertTrue(store.renameQueue(first.id, "仍能更新"))
        assertTrue(store.deleteQueue(before.last().id))
        create("腾出名额")
        assertEquals(12, store.listQueues().size)
    }

    @Test fun appendAt399OnlyPersistsAndPlaysOneOfTwo() {
        val first399 = (1..399).map(::track)
        val slot = create("接近满额", first399).slot
        val expected = first399 + track(400)
        withService { svc ->
            assertTrue(svc.switchQueue(slot.id, autoPlay = false))
            val result = AudioPlayerService.enqueueTracksToQueue(slot.id, listOf(track(400), track(401)))
            check(result is AudioQueueWriteResult.Success)
            assertEquals(AudioTrackAdmission(listOf(track(400)), 0, 1), result.admission)
            assertEquals(expected, result.slot.tracks)
            assertEquals(expected, AudioPlayerService.activeTree?.rootTracksSnapshot())
            assertEquals(400, AudioPlayerService.snapshot.value.layerSize)
            assertEquals(expected, store.getActiveQueue().tracks)
            val full = AudioPlayerService.enqueueTracksToQueue(slot.id, listOf(track(1), track(401), track(401)))
            check(full is AudioQueueWriteResult.Success)
            assertEquals(AudioTrackAdmission(emptyList(), 2, 1), full.admission)
            assertEquals(expected, AudioPlayerService.activeTree?.rootTracksSnapshot())
        }
        reload()
        assertEquals(expected, store.getActiveQueue().tracks)
    }

    @Test fun createAndAppendDeduplicateBeforeSpendingCapacity() {
        val first400 = (1..400).map(::track)
        val input = listOf(track(1)) + first400 + track(401)
        val created = create("初始曲目", input)
        assertEquals(AudioTrackAdmission(first400, 1, 1), created.admission)
        val appended = store.appendTracks(store.activeQueueId(), input)
        check(appended is AudioQueueWriteResult.Success)
        assertEquals(created.admission, appended.admission)
        reload()
        assertEquals(listOf(first400, first400), store.listQueues().map { it.tracks })
    }

    @Test fun clearingSameIdCancelsPendingStartBeforeServiceReceivesIt() {
        val slot = store.getActiveQueue()
        AudioPlayerService.startQueue(app, listOf(track(1)), source = slot.source, openPlayerUi = false)
        val intent = checkNotNull(shadowOf(app).nextStartedService)
        assertSame(AudioQueueWriteResult.Failed, AudioPlayerService.enqueueTracksToQueue(slot.id, listOf(track(2))))
        assertTrue(AudioPlayerService.deleteTargetQueue(slot.id))
        withService { svc ->
            svc.onStartCommand(intent, 0, 1)
            assertNull(AudioPlayerService.activeTree)
        }
        reload()
        assertTrue(store.getActiveQueue().tracks.isEmpty())
    }
}
