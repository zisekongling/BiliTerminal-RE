package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * [CacheIndexStore] 的纯 JVM 单测：覆盖序列化往返、磁盘加载、派生文件夹行、进度原地更新与失效。
 */
class CacheIndexStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun setUp() {
        CacheIndexStore.resetMemoryOnlyForTest()
    }

    @After
    fun tearDown() {
        CacheIndexStore.resetMemoryOnlyForTest()
    }

    @Test
    fun `保存与冷启动重新从磁盘加载保持完整往返`() {
        val storeFile = File(temp.root, "cache_index_v1.json")
        val folder = VideoFolder("动画").apply {
            createTime = 123456L
            addVideo("视频A")
            addVideo("合集B")
        }
        val single = LocalVideo().apply {
            title = "视频A"
            cover = "/root/视频A/cover.png"
            folderName = "动画"
            size = 1024L
            aid = 100L
            cid = 200L
            lastModified = 9999L
            LocalCacheResumeState.replace(this, listOf(LocalResumeMarkPolicy.Candidate(0, 30_000L, 120_000L)))
            pageList = arrayListOf()
            videoFileList = arrayListOf("/root/视频A/video.mp4")
            danmakuFileList = arrayListOf("/root/视频A/danmaku.xml")
            sizeList = arrayListOf(1024L)
            qualityList = arrayListOf("1080P")
            durationList = arrayListOf(120L)
        }
        val multi = LocalVideo().apply {
            title = "合集B"
            cover = ""
            folderName = ""
            externalRoot = "/ext"
            externalFolder = "外部夹"
            size = 4096L
            lastModified = 8888L
            pageList = arrayListOf("P1", "P2")
            videoFileList = arrayListOf("/root/合集B/P1/video.mp4", "/ext/合集B/P2/video.mp4")
            danmakuFileList = arrayListOf("/root/合集B/P1/danmaku.xml", "/ext/合集B/P2/danmaku.xml")
            sizeList = arrayListOf(2048L, 2048L)
            qualityList = arrayListOf("720P", "1080P")
            pageRootList = arrayListOf("", "/ext")
            durationList = arrayListOf(60L, 90L)
        }
        val snapshot = CacheIndexStore.CacheIndexSnapshot(
            rootPath = "/root",
            signature = 777L,
            cacheVersion = 3L,
            folders = listOf(folder),
            videos = listOf(single, multi),
            externalRootPaths = listOf("/ext")
        )

        CacheIndexStore.save(snapshot, storeFile = storeFile, async = false)
        // 热命中来自内存
        val hot = CacheIndexStore.loadWithOrigin("/root", storeFile = storeFile)
        assertNotNull(hot)
        assertTrue(hot!!.fromMemory)

        val rawParsed = CacheIndexStore.parseMap(storeFile.readText())["/root"]
        assertNotNull(rawParsed)
        assertEquals(3L, rawParsed!!.cacheVersion)

        // 模拟杀进程重启，清空内存再从私有索引文件读取
        CacheIndexStore.resetMemoryOnlyForTest()
        val cold = CacheIndexStore.loadWithOrigin("/root", storeFile = storeFile)
        assertNotNull(cold)
        assertFalse(cold!!.fromMemory)

        val restored = cold.snapshot
        assertEquals("/root", restored.rootPath)
        assertEquals(777L, restored.signature)
        assertEquals(CacheChangeSignal.snapshot(), restored.cacheVersion)
        assertEquals(listOf("/ext"), restored.externalRootPaths)
        assertEquals(1, restored.folders.size)
        assertEquals("动画", restored.folders[0].name)
        assertEquals(arrayListOf("视频A", "合集B"), restored.folders[0].videoTitles)
        assertEquals(2, restored.videos.size)

        val rSingle = restored.videos[0]
        assertEquals("视频A", rSingle.title)
        assertEquals("/root/视频A/cover.png", rSingle.cover)
        assertEquals("动画", rSingle.folderName)
        assertNull(rSingle.externalRoot)
        assertEquals(30_000L, rSingle.resumeMs)
        assertEquals(120_000L, rSingle.resumeDurationMs)
        assertEquals(0, rSingle.resumePageIndex)
        assertEquals(arrayListOf(120L), rSingle.durationList)

        val rMulti = restored.videos[1]
        assertEquals("/ext", rMulti.externalRoot)
        assertEquals("外部夹", rMulti.externalFolder)
        assertEquals(arrayListOf("", "/ext"), rMulti.pageRootList)
        assertEquals(arrayListOf(60L, 90L), rMulti.durationList)
    }

    @Test
    fun `损坏或版本不匹配的索引返回空`() {
        assertTrue(CacheIndexStore.parseMap("{坏掉的json").isEmpty())
        assertTrue(CacheIndexStore.parseMap("{\"version\":999,\"roots\":[]}").isEmpty())
        assertTrue(CacheIndexStore.parseMap("").isEmpty())
    }

    @Test
    fun `deriveFolderRows 统计夹内数量并取首个有封面的视频`() {
        val f1 = VideoFolder("音乐")
        val f2 = VideoFolder("空夹")
        val v1 = LocalVideo().apply { title = "无封面"; folderName = "音乐"; cover = "" }
        val v2 = LocalVideo().apply { title = "有封面"; folderName = "音乐"; cover = "/root/有封面/cover.png" }
        val v3 = LocalVideo().apply { title = "外部"; folderName = ""; externalRoot = "/ext"; externalFolder = "音乐"; cover = "/ext/外部/cover.png" }
        val snapshot = CacheIndexStore.CacheIndexSnapshot("/root", 1L, 0L, listOf(f1, f2), listOf(v1, v2, v3))

        val rows = CacheIndexStore.deriveFolderRows(snapshot)
        assertEquals(2, rows.size)
        assertEquals("音乐", rows[0].name)
        assertEquals(3, rows[0].videoCount)
        assertEquals("/root/有封面/cover.png", rows[0].cover)
        assertEquals("空夹", rows[1].name)
        assertEquals(0, rows[1].videoCount)
        assertNull(rows[1].cover)
    }

    @Test
    fun `updateProgressInMemory 同步单视频进度并持久化`() {
        val storeFile = File(temp.root, "cache_index_v1.json")
        val v = LocalVideo().apply {
            title = "测试"
            pageList = arrayListOf()
            videoFileList = arrayListOf("/root/测试/video.mp4")
            danmakuFileList = arrayListOf("/root/测试/danmaku.xml")
            sizeList = arrayListOf(100L)
            qualityList = arrayListOf("720P")
        }
        CacheIndexStore.save(
            CacheIndexStore.CacheIndexSnapshot("/root", 10L, 0L, emptyList(), listOf(v)),
            storeFile = storeFile,
            async = false
        )

        val updated = CacheIndexStore.updateProgressInMemory(
            "/root/测试",
            45_000L,
            180_000L,
            storeFile = storeFile,
            async = false
        )
        assertTrue(updated)

        CacheIndexStore.resetMemoryOnlyForTest()
        val reloaded = CacheIndexStore.load("/root", storeFile = storeFile)
        assertNotNull(reloaded)
        assertEquals(45_000L, reloaded!!.videos[0].resumeMs)
        assertEquals(180_000L, reloaded.videos[0].resumeDurationMs)
        assertEquals(0, reloaded.videos[0].resumePageIndex)
    }

    @Test
    fun `invalidate 同步清理内存与磁盘文件`() {
        val storeFile = File(temp.root, "cache_index_v1.json")
        CacheIndexStore.save(
            CacheIndexStore.CacheIndexSnapshot("/root", 1L, 0L, emptyList(), emptyList()),
            storeFile = storeFile,
            async = false
        )
        assertTrue(storeFile.exists())

        CacheIndexStore.invalidate(storeFile = storeFile, async = false)
        assertNull(CacheIndexStore.getInMemory("/root"))
        assertFalse(storeFile.exists())
    }
}
