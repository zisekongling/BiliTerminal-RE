package com.RobinNotBad.BiliClient.player.audio

import org.junit.Assert.*
import org.junit.Test

class AudioLyricSessionTest {
    private val a = AudioTrack(audioSid = 42L)
    private val b = AudioTrack(aid = 42L, cid = 7L) // 与 AU 同号，但资源和歌词都不同
    private val local = AudioTrack(localAudioPath = "/fixture/cache.m4a")

    private fun result(track: AudioTrack, text: String) =
        AudioLyricResult(track.stableKey(), listOf(LyricLine(0, text)), LyricSource.OPTIONAL_BOUND)

    @Test fun 切歌先清旧词且慢速或失败取流不需要启动第二次歌词请求() {
        for (next in listOf(b, AudioTrack(audioSid = 99L))) {
            val frames = mutableListOf<AudioLyricResult>()
            val lyrics = AudioLyricSession { frames.add(it) }
            lyrics.select(a)
            val loaded = lyrics.begin(a)!!
            lyrics.complete(loaded, a, result(a, "甲"))
            assertEquals("甲", frames.last().lines.single().text)
            lyrics.select(next)
            assertEquals(next.stableKey(), frames.last().trackKey)
            assertTrue(frames.last().lines.isEmpty())
            // 再验证 A 的请求尚未返回时切歌。
            lyrics.select(a)
            val delayed = lyrics.begin(a)!!
            // 同一主线程消息先选 B，再交付已完成的 A。B 取流一直不返回或失败，没发起歌词请求。
            lyrics.select(next)
            val beforeLate = frames.toList()
            lyrics.complete(delayed, next, result(a, "迟到的甲"))
            assertEquals(beforeLate, frames)
            assertEquals(next.stableKey(), frames.last().trackKey)
            assertTrue(frames.last().lines.isEmpty())
        }
    }

    @Test fun 缓存命中先显示乙_切回同一首也不接受上次播放的请求() {
        val frames = mutableListOf<AudioLyricResult>()
        val lyrics = AudioLyricSession { frames.add(it) }
        lyrics.select(a)
        val oldA = lyrics.begin(a)!!
        lyrics.select(local)
        val cached = lyrics.begin(local)!!
        lyrics.complete(cached, local, result(local, "缓存乙"))
        lyrics.complete(oldA, local, result(a, "迟到的甲"))
        assertEquals("缓存乙", frames.last().lines.single().text)
        lyrics.select(a)
        lyrics.complete(oldA, a, result(a, "上一轮甲"))
        assertTrue(frames.last().lines.isEmpty())
        val resumed = lyrics.begin(a)!!
        lyrics.complete(resumed, a, result(a, "新一轮甲"))
        assertEquals("新一轮甲", frames.last().lines.single().text)
    }

    @Test fun 清空停止或销毁后旧实例不得污染重建服务的共享展示() {
        val frames = mutableListOf<AudioLyricResult>()
        val old = AudioLyricSession { frames.add(it) }
        old.select(a)
        val ticket = old.begin(a)!!
        old.select(null)
        val cleared = frames.toList()
        old.complete(ticket, a, result(a, "已停止"))
        old.bind(a, result(a, "已停止"))
        assertNull(old.begin(a))
        assertEquals(cleared, frames)
        assertEquals("", frames.last().trackKey)
        val fresh = AudioLyricSession { frames.add(it) }
        fresh.select(a)
        fresh.complete(fresh.begin(a)!!, a, result(a, "新会话"))
        old.complete(ticket, a, result(a, "旧会话"))
        assertEquals("新会话", frames.last().lines.single().text)
    }

    @Test fun 保留同曲补全身份的手动绑定_不接纳其他分P或过期刷新() {
        val pending = b.copy(cid = 0)
        val otherPart = b.copy(cid = 8)
        val frames = mutableListOf<AudioLyricResult>()
        val lyrics = AudioLyricSession { frames.add(it) }
        lyrics.select(pending)
        val first = lyrics.begin(pending)!!
        val second = lyrics.begin(pending)!!
        lyrics.complete(first, b, result(pending, "过期"))
        lyrics.complete(second, b, result(otherPart, "另一分P"))
        assertTrue(frames.last().lines.isEmpty())
        lyrics.bind(b, result(pending, "手动绑定"))
        lyrics.complete(second, b, result(pending, "旧自动结果"))
        lyrics.bind(b, result(otherPart, "另一分P"))
        assertEquals("手动绑定", frames.last().lines.single().text)
        val latest = lyrics.begin(b)!!
        lyrics.complete(latest, b, result(b, "新刷新"))
        assertEquals("新刷新", frames.last().lines.single().text)
    }
}
