package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.service.download.DownloadEngineFallbackPolicy.Engine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下载引擎回退链：分片失败 → 单流重试 → 仍失败 → 旧版。
 *
 * 这条链是「下载一直失败」这个反馈的兜底手段，一旦顺序错了要么白等一轮、
 * 要么直接放弃，所以每一级都单独钉住。
 */
class DownloadEngineFallbackPolicyTest {

    @Test
    fun 回退链是分片到单流到旧版再收尾() {
        assertEquals(Engine.SINGLE, DownloadEngineFallbackPolicy.next(Engine.SEGMENT))
        assertEquals(Engine.LEGACY, DownloadEngineFallbackPolicy.next(Engine.SINGLE))
        assertNull(DownloadEngineFallbackPolicy.next(Engine.LEGACY))
    }

    @Test
    fun 从分片开始的完整链覆盖三级() {
        assertEquals(
            listOf(Engine.SEGMENT, Engine.SINGLE, Engine.LEGACY),
            DownloadEngineFallbackPolicy.chain(Engine.SEGMENT)
        )
    }

    @Test
    fun 已经降级过的进程只走剩下的档位() {
        assertEquals(
            listOf(Engine.SINGLE, Engine.LEGACY),
            DownloadEngineFallbackPolicy.chain(Engine.SINGLE)
        )
        assertEquals(listOf(Engine.LEGACY), DownloadEngineFallbackPolicy.chain(Engine.LEGACY))
    }

    @Test
    fun 分片失败只在本进程退避不落盘() {
        assertFalse(DownloadEngineFallbackPolicy.shouldPersistAfterFailure(Engine.SEGMENT))
    }

    @Test
    fun 降级后仍失败才落盘() {
        assertTrue(DownloadEngineFallbackPolicy.shouldPersistAfterFailure(Engine.SINGLE))
        assertTrue(DownloadEngineFallbackPolicy.shouldPersistAfterFailure(Engine.LEGACY))
    }

    @Test
    fun 档位名可以往返解析() {
        for (engine in Engine.values()) {
            assertEquals(
                engine,
                DownloadEngineFallbackPolicy.parse(DownloadEngineFallbackPolicy.value(engine))
            )
        }
        assertEquals(Engine.LEGACY, DownloadEngineFallbackPolicy.parse("  LEGACY "))
        assertNull(DownloadEngineFallbackPolicy.parse(null))
        assertNull(DownloadEngineFallbackPolicy.parse(""))
        assertNull(DownloadEngineFallbackPolicy.parse("二分片"))
    }

    @Test
    fun 没有记录时从分片开始() {
        assertEquals(
            Engine.SEGMENT,
            DownloadEngineFallbackPolicy.resolvePersisted(null, 0L, 1_000L)
        )
        assertEquals(
            Engine.SEGMENT,
            DownloadEngineFallbackPolicy.resolvePersisted("", 0L, 1_000L)
        )
    }

    @Test
    fun 有效期内的记录照原样恢复() {
        // 用真实量级的时间戳：小数字减一天会变成负数，那是「时间戳异常」而不是「有效期内的记录」
        val now = 1_764_000_000_000L
        assertEquals(
            Engine.LEGACY,
            DownloadEngineFallbackPolicy.resolvePersisted("legacy", now - 1_000L, now)
        )
        assertEquals(
            Engine.SINGLE,
            DownloadEngineFallbackPolicy.resolvePersisted("single", now - 86_400_000L, now)
        )
    }

    @Test
    fun 记录过期后重新从分片试探() {
        val saved = 10_000_000L
        val justBefore = saved + DownloadEngineFallbackPolicy.PERSIST_TTL_MS - 1
        val justAfter = saved + DownloadEngineFallbackPolicy.PERSIST_TTL_MS
        assertEquals(
            Engine.LEGACY,
            DownloadEngineFallbackPolicy.resolvePersisted("legacy", saved, justBefore)
        )
        assertEquals(
            Engine.SEGMENT,
            DownloadEngineFallbackPolicy.resolvePersisted("legacy", saved, justAfter)
        )
    }

    @Test
    fun 时间戳异常一律回到分片() {
        val now = 10_000_000L
        // 时间戳为 0：写了档位却没写时间，按脏记录处理
        assertEquals(
            Engine.SEGMENT,
            DownloadEngineFallbackPolicy.resolvePersisted("legacy", 0L, now)
        )
        // 时间戳在未来：用户改过系统时间，不能把记录当成刚写的
        assertEquals(
            Engine.SEGMENT,
            DownloadEngineFallbackPolicy.resolvePersisted("legacy", now + 60_000L, now)
        )
    }

    @Test
    fun 有效期是七天() {
        assertEquals(7L * 24 * 60 * 60 * 1000, DownloadEngineFallbackPolicy.PERSIST_TTL_MS)
    }
}
