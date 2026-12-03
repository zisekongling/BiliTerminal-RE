package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * [IncomingMediaResolver] 纯函数部分的单测：标题怎么起、临时文件扩展名怎么取、
 * 空间够不够、哪些旧临时文件该删。碰 ContentResolver 的 [IncomingMediaResolver.resolve]
 * 不在这里测（需要 Android 运行时，走真机 L1）。
 */
class IncomingMediaResolverTest {

    @Test
    fun `标题用显示名并去掉扩展名`() {
        assertEquals("鬼灭之刃 柱训练篇", IncomingMediaResolver.titleOf("鬼灭之刃 柱训练篇.mp4", "video.mp4"))
    }

    @Test
    fun `显示名为空时退回路径里的文件名`() {
        assertEquals("movie", IncomingMediaResolver.titleOf(null, "movie.mkv"))
        assertEquals("movie", IncomingMediaResolver.titleOf("   ", "movie.mkv"))
    }

    @Test
    fun `没有文件名时返回空串交给调用方兜底`() {
        assertEquals("", IncomingMediaResolver.titleOf(null, null))
        assertEquals("", IncomingMediaResolver.titleOf("", ""))
    }

    @Test
    fun `隐藏文件的点不算扩展名分隔`() {
        assertEquals(".nomedia", IncomingMediaResolver.titleOf(".nomedia", null))
    }

    @Test
    fun `扩展名取小写`() {
        assertEquals("mp4", IncomingMediaResolver.extensionOf("A.MP4"))
        assertEquals("mkv", IncomingMediaResolver.extensionOf("片子.mkv"))
        assertEquals("", IncomingMediaResolver.extensionOf("没有扩展名"))
        assertEquals("", IncomingMediaResolver.extensionOf("结尾有点."))
        assertEquals("", IncomingMediaResolver.extensionOf(null))
    }

    @Test
    fun `异常扩展名不拿来命名临时文件`() {
        assertEquals("", IncomingMediaResolver.extensionOf("a.abcdefg"))
        assertEquals("", IncomingMediaResolver.extensionOf("a.m p4"))
    }

    @Test
    fun `空间判据留足余量`() {
        val size = 100L * 1024 * 1024
        val reserve = IncomingMediaResolver.SPACE_RESERVE_BYTES
        assertTrue(IncomingMediaResolver.enoughSpace(size, size + reserve))
        assertFalse(IncomingMediaResolver.enoughSpace(size, size + reserve - 1))
        // 大小未知时不拦：宁可直接试复制，也不因为查不到 SIZE 就不让播
        assertTrue(IncomingMediaResolver.enoughSpace(0, 0))
    }

    @Test
    fun `只清理超过保留时长的临时文件`() {
        // 必须是真实存在的文件：不存在的 File 改不了 lastModified，时间恒为 0，会全被当成过期
        val dir = java.nio.file.Files.createTempDirectory("incoming-test").toFile()
        try {
            val now = System.currentTimeMillis()
            val ttl = 60_000L
            val fresh = File(dir, "fresh.mp4").apply { writeText("x") }.apply { setLastModified(now - 1_000) }
            val stale = File(dir, "stale.mp4").apply { writeText("x") }.apply { setLastModified(now - 600_000) }
            val picked = IncomingMediaResolver.staleFiles(listOf(fresh, stale), now, ttl)
            assertEquals(listOf(stale), picked)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------------- 导出入口的隔离判据（审查报告 H1） ----------------

    @Test
    fun `自己的 Provider 地址不受理`() {
        // 普通版与共存版各有自己的 applicationId，两个 Provider 都要认出来
        assertTrue(IncomingMediaResolver.isOwnAuthority("com.example.app.FileProvider", "com.example.app"))
        assertTrue(IncomingMediaResolver.isOwnAuthority("com.example.app.LocalFileProvider", "com.example.app"))
        assertTrue(IncomingMediaResolver.isOwnAuthority("com.example.app.coexist.FileProvider", "com.example.app.coexist"))
        // 别的应用的 Provider 照收
        assertFalse(IncomingMediaResolver.isOwnAuthority("com.other.app.FileProvider", "com.example.app"))
        assertFalse(IncomingMediaResolver.isOwnAuthority(null, "com.example.app"))
        assertFalse(IncomingMediaResolver.isOwnAuthority("com.example.app.FileProvider", null))
    }

    @Test
    fun `私有数据目录里的文件不受理但缓存目录放行`() {
        val data = "/data/user/0/com.example.app"
        val cache = "$data/cache"
        assertTrue(IncomingMediaResolver.isPrivateDataPath("$data/shared_prefs/account.xml", data, cache))
        assertTrue(IncomingMediaResolver.isPrivateDataPath("$data/files/secret.mp4", data, cache))
        // 缓存目录正是我们自己复制临时视频的地方，必须放行
        assertFalse(IncomingMediaResolver.isPrivateDataPath("$cache/incoming_video/a.mp4", data, cache))
        // 外部存储上的普通视频照收
        assertFalse(IncomingMediaResolver.isPrivateDataPath("/storage/emulated/0/Movies/a.mp4", data, cache))
        // 前缀相同的兄弟目录不能误判成私有目录
        assertFalse(IncomingMediaResolver.isPrivateDataPath("/data/user/0/com.example.app2/files/a.mp4", data, cache))
        // 判据不能依赖宿主机分隔符：单测跑在 Windows 的 JVM 上，File.separator 是反斜杠
        assertTrue(
            IncomingMediaResolver.isPrivateDataPath(
                "C:\\data\\pkg\\files\\a.mp4", "C:\\data\\pkg", "C:\\data\\pkg\\cache"
            )
        )
        // 路径信息缺失时不拦：判据只用来收紧，不该把正常文件也挡掉
        assertFalse(IncomingMediaResolver.isPrivateDataPath(null, data, cache))
        assertFalse(IncomingMediaResolver.isPrivateDataPath("$data/files/a.mp4", null, cache))
    }

    @Test
    fun `复制上限拦住超大文件`() {
        assertTrue(IncomingMediaResolver.withinCopyLimit(0))
        assertTrue(IncomingMediaResolver.withinCopyLimit(IncomingMediaResolver.MAX_COPY_BYTES))
        assertFalse(IncomingMediaResolver.withinCopyLimit(IncomingMediaResolver.MAX_COPY_BYTES + 1))
    }
}
