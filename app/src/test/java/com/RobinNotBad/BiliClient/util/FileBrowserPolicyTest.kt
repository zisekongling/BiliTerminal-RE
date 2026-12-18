package com.RobinNotBad.BiliClient.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 锁住 [FileBrowserPolicy] 的四件事：扩展名与类型（决定图标和能不能点开）、
 * 选择模式的过滤口径、列表顺序（第2集要排在 第10集 前面）、体积文案。
 *
 * 全是纯逻辑，直接用真实临时文件测：只有 kindOf / sortFiles 会 stat 目录，
 * 这两处故意不 mock，免得测的是假文件系统。
 */
class FileBrowserPolicyTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("fbp-test").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    // ---------- extensionOf ----------

    @Test
    fun `扩展名统一小写`() {
        assertEquals("mp4", FileBrowserPolicy.extensionOf("VID_20260101.MP4"))
        assertEquals("ttf", FileBrowserPolicy.extensionOf("汉仪.ttf"))
    }

    @Test
    fun `没有扩展名的情况一律空串`() {
        assertEquals("", FileBrowserPolicy.extensionOf("README"))
        assertEquals("", FileBrowserPolicy.extensionOf("a."))
        // 点开头的是隐藏文件（.nomedia），不是「扩展名 nomedia」
        assertEquals("", FileBrowserPolicy.extensionOf(".nomedia"))
        assertEquals("", FileBrowserPolicy.extensionOf(""))
    }

    // ---------- kindByExtension ----------

    @Test
    fun `四类媒体与字体按扩展名归类`() {
        assertEquals(FileBrowserPolicy.Kind.FONT, FileBrowserPolicy.kindByExtension("思源黑体.otf"))
        assertEquals(FileBrowserPolicy.Kind.FONT, FileBrowserPolicy.kindByExtension("font_collection.ttc"))
        assertEquals(FileBrowserPolicy.Kind.VIDEO, FileBrowserPolicy.kindByExtension("第01集.mkv"))
        assertEquals(FileBrowserPolicy.Kind.AUDIO, FileBrowserPolicy.kindByExtension("track.flac"))
        assertEquals(FileBrowserPolicy.Kind.IMAGE, FileBrowserPolicy.kindByExtension("封面.WebP"))
        assertEquals(FileBrowserPolicy.Kind.OTHER, FileBrowserPolicy.kindByExtension("download.apk"))
        assertEquals(FileBrowserPolicy.Kind.OTHER, FileBrowserPolicy.kindByExtension("noext"))
    }

    // ---------- kindOf ----------

    @Test
    fun `目录优先于扩展名`() {
        val dir = File(root, "看起来像视频.mp4")
        assertTrue(dir.mkdirs())
        assertEquals(FileBrowserPolicy.Kind.DIRECTORY, FileBrowserPolicy.kindOf(dir))

        val file = File(root, "真视频.mp4")
        file.writeText("x")
        assertEquals(FileBrowserPolicy.Kind.VIDEO, FileBrowserPolicy.kindOf(file))
    }

    // ---------- matches ----------

    @Test
    fun `浏览模式什么都收`() {
        FileBrowserPolicy.Kind.entries.forEach { kind ->
            assertTrue(kind.name, FileBrowserPolicy.matches(kind, FileBrowserPolicy.Filter.ANY))
        }
    }

    @Test
    fun `字体选择模式只收字体`() {
        assertTrue(FileBrowserPolicy.matches(FileBrowserPolicy.Kind.FONT, FileBrowserPolicy.Filter.FONT))
        listOf(
            FileBrowserPolicy.Kind.DIRECTORY,
            FileBrowserPolicy.Kind.VIDEO,
            FileBrowserPolicy.Kind.AUDIO,
            FileBrowserPolicy.Kind.IMAGE,
            FileBrowserPolicy.Kind.OTHER
        ).forEach { kind ->
            assertFalse(kind.name, FileBrowserPolicy.matches(kind, FileBrowserPolicy.Filter.FONT))
        }
    }

    @Test
    fun `媒体选择模式收视频音频图片`() {
        listOf(
            FileBrowserPolicy.Kind.VIDEO,
            FileBrowserPolicy.Kind.AUDIO,
            FileBrowserPolicy.Kind.IMAGE
        ).forEach { kind ->
            assertTrue(kind.name, FileBrowserPolicy.matches(kind, FileBrowserPolicy.Filter.MEDIA))
        }
        listOf(
            FileBrowserPolicy.Kind.DIRECTORY,
            FileBrowserPolicy.Kind.FONT,
            FileBrowserPolicy.Kind.OTHER
        ).forEach { kind ->
            assertFalse(kind.name, FileBrowserPolicy.matches(kind, FileBrowserPolicy.Filter.MEDIA))
        }
    }

    @Test
    fun `theme picker only offers complete rebtheme package names`() {
        val filter = FileBrowserPolicy.Filter.THEME_PACKAGE
        val packageKind = FileBrowserPolicy.kindByExtension("海盐.REBTHEME")
        assertTrue(FileBrowserPolicy.matches(packageKind, filter))
        assertFalse(FileBrowserPolicy.matches(packageKind, FileBrowserPolicy.Filter.MEDIA))
        assertFalse(FileBrowserPolicy.matches(packageKind, FileBrowserPolicy.Filter.FONT))
        for (name in listOf("海盐.rebtheme.zip", "海盐.rebtheme.bak", ".rebtheme", "海盐.png")) {
            assertFalse(name, FileBrowserPolicy.matches(FileBrowserPolicy.kindByExtension(name), filter))
        }
        FileBrowserPolicy.Kind.entries.filter { it != packageKind }.forEach {
            assertFalse(it.name, FileBrowserPolicy.matches(it, filter))
        }
    }

    // ---------- isHidden ----------

    @Test
    fun `点开头才算隐藏`() {
        assertTrue(FileBrowserPolicy.isHidden(File(root, ".BD_SAPI_CACHE")))
        assertTrue(FileBrowserPolicy.isHidden(File(root, ".nomedia")))
        assertFalse(FileBrowserPolicy.isHidden(File(root, "Movies")))
        assertFalse(FileBrowserPolicy.isHidden(File(root, "第01集.mp4")))
    }

    // ---------- naturalCompare ----------

    @Test
    fun `数字段按数值比`() {
        assertTrue(FileBrowserPolicy.naturalCompare("第2集.mp4", "第10集.mp4") < 0)
        assertTrue(FileBrowserPolicy.naturalCompare("第10集.mp4", "第2集.mp4") > 0)
        assertTrue(FileBrowserPolicy.naturalCompare("10", "9") > 0)
        // 前导零不改变大小：01 与 1 等价
        assertEquals(0, FileBrowserPolicy.naturalCompare("1", "01"))
    }

    @Test
    fun `字母比较忽略大小写，长度短的在前面`() {
        assertEquals(0, FileBrowserPolicy.naturalCompare("Movie", "movie"))
        assertTrue(FileBrowserPolicy.naturalCompare("abc", "abcd") < 0)
        assertEquals(0, FileBrowserPolicy.naturalCompare("same", "same"))
    }

    // ---------- sortFiles ----------

    @Test
    fun `目录在前文件在后且各自按自然序`() {
        val dir10 = File(root, "第10集").apply { mkdirs() }
        val dir2 = File(root, "第2集").apply { mkdirs() }
        val file10 = File(root, "第10集.mp4").apply { writeText("x") }
        val file2 = File(root, "第2集.mp4").apply { writeText("x") }
        val fileA = File(root, "Apple.mp3").apply { writeText("x") }

        val sorted = FileBrowserPolicy.sortFiles(listOf(file10, file2, dir10, fileA, dir2))
        assertEquals(
            listOf("第2集", "第10集", "Apple.mp3", "第2集.mp4", "第10集.mp4"),
            sorted.map { it.name }
        )
    }

    @Test
    fun `空目录不炸`() {
        assertTrue(FileBrowserPolicy.sortFiles(emptyList()).isEmpty())
    }

    // ---------- formatSize ----------

    @Test
    fun `体积文案逐档进位并去掉多余的零`() {
        assertEquals("0 B", FileBrowserPolicy.formatSize(0))
        assertEquals("1023 B", FileBrowserPolicy.formatSize(1023))
        assertEquals("1 KB", FileBrowserPolicy.formatSize(1024))
        assertEquals("1.5 KB", FileBrowserPolicy.formatSize(1536))
        assertEquals("1 MB", FileBrowserPolicy.formatSize(1024L * 1024))
        assertEquals("2.5 MB", FileBrowserPolicy.formatSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1 GB", FileBrowserPolicy.formatSize(1024L * 1024 * 1024))
    }

    @Test
    fun `取不到大小时返回空串`() {
        assertEquals("", FileBrowserPolicy.formatSize(-1))
    }

    // ---------- existingDir（选目录模式的首屏落点） ----------

    @Test
    fun `空路径与相对路径都不认`() {
        assertNull(FileBrowserPolicy.existingDir(null))
        assertNull(FileBrowserPolicy.existingDir(""))
        assertNull(FileBrowserPolicy.existingDir("   "))
        // 历史上这两项允许手写，写成 "Download" 这种相对串就该回默认位置
        assertNull(FileBrowserPolicy.existingDir("Download"))
        assertNull(FileBrowserPolicy.existingDir("./video"))
    }

    @Test
    fun `存在的目录才算数`() {
        val dir = File(this.root, "video").apply { mkdirs() }
        assertEquals(dir, FileBrowserPolicy.existingDir(dir.absolutePath))
        // 前后空白由它自己 trim 掉
        assertEquals(dir, FileBrowserPolicy.existingDir("  " + dir.absolutePath + "  "))

        // 文件不是目录，不认
        val file = File(this.root, "a.mp4").apply { writeText("x") }
        assertNull(FileBrowserPolicy.existingDir(file.absolutePath))
        // 不存在的路径不认，交给调用方兜底
        assertNull(FileBrowserPolicy.existingDir(File(this.root, "not-there").absolutePath))
    }
}
