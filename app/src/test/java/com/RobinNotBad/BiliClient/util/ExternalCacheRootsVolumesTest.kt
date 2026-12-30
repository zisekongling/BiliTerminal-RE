package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.activity.video.local.LocalCacheScanRows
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
    fun 本机降级目录不应再作为外部合集且同级真实条目应保留() {
        val volume = tempFolder.newFolder("primary_data_mixed")
        val files = File(volume, "Android/data/com.example.app/files")
        val main = File(files, "video")
        for (dir in listOf(File(main, "Local"), File(files, "Other"))) {
            assertTrue(dir.mkdirs())
            File(dir, "video.mp4").writeBytes(ByteArray(8))
        }
        val rows = LocalCacheScanner.scan(main).videos.toMutableList()
        val roots = ExternalCacheRoots.candidateRootsIn(listOf(volume), main, allowAppData = true)
        LocalCacheScanRows.appendExternalSources(main, rows, preResolvedExternalRoots = roots) { dir, ext, titles ->
            rows.addAll(LocalCacheScanner.scan(dir, ext, titles).videos)
        }
        assertEquals(listOf("Local", "Other"), rows.map { it.title }.sorted())
        assertTrue(rows.single { it.title == "Local" }.externalRoot.isNullOrEmpty())
        assertEquals(files.path, rows.single { it.title == "Other" }.externalRoot)

        // 文件夹页已有白名单时，不能因排除本机根而重新放开同级的其他条目。
        val filtered = LocalCacheScanner.scan(main).videos.toMutableList()
        LocalCacheScanRows.appendExternalSources(main, filtered, setOf("video"), roots) { dir, ext, titles ->
            filtered.addAll(LocalCacheScanner.scan(dir, ext, titles).videos)
        }
        assertEquals(listOf("Local"), filtered.map { it.title })
    }

    @Test
    fun 本机根内的容器不能成为外部根但同名前缀的包和其他卷不受影响() {
        val primary = tempFolder.newFolder("primary_media")
        val second = tempFolder.newFolder("secondary_media")
        val main = File(primary, "Android/media/com.example.app")
        val sibling = File(primary, "Android/media/com.example.app.re/video")
        val otherVolume = File(second, "Android/media/com.example.app/video")
        listOf(File(main, "video"), sibling, otherVolume).forEach { assertTrue(it.mkdirs()) }
        val roots = ExternalCacheRoots.candidateRootsIn(listOf(primary, second), File(main, "."), false)
        assertEquals(setOf(sibling, otherVolume), roots.toSet())
    }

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
