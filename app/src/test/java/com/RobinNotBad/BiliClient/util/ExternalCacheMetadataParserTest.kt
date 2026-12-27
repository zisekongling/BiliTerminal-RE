package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.activity.video.local.LocalCacheScanRows
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 外部缓存解析（Orbit / 腕上哔哩 / 通用外部缓存优化）、多 P 映射、去重与标准化导入单测。
 */
class ExternalCacheMetadataParserTest {

    @get:Rule
    val temp = TemporaryFolder()

    // ==================== ExternalCacheRoots 容器目录展开 ====================

    @Test
    fun `ExternalCacheRoots 展开容器目录时忽略大小写识别 Orbit 的 Video 目录`() {
        val pkgDir = temp.newFolder("com.qx.orbit.bili")
        val videoDir = File(pkgDir, "Video").apply { mkdirs() }
        File(videoDir, "BV178UszzEgw").mkdirs()

        val roots = ExternalCacheRoots.containerSubDirs(pkgDir)

        assertEquals(listOf(videoDir.absolutePath), roots.map { it.absolutePath })
    }

    @Test
    fun `ExternalCacheRoots 包根目录已有成品或夹记录时不误展开子目录`() {
        val pkgDir = temp.newFolder("com.example.fork")
        File(pkgDir, ".folders_info.json").writeText("[]")
        File(pkgDir, "video").mkdirs()

        assertTrue(ExternalCacheRoots.containerSubDirs(pkgDir).isEmpty())
    }

    // ==================== Orbit 解析与扫描 ====================

    @Test
    fun `Orbit 单 P 解析标题、画质、封面、BV 转 aid 及弹幕 chatid`() {
        val videoRoot = temp.newFolder("orbit_video")
        val bv = "BV1VxU8zmEXE"
        val bvDir = File(videoRoot, bv).apply { mkdirs() }
        val mp4 = File(bvDir, "GPT6.3 Astra回答演示_16.mp4").apply { writeBytes(ByteArray(64)) }
        val cover = File(bvDir, "GPT6.3 Astra回答演示_16.mp4.cover.webp").apply { writeBytes(ByteArray(16)) }
        File(bvDir, "GPT6.3 Astra回答演示_16.mp4.danmaku.xml").writeText(
            """<?xml version="1.0" encoding="UTF-8"?><i><chatid>987654321</chatid><d p="1.0,1,25,16777215,1700000000,0,abc,1,10">测试弹幕</d></i>"""
        )

        val scan = LocalCacheScanner.scan(videoRoot, externalRoot = videoRoot.path)
        assertEquals(1, scan.videos.size)

        val item = scan.videos[0]
        assertEquals("GPT6.3 Astra回答演示", item.title)
        assertEquals(cover.absolutePath, item.cover)
        assertEquals(BvidCodec.bv2av(bv), item.aid)
        assertEquals(987654321L, item.cid)
        assertTrue(item.pageList.isEmpty())
        assertEquals(listOf(mp4.absolutePath), item.videoFileList)
        assertEquals(listOf("360P"), item.qualityList)
        assertTrue(item.danmakuFileList[0].endsWith(".mp4.danmaku.xml"))
    }

    @Test
    fun `Orbit 多 P 按 P 序号升序排列并正确映射平铺播放列表`() {
        val videoRoot = temp.newFolder("orbit_multi")
        val bv = "BV1BDk2YCEHF"
        val bvDir = File(videoRoot, bv).apply { mkdirs() }
        // 故意先写 P10 再写 P2、P1，验证数字排序而非字典序
        File(bvDir, "系列视频_P10_27419299999_80.mp4").writeBytes(ByteArray(30))
        File(bvDir, "系列视频_P2_27419281605_16.mp4").writeBytes(ByteArray(20))
        File(bvDir, "系列视频_P1_27419215717_16.mp4").writeBytes(ByteArray(10))
        val p1Cover = File(bvDir, "系列视频_P1_27419215717_16.mp4.cover.webp").apply { writeBytes(ByteArray(8)) }
        File(bvDir, "系列视频_P1_27419215717_16.mp4.danmaku.xml").writeText("<i><chatid>27419215717</chatid></i>")
        File(bvDir, "系列视频_P2_27419281605_16.mp4.danmaku.xml").writeText("<i><chatid>27419281605</chatid></i>")

        val scan = LocalCacheScanner.scan(videoRoot, externalRoot = videoRoot.path)
        assertEquals(1, scan.videos.size)

        val item = scan.videos[0]
        assertEquals("系列视频", item.title)
        assertEquals(p1Cover.absolutePath, item.cover)
        assertEquals(BvidCodec.bv2av(bv), item.aid)
        assertEquals(listOf("P1", "P2", "P10"), item.pageList)
        assertEquals(listOf("360P", "360P", "1080P"), item.qualityList)
        assertEquals(60L, item.size)

        // 验证同目录平铺的多 P 能通过 LocalPlaylistEntry 精准一一对应，不串页
        val entry = LocalPlaylistEntry.build(
            item.title, item.pageList, item.videoFileList, item.danmakuFileList, item.cover
        )
        assertNotNull(entry)
        assertEquals(3, entry!!.pageCount())
        assertTrue(entry.videoFiles[0].endsWith("P1_27419215717_16.mp4"))
        assertTrue(entry.videoFiles[1].endsWith("P2_27419281605_16.mp4"))
        assertTrue(entry.videoFiles[2].endsWith("P10_27419299999_80.mp4"))
        assertTrue(entry.danmakuFiles[0].endsWith("P1_27419215717_16.mp4.danmaku.xml"))
        assertTrue(entry.danmakuFiles[1].endsWith("P2_27419281605_16.mp4.danmaku.xml"))
        assertEquals("", entry.danmakuFiles[2])
    }

    @Test
    fun `Orbit 文件名末尾非清晰度数字不被误切且杂项目录不被误扫`() {
        val parsed = ExternalCacheMetadataParser.parseOrbitFileName("跨年晚会_2026.mp4")!!
        assertEquals("跨年晚会_2026", parsed.rawTitle)
        assertEquals(0, parsed.qn)
        assertFalse(parsed.hasQualityMarker)

        val randomRoot = temp.newFolder("random_media")
        val album = File(randomRoot, "Camera").apply { mkdirs() }
        File(album, "VID_20261222.mp4").writeBytes(ByteArray(16))

        assertNull(ExternalCacheMetadataParser.parseThirdPartyDir(album))
    }

    // ==================== 腕上哔哩解析与扫描 ====================

    @Test
    fun `腕上哔哩单 P 直接折叠为单文件条目并跳过 video_mp4_temp 未完成项`() {
        val downloadRoot = temp.newFolder("wrist_download")

        // 完整单 P
        val doneCidDir = File(downloadRoot, "117799812858732/44520112482").apply { mkdirs() }
        File(doneCidDir, "video.mp4").writeBytes(ByteArray(40))
        val cover = File(doneCidDir, "cover.png").apply { writeBytes(ByteArray(8)) }
        val danmaku = File(doneCidDir, "danmaku.xml").apply { writeText("<i><chatid>44520112482</chatid></i>") }
        File(doneCidDir, "info.json").writeText(
            """{"video_aid":117799812858732,"video_cid":44520112482,"video_title":"剥蒜教程：全流程","is_video_downloading":0}"""
        )

        // 未完成 .temp 项：必须跳过
        val tempCidDir = File(downloadRoot, "117800702386133/44524765881").apply { mkdirs() }
        File(tempCidDir, "video.mp4.temp").writeBytes(ByteArray(100))
        File(tempCidDir, "cover.png").writeBytes(ByteArray(8))
        File(tempCidDir, "info.json").writeText(
            """{"video_aid":117800702386133,"video_cid":44524765881,"video_title":"未完成视频","is_video_downloading":1,"video_total_size":100}"""
        )

        val scan = LocalCacheScanner.scan(downloadRoot, externalRoot = downloadRoot.path)
        assertEquals(1, scan.videos.size)

        val item = scan.videos[0]
        assertEquals("剥蒜教程：全流程", item.title)
        assertEquals(cover.absolutePath, item.cover)
        assertEquals(117799812858732L, item.aid)
        assertEquals(44520112482L, item.cid)
        assertTrue(item.pageList.isEmpty())
        assertEquals(listOf(File(doneCidDir, "video.mp4").absolutePath), item.videoFileList)
        assertEquals(listOf(danmaku.absolutePath), item.danmakuFileList)
    }

    @Test
    fun `腕上哔哩多 P 按 P 序号排序、提取公共标题并借首 P 封面`() {
        val downloadRoot = temp.newFolder("wrist_multi")
        val aidDir = File(downloadRoot, "87089114").apply { mkdirs() }

        fun addCid(cid: Long, title: String, withCover: Boolean = true) {
            val dir = File(aidDir, cid.toString()).apply { mkdirs() }
            File(dir, "video.mp4").writeBytes(ByteArray(24))
            if (withCover) File(dir, "cover.png").writeBytes(ByteArray(6))
            File(dir, "danmaku.xml").writeText("<i><chatid>$cid</chatid></i>")
            File(dir, "info.json").writeText(
                """{"video_aid":87089114,"video_cid":$cid,"video_title":"$title","is_video_downloading":0}"""
            )
        }

        // 故意乱序写入 P14 / P5 / P2 / P1
        addCid(148811402L, "P14 单词合集-第14课")
        addCid(148810781L, "P5 单词合集-第5课")
        addCid(148810518L, "P2 单词合集-第2课")
        addCid(148810443L, "P1 单词合集-第1课")

        val scan = LocalCacheScanner.scan(downloadRoot, externalRoot = downloadRoot.path)
        assertEquals(1, scan.videos.size)

        val item = scan.videos[0]
        assertEquals("单词合集", item.title)
        assertEquals(87089114L, item.aid)
        assertEquals(File(aidDir, "148810443/cover.png"), File(item.cover))
        assertEquals(
            listOf("P1 单词合集-第1课", "P2 单词合集-第2课", "P5 单词合集-第5课", "P14 单词合集-第14课"),
            item.pageList
        )

        val entry = LocalPlaylistEntry.build(
            item.title, item.pageList, item.videoFileList, item.danmakuFileList, item.cover
        )!!
        assertEquals(4, entry.pageCount())
        assertEquals(File(aidDir, "148810443/video.mp4"), File(entry.videoFiles[0]))
        assertEquals(File(aidDir, "148811402/video.mp4"), File(entry.videoFiles[3]))
    }

    // ==================== 通用外部缓存优化 ====================

    @Test
    fun `标准多 P 父目录无封面时回退借首 P 封面且缺失 quality 文件时回退 meta_qn`() {
        val extRoot = temp.newFolder("std_ext")
        val parent = File(extRoot, "某标准合集").apply { mkdirs() }
        val p1 = File(parent, "第1集").apply { mkdirs() }
        File(p1, "video.mp4").writeBytes(ByteArray(16))
        val p1Cover = File(p1, "cover.webp").apply { writeBytes(ByteArray(8)) }
        VideoMetaManager.saveMeta(p1, VideoMeta().apply {
            aid = 5566L
            cid = 7788L
            qn = 80
        })

        val scan = LocalCacheScanner.scan(extRoot, externalRoot = extRoot.path)
        assertEquals(1, scan.videos.size)
        val item = scan.videos[0]
        assertEquals(p1Cover.absolutePath, item.cover)
        assertEquals(5566L, item.aid)
        assertEquals(listOf("1080P"), item.qualityList)
    }

    // ==================== 缓存页标准化复制导入与去重 ====================

    @Test
    fun `CacheMigrator 将 Orbit 多 P 转换为标准目录结构并保留原目录`() {
        val orbitRoot = temp.newFolder("mig_orbit_src")
        val destRoot = temp.newFolder("mig_orbit_dst")
        val bvDir = File(orbitRoot, "BV1BDk2YCEHF").apply { mkdirs() }
        // Windows 把半角冒号解释为数据流分隔符，目录枚举时看不到四个独立文件。
        val prefix = if (File.separatorChar == '\\') "测试合集：A／" else "测试合集:A／"
        File(bvDir, prefix + "_P1_1001_16.mp4").writeBytes(ByteArray(20))
        File(bvDir, prefix + "_P1_1001_16.mp4.cover.webp").writeText("webp-bytes")
        File(bvDir, prefix + "_P1_1001_16.mp4.danmaku.xml").writeText("<i><chatid>1001</chatid></i>")
        File(bvDir, prefix + "_P2_1002_64.mp4").writeBytes(ByteArray(30))

        val res = CacheMigrator.migrateExternalDir(bvDir, destRoot)
        assertTrue(res.ok)
        assertTrue(res.copiedOnly)
        assertFalse(res.sourceCleaned)
        // 原目录完好保留
        assertTrue(bvDir.isDirectory)
        assertEquals(4, bvDir.list()?.size)

        // 导入后的目录能被本机扫描直接识别为标准多 P 条目
        val imported = res.dest!!
        assertTrue(File(imported, "cover.png").isFile)
        assertTrue(File(imported, ".page_order.json").isFile)
        val localScan = LocalCacheScanner.scan(destRoot)
        assertEquals(1, localScan.videos.size)
        val v = localScan.videos[0]
        assertEquals(listOf("P1", "P2"), v.pageList)
        assertEquals(listOf("360P", "720P"), v.qualityList)
        assertEquals(BvidCodec.bv2av("BV1BDk2YCEHF"), v.aid)
        assertTrue(v.cover.endsWith("cover.png"))
        assertEquals(1001L, VideoMetaManager.readMeta(File(imported, "P1")).cid)
        assertEquals(1002L, VideoMetaManager.readMeta(File(imported, "P2")).cid)
    }

    @Test
    fun `CacheMigrator 将腕上哔哩单 P 转为标准目录且清洗后标题在列表去重不重复`() {
        val wristRoot = temp.newFolder("mig_wrist_src")
        val destRoot = temp.newFolder("mig_wrist_dst")
        val aidDir = File(wristRoot, "123456").apply { mkdirs() }
        val cidDir = File(aidDir, "654321").apply { mkdirs() }
        File(cidDir, "video.mp4").writeBytes(ByteArray(32))
        File(cidDir, "cover.png").writeText("png-bytes")
        File(cidDir, "danmaku.xml").writeText("<i><chatid>654321</chatid></i>")
        File(cidDir, "info.json").writeText(
            """{"video_aid":123456,"video_cid":654321,"video_title":"教程:A/B","is_video_downloading":0}"""
        )

        val res = CacheMigrator.migrateExternalDir(aidDir, destRoot)
        assertTrue(res.ok)
        assertTrue(res.copiedOnly)
        assertTrue(aidDir.isDirectory)

        val migratedDir = res.dest!!
        assertEquals("教程：A／B", migratedDir.name)
        assertTrue(File(migratedDir, "video.mp4").isFile)
        assertTrue(File(migratedDir, "cover.png").isFile)
        assertTrue(File(migratedDir, "danmaku.xml").isFile)
        val meta = VideoMetaManager.readMeta(migratedDir)
        assertEquals(123456L, meta.aid)
        assertEquals(654321L, meta.cid)

        // 模拟缓存页扫本机 + 追加腕上哔哩外部根：尽管原目录保留且标题带半角冒号斜杠，仍必须精准去重只显示 1 条本机条目
        val allVideos = ArrayList<LocalVideo>()
        allVideos.addAll(LocalCacheScanner.scan(destRoot).videos)
        LocalCacheScanRows.appendExternalSources(
            mainRoot = destRoot,
            videoList = allVideos,
            preResolvedExternalRoots = listOf(wristRoot)
        ) { dir, ext, titles ->
            allVideos.addAll(LocalCacheScanner.scan(dir, ext, titles).videos)
        }
        assertEquals(1, allVideos.size)
        assertNull(allVideos[0].externalRoot)
    }

    @Test
    fun `extractCommonTitle 剥离尾部残缺序号引导词`() {
        assertEquals(
            "英语单词合集",
            ExternalCacheMetadataParser.extractCommonTitle(listOf("英语单词合集-第1课", "英语单词合集-第2课"))
        )
        assertEquals(
            "高等数学教程",
            ExternalCacheMetadataParser.extractCommonTitle(listOf("高等数学教程 EP01", "高等数学教程 EP02"))
        )
        assertEquals(
            "实战项目合集",
            ExternalCacheMetadataParser.extractCommonTitle(listOf("实战项目合集 (1)", "实战项目合集 (2)"))
        )
    }
}
