package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoMeta
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 使用真实临时缓存目录，同时验证扫盘、索引和选集读取口径。 */
class CacheResumeMarkerRegressionTest {
    @get:Rule val temp = TemporaryFolder()

    @Before fun reset() = CacheIndexStore.resetMemoryOnlyForTest()
    @After fun clean() = CacheIndexStore.resetMemoryOnlyForTest()

    private fun media(dir: File, ms: Long, filePresent: Boolean = true): File {
        assertTrue(dir.isDirectory || dir.mkdirs())
        val file = File(dir, "video.mp4")
        if (filePresent) file.writeBytes(ByteArray(8))
        writeProgress(file, ms)
        return file
    }

    private fun writeProgress(file: File, ms: Long) {
        VideoMetaManager.saveMeta(file.parentFile!!, VideoMeta().apply {
            progressMs = ms
            durationMs = 180_000L
        })
    }

    private fun scan(root: File) = LocalCacheScanner.scan(root).videos.single()

    private fun chosenInPicker(files: List<File>) = LocalResumeMarkPolicy.pick(
        files.mapIndexedNotNull { index, file -> VideoMetaManager.readResumePage(file.path, index) }
    )

    private fun mark(card: LocalVideo) = card.takeIf { it.resumeMs > 0L }?.let {
        LocalResumeMarkPolicy.Candidate(it.resumePageIndex, it.resumeMs, it.resumeDurationMs)
    }

    private fun snapshot(root: File, cards: List<LocalVideo>) =
        CacheIndexStore.CacheIndexSnapshot(root.path, 0L, CacheChangeSignal.snapshot(), emptyList(), cards)

    @Test
    fun `按分P顺序标记最后可续播的一集且回看前集不回退`() {
        val root = temp.newFolder("recent")
        val series = File(root, "Series")
        val first = media(File(series, "P1"), 0L)
        val second = media(File(series, "P2"), 0L)
        val files = listOf(first, second)
        assertTrue(PageOrderStore.save(series, listOf("P1", "P2")))
        val index = File(temp.root, "recent.json")
        CacheIndexStore.save(snapshot(root, listOf(scan(root))), index, async = false)
        VideoMetaManager.saveProgress(first.parentFile!!, 90_000L, 180_000L)
        assertEquals(0, chosenInPicker(files)?.pageIndex)
        VideoMetaManager.saveProgress(second.parentFile!!, 20_000L, 180_000L)
        assertEquals(20_000L, VideoMetaManager.readResumeMs(second.parentFile!!))
        assertEquals(1, chosenInPicker(files)?.pageIndex)
        VideoMetaManager.saveProgress(first.parentFile!!, 110_000L, 180_000L)
        assertEquals(1, chosenInPicker(files)?.pageIndex)
        assertEquals(1, scan(root).resumePageIndex)
        assertEquals(1, CacheIndexStore.getInMemory(root.path)!!.videos.single().resumePageIndex)
        CacheIndexStore.flushToDisk(index, async = false)
        reset()
        assertEquals(1, CacheIndexStore.load(root.path, index)!!.videos.single().resumePageIndex)
        VideoMetaManager.saveProgress(second.parentFile!!, 179_000L, 180_000L)
        assertEquals(0, chosenInPicker(files)?.pageIndex)
        assertEquals(110_000L, scan(root).resumeMs)
    }

    @Test
    fun `热索引冷扫和选集采用同一阈值及分P判定且看完后回选其他分P`() {
        val root = temp.newFolder("in")
        val series = File(root, "Series")
        val first = media(File(series, "P1"), 55_000L)
        val second = media(File(series, "P2"), 20_000L)
        val third = media(File(series, "P3"), 5_000L)
        val files = listOf(first, second, third)
        assertTrue(PageOrderStore.save(series, listOf("P1", "P2", "P3")))
        val index = File(temp.root, "index.json")
        val initial = scan(root)
        CacheIndexStore.save(snapshot(root, listOf(initial)), index, async = false)

        fun assertMatches(expectedPage: Int?, expectedMs: Long? = null) {
            val hot = mark(CacheIndexStore.getInMemory(root.path)!!.videos.single())
            val expected = if (expectedPage == null) null
                else LocalResumeMarkPolicy.Candidate(expectedPage, expectedMs!!, 180_000L)
            assertEquals(expected, hot)
            assertEquals(expected, mark(scan(root)))
            assertEquals(expected, chosenInPicker(files))
        }

        fun update(file: File, ms: Long) {
            writeProgress(file, ms)
            CacheIndexStore.updateProgressInMemory(file.parent!!, ms, 180_000L, index, async = false)
        }
        assertMatches(1, 20_000L)
        update(second, 80_000L)
        assertMatches(1, 80_000L)

        // 冷启恢复的不是仅一条胜出 P；非胜出 P1 也须还在索引里。
        reset()
        assertEquals(listOf(0, 1), CacheIndexStore.load(root.path, index)!!.videos.single()
            .resumeCandidates.map { it.pageIndex })
        update(second, 175_000L)
        assertMatches(0, 55_000L)
        update(first, 5_001L)
        assertMatches(0, 5_001L)
        update(first, 5_000L)
        assertMatches(null)
    }

    @Test
    fun `未挂共享索引的已打开夹页返回时只重绑匹配目录且标记真变化的行`() {
        val localRoot = temp.newFolder("local")
        val otherRoot = temp.newFolder("other")
        val localFile = media(File(localRoot, "同名"), 6_000L)
        media(File(otherRoot, "同名"), 24_000L)
        val shownLocal = scan(localRoot)
        val shownOther = scan(otherRoot)
        val shown = listOf(shownOther, shownLocal)
        val structuralVersion = CacheChangeSignal.snapshot()
        val before = CacheIndexStore.resumeVersion()

        assertFalse(CacheIndexStore.updateProgressInMemory(localFile.parent!!, 36_000L, 180_000L, null, false))
        assertEquals(6_000L, shownLocal.resumeMs)
        val changes = CacheIndexStore.resumeChangesAfter(before)
        assertFalse(changes.requiresRescan)
        assertEquals(listOf(shownLocal), LocalCacheResumeState.applyToRows(shown, changes.byDirectory))
        assertEquals(36_000L, shownLocal.resumeMs)
        assertEquals(24_000L, shownOther.resumeMs)
        assertTrue(LocalCacheResumeState.applyToRows(shown, changes.byDirectory).isEmpty())
        assertTrue(CacheIndexStore.resumeChangesAfter(changes.version).byDirectory.isEmpty())
        assertEquals(structuralVersion, CacheChangeSignal.snapshot())
    }

    @Test
    fun `并入两个旧根只取实际加入的页并按合并后的下标标记`() {
        val main = temp.newFolder("main")
        val oldA = temp.newFolder("oldA")
        val oldB = temp.newFolder("oldB")
        val first = media(File(main, "Series/P1"), 22_000L)
        media(File(oldA, "Series/P1"), 155_000L) // 同名页优先本机，不能套旧根的进度
        val second = media(File(oldA, "Series/P2"), 70_000L)
        media(File(oldA, "Series/P3"), 165_000L, filePresent = false) // 只有 meta
        val fourth = media(File(oldB, "Series/P4"), 30_000L)
        val card = scan(main)
        for (old in listOf(oldA, oldB)) {
            val source = LocalCacheScanner.scan(old, old.path, setOf("Series")).videos.single()
            assertEquals(1, CachePageSources.mergePages(card, source))
        }
        assertEquals(listOf("P1", "P2", "P4"), card.pageList)
        assertEquals(LocalResumeMarkPolicy.Candidate(2, 30_000L, 180_000L), mark(card))
        assertEquals(mark(card), chosenInPicker(listOf(first, second, fourth)))
    }

    @Test
    fun `移除标记页后不读残留元数据且下一个候选改用当前下标`() {
        val root = temp.newFolder("picker")
        val series = File(root, "Series")
        val first = media(File(series, "P1"), 38_000L)
        val second = media(File(series, "P2"), 80_000L)
        val third = media(File(series, "P3"), 61_000L)
        assertEquals(2, chosenInPicker(listOf(first, second, third))?.pageIndex)
        assertTrue(first.delete())
        assertEquals(LocalResumeMarkPolicy.Candidate(1, 61_000L, 180_000L), chosenInPicker(listOf(second, third)))
        assertTrue(third.delete())
        assertNull(VideoMetaManager.readResumePage(third.path, 1))
        assertEquals(LocalResumeMarkPolicy.Candidate(0, 80_000L, 180_000L), chosenInPicker(listOf(second, third)))
    }

    @Test
    fun `目录增量超过保留窗口会要求重扫而非悄悄丢标记`() {
        val oldVersion = CacheIndexStore.resumeVersion()
        repeat(145) { index ->
            CacheIndexStore.updateProgressInMemory("/fixture/$index", 20_000L, 90_000L, null, false)
        }
        val old = CacheIndexStore.resumeChangesAfter(oldVersion)
        assertTrue(old.requiresRescan)
        assertFalse(CacheIndexStore.resumeChangesAfter(old.version - 1).requiresRescan)
    }
}
