package com.RobinNotBad.BiliClient.util

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * [ExternalCacheRoots.candidateRootsIn] 的多存储卷枚举单测。
 *
 * 覆盖主卷 + 外置 SD 卡并存、嵌套子目录展开、exclude 只排除对应卷的本机根、
 * 重复/别名卷去重、以及无全盘权限时跳过所有卷的 `Android/data`。
 */
class ExternalCacheRootsVolumesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun 主卷与外置卷上的media目录都会被扫描到且只排除本机根() {
        val primary = tempFolder.newFolder("primary")
        val sdCard = tempFolder.newFolder("sdcard_5C00")

        val ownRoot = File(primary, "Android/media/com.RobinNotBad.BiliClient").apply { mkdirs() }
        val primaryOther = File(primary, "Android/media/com.RobinNotBad.BiliClient.re").apply { mkdirs() }
        val sdSamePkg = File(sdCard, "Android/media/com.RobinNotBad.BiliClient").apply { mkdirs() }
        val sdNested = File(sdCard, "Android/media/org.other.client/video").apply { mkdirs() }

        val roots = ExternalCacheRoots.candidateRootsIn(
            volumes = listOf(primary, sdCard),
            exclude = ownRoot,
            allowAppData = false
        ).map { it.canonicalPath }.toSet()

        assertFalse(roots.contains(ownRoot.canonicalPath))
        assertTrue(roots.contains(primaryOther.canonicalPath))
        assertTrue(roots.contains(sdSamePkg.canonicalPath))
        assertTrue(roots.contains(sdNested.canonicalPath))
        assertEquals(3, roots.size)
    }

    @Test
    fun 重复传入同一卷时按规范路径去重() {
        val volume = tempFolder.newFolder("vol")
        val other = File(volume, "Android/media/com.foo.bar").apply { mkdirs() }
        val sameViaDot = File(volume, ".")

        val roots = ExternalCacheRoots.candidateRootsIn(
            volumes = listOf(volume, sameViaDot),
            exclude = null,
            allowAppData = false
        ).map { it.canonicalPath }

        assertEquals(listOf(other.canonicalPath), roots)
    }

    @Test
    fun 无全盘权限时跳过所有卷的data目录_有权限时全部扫描() {
        val primary = tempFolder.newFolder("primary_data")
        val sdCard = tempFolder.newFolder("sd_data")

        val primaryData = File(primary, "Android/data/com.other.a/files/video").apply { mkdirs() }
        val sdData = File(sdCard, "Android/data/com.other.b/files").apply { mkdirs() }

        val denied = ExternalCacheRoots.candidateRootsIn(
            volumes = listOf(primary, sdCard),
            exclude = null,
            allowAppData = false
        )
        assertTrue(denied.isEmpty())

        val primaryDataFiles = File(primary, "Android/data/com.other.a/files")
        val allowed = ExternalCacheRoots.candidateRootsIn(
            volumes = listOf(primary, sdCard),
            exclude = null,
            allowAppData = true
        ).map { it.canonicalPath }.toSet()
        assertEquals(setOf(primaryDataFiles.canonicalPath, primaryData.canonicalPath, sdData.canonicalPath), allowed)
    }

    @Test
    fun 不存在或非法包名目录会被跳过() {
        val missing = File(tempFolder.root, "not_mounted_sd")
        val sdCard = tempFolder.newFolder("sd_invalid")
        File(sdCard, "Android/media/not_a_package").mkdirs()
        val valid = File(sdCard, "Android/media/com.valid.pkg").apply { mkdirs() }

        val roots = ExternalCacheRoots.candidateRootsIn(
            volumes = listOf(missing, sdCard),
            exclude = null,
            allowAppData = false
        ).map { it.canonicalPath }

        assertEquals(listOf(valid.canonicalPath), roots)
    }
}
