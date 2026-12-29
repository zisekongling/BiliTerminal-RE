package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.FeedCacheDecision
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FeedDiskCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleCard(index: Int): VideoCard {
        return VideoCard().apply {
            title = "测试视频 #$index"
            upName = "UP主$index"
            view = "${index}万"
            cover = "https://i0.hdslb.com/bfs/archive/$index.jpg"
            type = "video"
            aid = 1000L + index
            bvid = "BV1test$index"
            cid = 2000L + index
            viewAt = 1700000000L + index
            epid = 3000L + index
            progress = 10 + index
            duration = 600L + index
            favType = 21
            trackId = "track_$index"
            upMid = 9000L + index
            created = 1690000000L + index
            watchedCount = index
        }
    }

    @Test
    fun videoCard_roundTripPreservesAllFields() {
        val original = sampleCard(7)
        val json = FeedDiskCache.videoCardToJson(original)
        val restored = FeedDiskCache.videoCardFromJson(json)

        assertEquals(original.title, restored.title)
        assertEquals(original.upName, restored.upName)
        assertEquals(original.view, restored.view)
        assertEquals(original.cover, restored.cover)
        assertEquals(original.type, restored.type)
        assertEquals(original.aid, restored.aid)
        assertEquals(original.bvid, restored.bvid)
        assertEquals(original.cid, restored.cid)
        assertEquals(original.viewAt, restored.viewAt)
        assertEquals(original.epid, restored.epid)
        assertEquals(original.progress, restored.progress)
        assertEquals(original.duration, restored.duration)
        assertEquals(original.favType, restored.favType)
        assertEquals(original.trackId, restored.trackId)
        assertEquals(original.upMid, restored.upMid)
        assertEquals(original.created, restored.created)
        assertEquals(original.watchedCount, restored.watchedCount)
    }

    @Test
    fun videoCard_roundTripPreservesNullAndEmptyStrings() {
        val original = VideoCard().apply {
            title = null
            upName = ""
            view = null
            cover = ""
            type = null
            aid = 42L
            bvid = null
            trackId = null
        }
        val restored = FeedDiskCache.videoCardFromJson(FeedDiskCache.videoCardToJson(original))

        assertNull(restored.title)
        assertEquals("", restored.upName)
        assertNull(restored.view)
        assertEquals("", restored.cover)
        assertNull(restored.type)
        assertEquals(42L, restored.aid)
        assertNull(restored.bvid)
        assertNull(restored.trackId)
    }

    @Test
    fun videoCard_missingFieldsFallbackToDefaults() {
        val restored = FeedDiskCache.videoCardFromJson(JSONObject().put("aid", 9L))
        assertEquals(9L, restored.aid)
        assertEquals("video", restored.type)
        assertEquals(2, restored.favType)
        assertEquals("", restored.trackId)
        assertEquals(0L, restored.duration)
        assertEquals(0, restored.progress)
    }

    @Test
    fun resolveAccountScope_isolatesGuestLoggedInAndMissingMid() {
        assertEquals("guest", FeedDiskCache.resolveAccountScope(null, 0L))
        assertEquals("guest", FeedDiskCache.resolveAccountScope("", 123L))
        assertEquals("guest", FeedDiskCache.resolveAccountScope("buvid3=abc; SESSDATA=", 123L))
        assertEquals("guest", FeedDiskCache.resolveAccountScope("x_SESSDATA=fake", 123L))
        assertEquals("mid_12345", FeedDiskCache.resolveAccountScope("buvid3=a; SESSDATA=tok123; bili_jct=j", 12345L))
        assertNull(FeedDiskCache.resolveAccountScope("SESSDATA=tok123", 0L))
        assertNull(FeedDiskCache.resolveAccountScope("SESSDATA=tok123", -5L))
    }

    @Test
    fun accountScopeIsolation_andRejectInvalidScopeOrKey() {
        val dir = tempFolder.newFolder("feed_cache")
        val now = 1_700_000_000_000L
        val cache = FeedDiskCache(dir, clock = { now })

        assertTrue(cache.write("popular", "guest", listOf(sampleCard(1))))
        assertTrue(cache.write("popular", "mid_1", listOf(sampleCard(2))))
        assertTrue(cache.write("popular", "mid_2", listOf(sampleCard(3))))

        // 有 SESSDATA 但 mid <= 0（null）或非法作用域/键一律不读写
        assertFalse(cache.write("popular", null, listOf(sampleCard(4))))
        assertFalse(cache.write("popular", "mid_0", listOf(sampleCard(4))))
        assertFalse(cache.write("popular", "mid_-1", listOf(sampleCard(4))))
        assertFalse(cache.write("popular", "../escape", listOf(sampleCard(4))))
        assertFalse(cache.write("../escape", "guest", listOf(sampleCard(4))))

        assertEquals(1001L, cache.read("popular", "guest", NetworkQuality.GOOD)?.items?.first()?.aid)
        assertEquals(1002L, cache.read("popular", "mid_1", NetworkQuality.GOOD)?.items?.first()?.aid)
        assertEquals(1003L, cache.read("popular", "mid_2", NetworkQuality.GOOD)?.items?.first()?.aid)
        assertNull(cache.read("popular", null, NetworkQuality.OFFLINE))
        assertNull(cache.read("popular", "mid_0", NetworkQuality.OFFLINE))
        assertNull(cache.read("../escape", "guest", NetworkQuality.OFFLINE))

        // 文件名仅包含安全十六进制字符和 .json 后缀
        val fileName = FeedDiskCache.safeFileName("popular", "mid_1")
        assertTrue(fileName.matches(Regex("^[0-9a-f]{64}\\.json$")))
    }

    @Test
    fun cacheDecision_freshStaleRevalidateAndFetchOnly() {
        val dir = tempFolder.newFolder("feed_cache")
        var now = 1_700_000_000_000L
        val cache = FeedDiskCache(
            baseDir = dir,
            clock = { now },
            ttlMs = 2 * 60_000L,
            maxStaleMs = 6 * 60 * 60_000L
        )

        assertTrue(cache.write("popular", "guest", listOf(sampleCard(10))))
        val file = File(dir, FeedDiskCache.safeFileName("popular", "guest"))
        assertTrue(file.isFile)

        // 新鲜期内：GOOD / SLOW / OFFLINE 均为 FRESH
        now += 60_000L
        assertEquals(FeedCacheDecision.FRESH, cache.read("popular", "guest", NetworkQuality.GOOD)?.decision)
        assertEquals(FeedCacheDecision.FRESH, cache.read("popular", "guest", NetworkQuality.SLOW)?.decision)
        assertEquals(FeedCacheDecision.FRESH, cache.read("popular", "guest", NetworkQuality.OFFLINE)?.decision)

        // 过期但仍在兜底期内：GOOD 返回 null 但保留文件，SLOW / OFFLINE 返回 STALE_REVALIDATE
        now += 5 * 60_000L
        assertNull(cache.read("popular", "guest", NetworkQuality.GOOD))
        assertTrue("GOOD 下过期未超 maxStaleMs 时应保留缓存文件供弱网兜底", file.isFile)
        assertEquals(
            FeedCacheDecision.STALE_REVALIDATE,
            cache.read("popular", "guest", NetworkQuality.SLOW)?.decision
        )
        assertEquals(
            FeedCacheDecision.STALE_REVALIDATE,
            cache.read("popular", "guest", NetworkQuality.OFFLINE)?.decision
        )

        // 超出兜底期：返回 null 并清理过期文件
        now += 7 * 60 * 60_000L
        assertNull(cache.read("popular", "guest", NetworkQuality.OFFLINE))
        assertFalse(file.exists())
    }

    @Test
    fun cacheRead_corruptSchemaOrMismatchedScopeAutoDeletes() {
        val dir = tempFolder.newFolder("feed_cache")
        val now = 1_700_000_000_000L
        val cache = FeedDiskCache(dir, clock = { now })

        // 1. 损坏 JSON
        val corruptFile = File(dir, FeedDiskCache.safeFileName("popular", "guest"))
        corruptFile.writeText("{not valid json")
        assertNull(cache.read("popular", "guest", NetworkQuality.OFFLINE))
        assertFalse(corruptFile.exists())

        // 2. schema 版本不匹配
        val badSchemaFile = File(dir, FeedDiskCache.safeFileName("precious", "guest"))
        badSchemaFile.writeText(
            JSONObject()
                .put("schemaVersion", FeedDiskCache.SCHEMA_VERSION + 99)
                .put("cacheKey", "precious")
                .put("accountScope", "guest")
                .put("savedAtMs", now)
                .toString()
        )
        assertNull(cache.read("precious", "guest", NetworkQuality.OFFLINE))
        assertFalse(badSchemaFile.exists())

        // 3. 文件内 accountScope 与请求不一致（防串号）
        val mismatchFile = File(dir, FeedDiskCache.safeFileName("ranking_all", "mid_1"))
        mismatchFile.writeText(
            JSONObject()
                .put("schemaVersion", FeedDiskCache.SCHEMA_VERSION)
                .put("cacheKey", "ranking_all")
                .put("accountScope", "mid_2")
                .put("savedAtMs", now)
                .toString()
        )
        assertNull(cache.read("ranking_all", "mid_1", NetworkQuality.OFFLINE))
        assertFalse(mismatchFile.exists())
    }

    @Test
    fun atomicWrite_capsItemCountAndLeavesNoTmpFiles() {
        val dir = tempFolder.newFolder("feed_cache")
        val now = 1_700_000_000_000L
        val cache = FeedDiskCache(dir, clock = { now })

        val many = (1..55).map { sampleCard(it) }
        assertTrue(cache.write("popular", "guest", many))

        // 覆盖写一次，确认不会残留 .tmp
        assertTrue(cache.write("popular", "guest", many.reversed()))
        val files = dir.listFiles().orEmpty()
        assertEquals(1, files.size)
        assertFalse(files.first().name.endsWith(".tmp"))

        val entry = cache.read("popular", "guest", NetworkQuality.GOOD)
        assertNotNull(entry)
        assertEquals(FeedDiskCache.MAX_ITEMS_PER_ENTRY, entry!!.items.size)
        assertEquals(1055L, entry.items.first().aid)
    }

    @Test
    fun write_evictsOldestFilesWhenOverMaxFiles() {
        val dir = tempFolder.newFolder("feed_cache")
        val now = 1_700_000_000_000L
        val cache = FeedDiskCache(dir, clock = { now }, maxFiles = 3)

        assertTrue(cache.write("k1", "guest", listOf(sampleCard(1))))
        val f1 = File(dir, FeedDiskCache.safeFileName("k1", "guest"))
        f1.setLastModified(1_000L)

        assertTrue(cache.write("k2", "guest", listOf(sampleCard(2))))
        val f2 = File(dir, FeedDiskCache.safeFileName("k2", "guest"))
        f2.setLastModified(2_000L)

        assertTrue(cache.write("k3", "guest", listOf(sampleCard(3))))
        val f3 = File(dir, FeedDiskCache.safeFileName("k3", "guest"))
        f3.setLastModified(3_000L)

        assertTrue(cache.write("k4", "guest", listOf(sampleCard(4))))
        val f4 = File(dir, FeedDiskCache.safeFileName("k4", "guest"))
        f4.setLastModified(4_000L)

        assertFalse("最老的 k1 应被淘汰", f1.exists())
        assertTrue(f2.exists())
        assertTrue(f3.exists())
        assertTrue(f4.exists())
    }

    @Test
    fun write_evictsOldestFilesWhenOverMaxBytes() {
        val dir = tempFolder.newFolder("feed_cache")
        val now = 1_700_000_000_000L
        val seedCache = FeedDiskCache(dir, clock = { now }, maxFiles = 10, maxTotalBytes = Long.MAX_VALUE)

        assertTrue(seedCache.write("k1", "guest", listOf(sampleCard(1))))
        val f1 = File(dir, FeedDiskCache.safeFileName("k1", "guest"))
        f1.setLastModified(1_000L)

        assertTrue(seedCache.write("k2", "guest", listOf(sampleCard(2))))
        val f2 = File(dir, FeedDiskCache.safeFileName("k2", "guest"))
        f2.setLastModified(2_000L)

        val limit = f1.length() + f2.length()
        val cache = FeedDiskCache(dir, clock = { now }, maxFiles = 10, maxTotalBytes = limit)
        assertTrue(cache.write("k3", "guest", listOf(sampleCard(3))))
        val f3 = File(dir, FeedDiskCache.safeFileName("k3", "guest"))

        val remaining = dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".json") }
        val totalBytes = remaining.sumOf { it.length() }
        assertTrue("总字节超限时应淘汰最老文件", remaining.size <= 2 && totalBytes <= limit)
        assertFalse(f1.exists())
        assertTrue(f3.exists())
    }
}
