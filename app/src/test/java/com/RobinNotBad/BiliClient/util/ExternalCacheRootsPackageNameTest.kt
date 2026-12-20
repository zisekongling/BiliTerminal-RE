package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `Android/media/<名字>` 的包名形态判定（缓存页崩溃防御）。
 *
 * 背景：`File.list()` 底层 `UnixFileSystem.list0` 用 `NewStringUTF` 转文件名，遇到非 UTF-8
 * 字节时 ART 直接 abort 进程（fail-fast，`try/catch` 接不住）。而 `Android/media` 下确实
 * 可能出现这种目录（别的 App 用 native 写的、老 GBK 工具经 MTP 拷的），一旦被当成候选缓存根
 * 去 list，缓存页就会**永久崩溃**。
 *
 * 所以这条判据的第一职责是「挡掉非法名字」，第二职责才是「别误伤真实包名」——两边都要钉住。
 */
class ExternalCacheRootsPackageNameTest {

    @Test
    fun 本仓库与常见分叉包名都算合法() {
        assertTrue(ExternalCacheRoots.looksLikePackageDir("com.RobinNotBad.BiliClient"))
        // 共存版：本仓库自己的 coexist flavor
        assertTrue(ExternalCacheRoots.looksLikePackageDir("com.RobinNotBad.BiliClient.re"))
        // 上游原作
        assertTrue(ExternalCacheRoots.looksLikePackageDir("tv.danmaku.bili"))
        // 下划线在 Java 包名里合法
        assertTrue(ExternalCacheRoots.looksLikePackageDir("com.foo_bar.Baz"))
    }

    @Test
    fun 没有点的目录不算包名() {
        // 实测踩到的那个：为了腾出缓存根把目录挪开，名字不含点
        assertFalse(ExternalCacheRoots.looksLikePackageDir("rebili_old"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("Pictures"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("DCIM"))
    }

    @Test
    fun 中文目录名不算包名() {
        // 不能用 Char.isLetterOrDigit() 的判据——它对中文返回 true，这个防御就形同虚设
        assertFalse(ExternalCacheRoots.looksLikePackageDir("弹幕满天飞是什么体验"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("视频缓存"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("com.中文.Bar"))
    }

    @Test
    fun 非UTF8字节解出来的名字不算包名() {
        // 模拟 GBK 字节按 ISO-8859-1 解出来的字符串（真机上 list() 会直接 abort，
        // 单测只能走到这里；重点是它必须被判成非法）
        val gbkAsLatin1 = String(
            byteArrayOf(
                0xB5.toByte(), 0xAF.toByte(), 0xC4.toByte(), 0xBB.toByte(),
                0xC2.toByte(), 0xFA.toByte()
            ),
            Charsets.ISO_8859_1
        )
        assertFalse(ExternalCacheRoots.looksLikePackageDir(gbkAsLatin1))
    }

    @Test
    fun 首字符必须是字母() {
        assertFalse(ExternalCacheRoots.looksLikePackageDir(".hidden"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("1com.foo"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("_com.foo"))
    }

    @Test
    fun 连续点与纯点都不算包名() {
        assertFalse(ExternalCacheRoots.looksLikePackageDir("com..foo"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("com.foo.."))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("..."))
    }

    @Test
    fun 空值与超长名返回false() {
        assertFalse(ExternalCacheRoots.looksLikePackageDir(null))
        assertFalse(ExternalCacheRoots.looksLikePackageDir(""))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("com." + "a".repeat(200)))
    }

    @Test
    fun 含空格或其他符号不算包名() {
        assertFalse(ExternalCacheRoots.looksLikePackageDir("com.foo Bar"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("com.foo-Bar"))
        assertFalse(ExternalCacheRoots.looksLikePackageDir("com/foo"))
    }
}
