package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 反馈 #211：夹页白名单、单遍扫盘、无权限外部根早退与指纹抗污染边界。 */
class LocalCacheScannerTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `空白名单不检查任何根目录子项`() {
        assertFalse(LocalCacheScanner.shouldInspectEntry("任意目录", emptySet()))
    }

    @Test
    fun `非空白名单只检查命中目录`() {
        val titles = setOf("属于本夹")

        assertTrue(LocalCacheScanner.shouldInspectEntry("属于本夹", titles))
        assertFalse(LocalCacheScanner.shouldInspectEntry("别的夹", titles))
    }

    @Test
    fun `白名单按磁盘目录名规则清洗后比较`() {
        assertTrue(LocalCacheScanner.shouldInspectEntry("a／b", setOf("a／b")))
    }

    @Test
    fun `无限定扫描保持读取全部子项`() {
        assertTrue(LocalCacheScanner.shouldInspectEntry("任意目录", null))
    }

    @Test
    fun `合法空夹扫描为空也不触发全量恢复`() {
        assertFalse(LocalCacheScanner.shouldRecoverFull(emptySet(), 0))
    }

    @Test
    fun `已知非空夹扫描为空时保留全量恢复`() {
        assertTrue(LocalCacheScanner.shouldRecoverFull(setOf("旧缓存"), 0))
    }

    @Test
    fun `已有结果或索引不可用时不重复全量恢复`() {
        assertFalse(LocalCacheScanner.shouldRecoverFull(setOf("旧缓存"), 1))
        assertFalse(LocalCacheScanner.shouldRecoverFull(null, 0))
    }

    @Test
    fun `无权限外部根连续五个空目录且无命中时早退`() {
        assertFalse(LocalCacheScanner.shouldAbortUnreadableExternalRoot(false, false, 10, 0))
        assertFalse(LocalCacheScanner.shouldAbortUnreadableExternalRoot(true, true, 10, 0))
        assertFalse(LocalCacheScanner.shouldAbortUnreadableExternalRoot(true, false, 10, 1))
        assertFalse(LocalCacheScanner.shouldAbortUnreadableExternalRoot(true, false, 4, 0))
        assertTrue(LocalCacheScanner.shouldAbortUnreadableExternalRoot(true, false, 5, 0))
    }

    @Test
    fun `根目录建删隐藏探针文件后 CacheTreeSignature 不受影响`() {
        val root = temp.newFolder("cache_root")
        File(root, "视频A").mkdirs()
        val sigBefore = CacheTreeSignature.of(root, emptyList())

        // 模拟 write_probe 或 .nomedia 创建再删除，虽然改了 root 的 mtime，但指纹必须稳定
        val probe = File(root, ".write_probe123")
        probe.writeText("x")
        probe.delete()
        File(root, ".nomedia").createNewFile()

        val sigAfter = CacheTreeSignature.of(root, emptyList())
        assertEquals(sigBefore, sigAfter)

        // 真的新增缓存目录时指纹必须变化
        File(root, "视频B").mkdirs()
        assertNotEquals(sigBefore, CacheTreeSignature.of(root, emptyList()))
    }

    @Test
    fun `单遍扫描正确填充封面存在性、元数据与续播进度`() {
        val root = temp.newFolder("scan_root")
        val vWithCover = File(root, "有封面").apply { mkdirs() }
        File(vWithCover, "video.mp4").writeBytes(ByteArray(32))
        File(vWithCover, "cover.png").writeBytes(ByteArray(8))
        File(vWithCover, ".quality").writeText("80")
        VideoMetaManager.saveMeta(vWithCover, VideoMeta().apply {
            aid = 123L
            cid = 456L
            folderName = "番剧"
            progressMs = 20_000L
            durationMs = 100_000L
        })

        val vNoCover = File(root, "无封面").apply { mkdirs() }
        File(vNoCover, "audio.m4a").writeBytes(ByteArray(16))

        val result = LocalCacheScanner.scan(root)
        assertEquals(2, result.videos.size)

        val byTitle = result.videos.associateBy { it.title }
        val first = byTitle["有封面"]!!
        assertTrue(first.cover.endsWith("cover.png"))
        assertEquals(20_000L, first.resumeMs)
        assertEquals(100_000L, first.resumeDurationMs)
        assertEquals(listOf("1080P"), first.qualityList)
        assertEquals(123L, result.metaByVideo[first]?.meta?.aid)
        assertEquals("番剧", result.metaByVideo[first]?.meta?.folderName)

        val second = byTitle["无封面"]!!
        assertEquals("", second.cover)
        assertEquals(listOf("仅音频"), second.qualityList)
    }
}
