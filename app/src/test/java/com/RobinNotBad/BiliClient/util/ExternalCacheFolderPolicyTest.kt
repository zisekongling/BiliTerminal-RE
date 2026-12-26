package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalCacheFolderPolicyTest {

    private fun localVideo(title: String, folder: String = "") = LocalVideo().apply {
        this.title = title
        this.folderName = folder
        this.externalRoot = null
        this.externalFolder = ""
    }

    private fun externalVideo(title: String, root: String, origFolder: String = "") = LocalVideo().apply {
        this.title = title
        this.folderName = ""
        this.externalRoot = root
        this.externalFolder = origFolder
    }

    @Test
    fun `开启后将全部外部视频归入单个虚拟文件夹且保留原 externalFolder`() {
        val folders = ArrayList(listOf(VideoFolder("本机夹")))
        val videos = listOf(
            localVideo("本地A", "本机夹"),
            localVideo("本地B", ""),
            externalVideo("外部1", "/ext/a", "原夹1"),
            externalVideo("外部2", "/ext/b", "")
        )

        val added = ExternalCacheFolderPolicy.applyGrouping(folders, videos)

        assertTrue(added)
        assertEquals(listOf("本机夹", "外部视频"), folders.map { it.name })
        assertEquals("本机夹", videos[0].folderName)
        assertEquals("", videos[1].folderName)
        assertEquals("外部视频", videos[2].folderName)
        assertEquals("原夹1", videos[2].externalFolder)
        assertEquals("外部视频", videos[3].folderName)
        assertEquals("", videos[3].externalFolder)
    }

    @Test
    fun `无外部视频时不创建空虚拟文件夹`() {
        val folders = ArrayList(listOf(VideoFolder("本机夹")))
        val videos = listOf(localVideo("本地A", "本机夹"))

        val added = ExternalCacheFolderPolicy.applyGrouping(folders, videos)

        assertFalse(added)
        assertEquals(listOf("本机夹"), folders.map { it.name })
    }

    @Test
    fun `已有同名真实文件夹时直接复用不重复添加`() {
        val folders = ArrayList(listOf(VideoFolder("外部视频")))
        val videos = listOf(externalVideo("外部1", "/ext/a", "原夹"))

        val added = ExternalCacheFolderPolicy.applyGrouping(folders, videos)

        assertFalse(added)
        assertEquals(1, folders.size)
        assertEquals("外部视频", videos[0].folderName)
        assertFalse(
            ExternalCacheFolderPolicy.isVirtualExternalFolder(
                name = "外部视频",
                groupExternalEnabled = true,
                realFolderNames = setOf("外部视频")
            )
        )
    }

    @Test
    fun `虚拟文件夹识别与排序过滤`() {
        val realNames = setOf("学习", "音乐")
        assertTrue(ExternalCacheFolderPolicy.isVirtualExternalFolder("外部视频", true, realNames))
        assertFalse(ExternalCacheFolderPolicy.isVirtualExternalFolder("外部视频", false, realNames))
        assertFalse(ExternalCacheFolderPolicy.isVirtualExternalFolder("学习", true, realNames))

        assertEquals(
            listOf("学习", "音乐"),
            ExternalCacheFolderPolicy.filterPersistableNames(listOf("学习", "外部视频", "音乐"), realNames)
        )
    }

    @Test
    fun `CacheIndexStore 往返序列化并透传虚拟文件夹标记`() {
        val folders = ArrayList(listOf(VideoFolder("本机夹")))
        val videos = listOf(
            localVideo("本地1", "本机夹"),
            externalVideo("外部1", "/ext/a", "原夹")
        )
        val added = ExternalCacheFolderPolicy.applyGrouping(folders, videos)
        assertTrue(added)

        val snap = CacheIndexStore.CacheIndexSnapshot(
            rootPath = "/root",
            signature = 42L,
            cacheVersion = 1L,
            folders = folders,
            videos = videos,
            externalRootPaths = listOf("/ext/a"),
            groupExternal = true,
            virtualExternalFolder = "外部视频"
        )
        val parsed = CacheIndexStore.parseMap(CacheIndexStore.serializeMap(mapOf("/root" to snap)))["/root"]!!
        assertTrue(parsed.groupExternal)
        assertEquals("外部视频", parsed.virtualExternalFolder)

        val rows = CacheIndexStore.deriveFolderRows(parsed)
        assertEquals(2, rows.size)
        assertFalse(rows[0].isVirtual)
        assertEquals("外部视频", rows[1].name)
        assertEquals(1, rows[1].videoCount)
        assertTrue(rows[1].isVirtual)
    }
}
