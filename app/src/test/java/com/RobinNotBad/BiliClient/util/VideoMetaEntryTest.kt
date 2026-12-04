package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.service.download.DownloadRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 锁住「缓存条目读取视频信息」这条链（反馈：部分缓存跳不了视频详情）：
 *
 * 多 P / 合集的 `.video_meta.json` 只写在分 P 子目录（`根/父/子/`），而缓存列表的条目是
 * `根/父`，那里没有 meta，[VideoMetaManager.readMeta] 于是返回 aid=0 的空 meta，
 * LocalListActivity.viewVideoDetail 只能提示「缺少视频信息」。所以条目读 meta 要能从分 P 借 aid。
 *
 * 三条边界必须一起锁住：
 * - 只借 aid，**不借 cid**——cid 借错了会让「更新弹幕」把第 1 页的弹幕写进每一页；
 * - 番剧（video_pgc）分集不借：番剧 aid 装的是剧集 id，跳投稿详情页没有意义；
 * - 条目自己已经有 aid 时以自己为准，不被分 P 覆盖。
 *
 * 纯 JVM 可跑：只用 `File` + `org.json`，不碰 Context 与 android.util.Log。
 */
class VideoMetaEntryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun metaFile(dir: File): File = File(dir, META_FILE)

    /** 在目录里写一份 meta（只写本用例关心的字段）。 */
    private fun writeMeta(dir: File, json: String) {
        metaFile(dir).writeText(json)
    }

    @Test
    fun `条目目录没有 meta 时从分 P 借 aid`() {
        val entry = tempFolder.newFolder("合集")
        val page1 = tempFolder.newFolder("合集", "P1")
        writeMeta(page1, """{"aid":100,"cid":11,"qn":64,"title":"P1","downloadType":"video"}""")

        val meta = VideoMetaManager.readEntryMeta(entry, listOf("P1"))

        assertEquals(100L, meta.aid)
        assertEquals("只借 aid，不借 cid", 0L, meta.cid)
    }

    @Test
    fun `条目目录自带 aid 时以自己为准`() {
        val entry = tempFolder.newFolder("合集")
        val page1 = tempFolder.newFolder("合集", "P1")
        writeMeta(entry, """{"aid":7,"cid":3,"qn":64,"title":"合集","downloadType":"video"}""")
        writeMeta(page1, """{"aid":100,"cid":11,"qn":64,"title":"P1","downloadType":"video"}""")

        val meta = VideoMetaManager.readEntryMeta(entry, listOf("P1"))

        assertEquals(7L, meta.aid)
        assertEquals(3L, meta.cid)
    }

    @Test
    fun `番剧分集不借 aid`() {
        val entry = tempFolder.newFolder("番剧合集")
        val page1 = tempFolder.newFolder("番剧合集", "第1话")
        writeMeta(page1, """{"aid":200,"cid":21,"qn":80,"title":"第1话","downloadType":"video_pgc"}""")

        val meta = VideoMetaManager.readEntryMeta(entry, listOf("第1话"))

        assertEquals(0L, meta.aid)
    }

    @Test
    fun `跨过没有 aid 的分 P 继续往后找`() {
        val entry = tempFolder.newFolder("合集")
        val page1 = tempFolder.newFolder("合集", "P1")
        val page2 = tempFolder.newFolder("合集", "P2")
        writeMeta(page1, """{"aid":0,"cid":0,"qn":64,"title":"P1","downloadType":"video"}""")
        writeMeta(page2, """{"aid":101,"cid":12,"qn":64,"title":"P2","downloadType":"video"}""")

        val meta = VideoMetaManager.readEntryMeta(entry, listOf("P1", "P2"))

        assertEquals(101L, meta.aid)
    }

    @Test
    fun `分 P 列表为空或为空值时等价 readMeta`() {
        val entry = tempFolder.newFolder("单P")

        assertEquals(0L, VideoMetaManager.readEntryMeta(entry, emptyList<String>()).aid)
        assertEquals(0L, VideoMetaManager.readEntryMeta(entry, null).aid)
    }

    @Test
    fun `分 P 目录不存在时不抛异常`() {
        val entry = tempFolder.newFolder("失效合集")

        val meta = VideoMetaManager.readEntryMeta(entry, listOf("已经不存在的分P"))

        assertEquals(0L, meta.aid)
    }

    @Test
    fun `写条目 aid 落盘且可读回`() {
        val entry = tempFolder.newFolder("合集")

        DownloadRepository.saveEntryAid(entry, 12345L)

        assertEquals(12345L, VideoMetaManager.readMeta(entry).aid)
    }

    @Test
    fun `已有 aid 不被覆盖`() {
        val entry = tempFolder.newFolder("合集")
        writeMeta(entry, """{"aid":7,"cid":3,"qn":64,"title":"合集","downloadType":"video"}""")

        DownloadRepository.saveEntryAid(entry, 999L)

        assertEquals(7L, VideoMetaManager.readMeta(entry).aid)
    }

    @Test
    fun `aid 不合法时不落盘`() {
        val entry = tempFolder.newFolder("合集")

        DownloadRepository.saveEntryAid(entry, 0L)

        assertFalse(metaFile(entry).exists())
    }

    private companion object {
        const val META_FILE = ".video_meta.json"
    }
}
