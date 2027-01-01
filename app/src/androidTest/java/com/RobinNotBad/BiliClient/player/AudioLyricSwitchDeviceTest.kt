package com.RobinNotBad.BiliClient.player

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.AudioPlayerActivity
import com.RobinNotBad.BiliClient.player.audio.*
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 真实服务入口：先通过本地合成音频加载测试标记，再切到无文件也无稿件号的曲目；不访问线上音源。 */
class AudioLyricSwitchDeviceTest {
    @Test fun 取流失败的新曲目不再显示上首歌词() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        check(AudioPlayerService.instance() == null)
        val ctx = inst.targetContext
        val oldQueue = AudioMultiQueueStore.activeQueueId()
        val file = File.createTempFile("lyric-fixture-", ".m4a", ctx.cacheDir)
        val first = AudioTrack(title = "测试甲", localAudioPath = file.absolutePath)
        val missing = AudioTrack(title = "测试乙", localAudioPath = "${file.absolutePath}.missing")
        val result = AudioMultiQueueStore.createQueue("歌词隔离测试")
        check(result is AudioQueueWriteResult.Success)
        val slot = result.slot
        try {
            inst.context.assets.open("fixture_audio_start.m4a").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            AudioLyricProvider.saveManualBound(ctx, first, listOf(LyricLine(0, "测试甲标记")), "本地夹具")
            ActivityScenario.launch(AudioPlayerActivity::class.java).use {
                fun select(track: AudioTrack) {
                    inst.runOnMainSync {
                        AudioPlayerService.startQueue(ctx, listOf(track), source = slot.source,
                            openPlayerUi = false, queueId = slot.id)
                    }
                }
                select(first)
                await { AudioPlayerService.lyrics.value.lines.firstOrNull()?.text == "测试甲标记" }
                select(missing)
                await {
                    val snap = AudioPlayerService.snapshot.value
                    snap.track == missing && !snap.errorMessage.isNullOrEmpty()
                }
                val exposed = AudioPlayerService.lyrics.value
                assertEquals(missing.stableKey(), exposed.trackKey)
                assertTrue(exposed.lines.isEmpty())
            }
        } finally {
            AudioPlayerService.dispatchStop()
            await { AudioPlayerService.instance() == null }
            AudioMultiQueueStore.setActiveQueueId(oldQueue)
            AudioMultiQueueStore.deleteQueue(slot.id)
            AudioResumeStore.clearForSource(slot.source.sourceKey)
            AudioLyricProvider.clearBoundLyric(ctx, first)
            file.delete()
        }
    }

    private fun await(predicate: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 15_000L
        while (!predicate() && SystemClock.uptimeMillis() < end) SystemClock.sleep(30L)
        assertTrue("等候真实听歌服务状态超时", predicate())
    }
}
