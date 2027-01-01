package com.RobinNotBad.BiliClient.service.download

import android.app.Application
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.helper.sql.DownloadSqlHelper
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.model.VideoMeta
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.PageOrderStore
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 走收藏夹实际调用的两条同步入口，不取流、不启动下载服务；每次入队都有自己的数据库连接。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DownloadEnqueueConcurrencyTest {
    private inline fun <T> withDb(block: (android.database.sqlite.SQLiteDatabase) -> T): T {
        val helper = DownloadSqlHelper(BiliTerminal.context)
        try { return block(helper.writableDatabase) } finally { helper.close() }
    }

    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        BiliTerminal.context = app
        SharedPreferencesUtil.sharedPreferences = app.getSharedPreferences("enqueue-test", 0)
        SharedPreferencesUtil.sharedPreferences.edit()
            .putString(SettingsKeys.SAVE_PATH_VIDEO, File(app.filesDir, "media").absolutePath).commit()
        checkNotNull(FileUtil.resolveVideoDownloadDir(app)) // 预热可写路径，避免将磁盘探测计入并发
        withDb { } // 先建表，测入队而不是首次建库
    }

    private fun single(aid: Long, cid: Long, owner: Long? = null, automatic: Boolean = false) =
        DownloadEnqueueWork.enqueueSingleNow("投稿$aid", aid, cid, "", 32, "video", "",
            automatic = automatic, batchOwner = owner)

    private fun page(aid: Long, cid: Long) = DownloadEnqueueWork.enqueueMultiPageNow(
        aid, "投稿$aid", "", 32, listOf(MultiPageCacheEntry(cid, "分集$cid")), emptyList())!!

    private fun rows(aid: Long): List<String> = withDb { db ->
        db.rawQuery(
            "SELECT state FROM download WHERE aid=? ORDER BY id", arrayOf(aid.toString())).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    @Test fun sameNamePagesUseSourceOrderAndIndependentCompletion() {
        val title = "同名分集排序"
        val pages = listOf(MultiPageCacheEntry(202, "片段"), MultiPageCacheEntry(101, "片段"))
        val result = DownloadEnqueueWork.enqueueMultiPageNow(7601, title, "", 32, pages,
            pages.map { it.pageName }, pageIds = pages.map { it.cid })!!
        assertEquals(2, result.added)
        val dirs = pages.map { DownloadPathResolver.resolve(title, it.pageName, 7601, it.cid) }
        assertNotEquals(dirs[0], dirs[1])
        val names = dirs.map { it.name }
        val order = PageOrderStore.read(dirs[0].parentFile!!)
        assertEquals(names, order)
        assertEquals(names, PageOrderStore.orderedPages(names.reversed(), order))
        File(dirs[0], DownloadPathSpec.FILE_VIDEO).writeText("第一段")
        assertTrue(File(dirs[0], DownloadPathSpec.FILE_DOWNLOADING).delete())
        assertTrue(BangumiCacheDownloadIndex.isDownloaded(title, "片段", 7601, 202))
        assertFalse(BangumiCacheDownloadIndex.isDownloaded(title, "片段", 7601, 101))
    }

    @Test fun serialCancelCleansOnlyCurrentPageWhenTitlesMatch() {
        val title = "同名分集取消"
        val pages = listOf(MultiPageCacheEntry(301, "片段"), MultiPageCacheEntry(302, "片段"))
        assertEquals(SerialPageQueue.Enqueued.ADDED, SerialPageQueue.enqueue(7602, title, "", 32, pages))
        val task = withDb { db ->
            db.rawQuery("SELECT * FROM download WHERE aid=7602", null).use {
                assertTrue(it.moveToFirst())
                DownloadSection(it)
            }
        }
        assertTrue(SerialPageQueue.markActive(task))
        assertTrue(SerialPageQueue.prepare(task))
        val current = task.peekPath()
        val other = DownloadPathResolver.preparePage(title, "片段", 7602, 302, 32, "video")
        val temp = File(current, DownloadPathSpec.FILE_VIDEO_TMP).apply { writeText("取消") }
        val saved = File(current, DownloadPathSpec.FILE_VIDEO).apply { writeText("旧成品") }
        val kept = File(other, DownloadPathSpec.FILE_VIDEO_TMP).apply { writeText("保留") }
        val abandoned = mutableListOf<Long>()
        assertTrue(SerialPageQueue.cancel(task.id) { abandoned.add(it) })
        assertEquals(listOf(task.id), abandoned)
        assertTrue(rows(7602).isEmpty())
        assertFalse(temp.exists())
        assertFalse(File(current, DownloadPathSpec.FILE_DOWNLOADING).exists())
        assertEquals("旧成品", saved.readText())
        assertEquals("保留", kept.readText())
        assertTrue(File(other, DownloadPathSpec.FILE_DOWNLOADING).isFile)
    }

    @Test fun concurrentSingleAndMultiPageAddExactlyOne() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            repeat(8) { round ->
                val aid = 1000L + round
                val ready = CyclicBarrier(4)
                val results = (0..3).map { idx -> pool.submit<Boolean> {
                    ready.await(15, TimeUnit.SECONDS)
                    if (idx % 2 == 0) single(aid, 1) == DownloadEnqueueWork.SingleResult.ADDED
                    else page(aid, 1).added == 1
                } }
                assertEquals(1, results.count { it.get(30, TimeUnit.SECONDS) })
                assertEquals(listOf("none"), rows(aid))
                assertEquals(1, page(aid, 2).added)
                assertEquals(1, page(aid, 2).skipped)
            }
        } finally { pool.shutdownNow() }
    }

    @Test fun manualRetryReplacesOnlyOrdinaryFailedRows() {
        fun seed(aid: Long, state: String, parts: Int = 0, owner: Long? = null) =
            withDb { db ->
                db.execSQL("INSERT INTO download(aid,cid,state,part_count,batch_owner) VALUES(?,1,?,?,?)",
                    arrayOf(aid, state, parts, owner))
            }
        seed(20, "error")
        assertEquals(DownloadEnqueueWork.SingleResult.SKIPPED, single(20, 1, automatic = true))
        assertEquals(DownloadEnqueueWork.SingleResult.SKIPPED, single(20, 1, owner = 70))
        assertEquals(DownloadEnqueueWork.SingleResult.ADDED, single(20, 1))
        assertEquals(listOf("none"), rows(20))
        seed(21, "error"); seed(21, "paused")
        seed(22, "error", parts = 2); seed(23, "error", owner = 70)
        for (aid in 21L..23L) assertEquals(1, page(aid, 1).skipped)
        assertEquals(listOf("error", "paused"), rows(21))
        assertEquals(listOf("error"), rows(22))
        assertEquals(listOf("error"), rows(23))
    }

    @Test fun sameTitleDifferentIdsConcurrentUseDifferentFolders() {
        val title = "同名并发缓存"
        val legacy = FileUtil.getVideoDownloadPath(title, null).apply { mkdirs() }
        DownloadRepository.saveVideoMeta(legacy, title, 7000, 70, 64, "video")
        val old = File(legacy, DownloadPathSpec.FILE_VIDEO).apply { writeText("old") }
        val meta = File(legacy, ".video_meta.json").readText()
        val pool = Executors.newFixedThreadPool(2)
        try {
            val ready = CyclicBarrier(2)
            val results = listOf(
                pool.submit<Boolean> {
                    ready.await(15, TimeUnit.SECONDS)
                    DownloadEnqueueWork.enqueueSingleNow(title, 7001L, 71L, "", 32, "video", "") ==
                        DownloadEnqueueWork.SingleResult.ADDED
                },
                pool.submit<Boolean> {
                    ready.await(15, TimeUnit.SECONDS)
                    DownloadEnqueueWork.enqueueSingleNow(title, 7002L, 72L, "", 32, "video", "") ==
                        DownloadEnqueueWork.SingleResult.ADDED
                }
            )
            assertTrue(results.all { it.get(30, TimeUnit.SECONDS) })
            val first = DownloadPathResolver.resolve(title, null, 7001L, 71L)
            val second = DownloadPathResolver.resolve(title, null, 7002L, 72L)
            assertNotEquals(first.canonicalPath, second.canonicalPath)
            assertTrue(DownloadPathResolver.owns(first, 7001L, 71L))
            assertTrue(DownloadPathResolver.owns(second, 7002L, 72L))
            assertEquals("old", old.readText())
            assertEquals(meta, File(legacy, ".video_meta.json").readText())
            assertFalse(File(legacy, DownloadPathSpec.FILE_DOWNLOADING).exists())
            withDb { db ->
                db.rawQuery("SELECT * FROM download WHERE aid IN (7001,7002) ORDER BY aid", null).use { c ->
                    assertTrue(c.moveToNext())
                    assertEquals(first, DownloadSection(c).peekPath())
                    assertTrue(c.moveToNext())
                    assertEquals(second, DownloadSection(c).getPath())
                    assertFalse(c.moveToNext())
                }
            }
        } finally { pool.shutdownNow() }
    }

    @Test fun retrySameIdentityKeepsExistingFinishedFile() {
        val title = "保留旧成品"
        val aid = 7101L
        val cid = 81L
        val folder = FileUtil.getVideoDownloadPath(title, null)
        folder.mkdirs()
        VideoMetaManager.saveMeta(folder, VideoMeta().apply {
            this.title = title
            this.aid = aid
            this.cid = cid
            this.qn = 32
        })
        val old = File(folder, DownloadPathSpec.FILE_VIDEO)
        old.writeText("old-finished-file")
        assertEquals(DownloadEnqueueWork.SingleResult.SKIPPED,
            DownloadEnqueueWork.enqueueSingleNow(title, aid, cid, "", 64, "video", "", batchOwner = 42L))
        assertEquals(32, VideoMetaManager.readMeta(folder).qn)
        assertEquals(DownloadEnqueueWork.SingleResult.ADDED,
            DownloadEnqueueWork.enqueueSingleNow(title, aid, cid, "", 64, "video", ""))
        assertEquals("old-finished-file", old.readText())
        assertEquals(64, VideoMetaManager.readMeta(folder).qn)
        assertEquals(folder.canonicalPath, DownloadPathResolver.resolve(title, null, aid, cid).canonicalPath)
    }

    @Test fun normalizedLongTitlesAndUnidentifiedFilesDoNotCollide() {
        val base = "超长标题".repeat(26)
        val title = "目录/$base"
        val alias = "目录／${base}另一个结尾"
        assertEquals(FileUtil.stringToFile(title), FileUtil.stringToFile(alias))
        val legacy = FileUtil.getVideoDownloadPath(title, null).apply { mkdirs() }
        val unknown = File(legacy, DownloadPathSpec.FILE_VIDEO).apply { writeText("no-meta") }
        val first = DownloadPathResolver.prepareSingle(title, 7201, 91, 32, "video")
        val second = DownloadPathResolver.prepareSingle(alias, 7201, 92, 32, "video")
        assertNotEquals(first, second)
        assertTrue(first.name.length <= 85 && first.name.endsWith("7201_91"))
        assertTrue(second.name.length <= 85 && second.name.endsWith("7201_92"))
        assertEquals(first, DownloadPathResolver.resolve(title, null, 7201, 91))
        assertEquals("no-meta", unknown.readText())
        assertFalse(File(legacy, ".video_meta.json").exists())
        for (bad in listOf(".", "..", "")) {
            val target = DownloadPathResolver.resolve(bad, null, 7201, 91)
            assertEquals(FileUtil.getVideoDownloadPath().canonicalFile, target.canonicalFile.parentFile)
        }
    }

    @Test fun pagesShareOnlyTheirOwnParentAndRecoverLegacyPages() {
        val title = "同名合集"
        val single = FileUtil.getVideoDownloadPath(title, null).apply { mkdirs() }
        DownloadRepository.saveVideoMeta(single, title, 7301, 100, 32, "video")
        val pages = listOf(MultiPageCacheEntry(101, "分/P"), MultiPageCacheEntry(102, "分／P"))
        assertEquals(2, DownloadEnqueueWork.enqueueMultiPageNow(7301, title, "", 32, pages, emptyList())!!.added)
        val first = DownloadPathResolver.resolve(title, "分/P", 7301, 101)
        val second = DownloadPathResolver.resolve(title, "分／P", 7301, 102)
        assertTrue(DownloadPathResolver.owns(first, 7301, 101))
        assertTrue(DownloadPathResolver.owns(second, 7301, 102))
        assertNotEquals(first, second)
        assertEquals(first.parentFile, second.parentFile)
        assertEquals(DownloadPathResolver.resolveParent(title, 7301), first.parentFile)
        assertNotEquals(single, first.parentFile)
        val other = DownloadPathResolver.preparePage(title, "分/P", 7302, 101, 32, "video")
        assertNotEquals(other.parentFile, first.parentFile)
        val legacy = FileUtil.getVideoDownloadPath("旧合集", "原分P").apply { mkdirs() }
        DownloadRepository.saveVideoMeta(legacy, "原分P", 7303, 103, 32, "video")
        assertEquals(legacy, DownloadPathResolver.preparePage("旧合集", "原分P", 7303, 103, 64, "video"))
    }

    @Test fun bangumiEntryAndEpisodesUseOneParentWithoutClaimingOrdinaryPages() {
        val title = "作品 - 第一季"
        val pgc = DownloadPathSpec.TYPE_VIDEO_PGC
        val first = DownloadPathResolver.preparePage(title, "第一集", 7401, 111, 32, pgc)
        DownloadPathResolver.saveBangumiEntry(title, 9001, 8001, 7401)
        val second = DownloadPathResolver.preparePage(title, "第二集", 7402, 112, 32, pgc)
        assertEquals(first.parentFile, second.parentFile)
        assertEquals(second, DownloadPathResolver.resolve(title, "第二集", 7402, 112, pgc))
        assertEquals(9001L, VideoMetaManager.readMeta(requireNotNull(first.parentFile)).mediaId)
        assertNotEquals(first.parentFile, DownloadPathResolver.resolveParent(title, 7401))
    }

    @Test fun changedOwnerRejectsBothSingleAndDashReplacement() {
        val dir = DownloadPathResolver.prepareSingle("替换前复核", 7501, 121, 32, "video")
        val video = File(dir, DownloadPathSpec.FILE_VIDEO).apply { writeText("old-video") }
        val audio = File(dir, DownloadPathSpec.FILE_AUDIO).apply { writeText("old-audio") }
        val vt = File(dir, DownloadPathSpec.FILE_VIDEO_TMP).apply { writeText("new-video") }
        val at = File(dir, DownloadPathSpec.FILE_AUDIO_TMP).apply { writeText("new-audio") }
        DownloadRepository.saveVideoMeta(dir, "另一个分P", 7501, 122, 32, "video")
        assertFalse(DownloadFileArtifacts.safeReplaceTemp(vt, video, expectedAid = 7501, expectedCid = 121))
        assertFalse(DownloadFileArtifacts.replaceDashPair(vt, video, at, audio, 7501, 121))
        assertEquals("old-video", video.readText())
        assertEquals("old-audio", audio.readText())
        assertTrue(vt.isFile && at.isFile)
    }
}
