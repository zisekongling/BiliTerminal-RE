package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 锁住 [MultiPageCacheEntry.childNameOf]：下载服务与缓存页**必须用同一个函数**算子目录名。
 *
 * 两边各写一套就会错位：缓存页用 A 名字推算「下过没」，下载服务用 B 名字建目录，结果就是
 * 「明明下过了还让勾」或者重复下一个同名目录（番剧侧的 seasonFolderName 就是为同一个原因抽出来的）。
 */
class MultiPageCacheEntryChildNameTest {

    // Kotlin 字符串里 $ 是模板起始符，格式化占位符必须转义成 \$，否则编译报 Unresolved reference 'd'
    private val fallback = "P%1\$d"

    @Test
    fun `分P名直接用作子目录名`() {
        assertEquals("opening", MultiPageCacheEntry.childNameOf("opening", 0, fallback))
    }

    @Test
    fun `首尾空白会被去掉`() {
        // 目录名带前导空格在文件系统里是合法的，但缓存页显示与判重都会对不上
        assertEquals("opening", MultiPageCacheEntry.childNameOf("  opening ", 0, fallback))
    }

    @Test
    fun `名字为空时按序号兜底`() {
        assertEquals("P1", MultiPageCacheEntry.childNameOf("", 0, fallback))
        assertEquals("P3", MultiPageCacheEntry.childNameOf("", 2, fallback))
    }

    @Test
    fun `只有空白也当空`() {
        assertEquals("P2", MultiPageCacheEntry.childNameOf("   ", 1, fallback))
    }

    @Test
    fun `兜底串没有占位符时原样返回`() {
        // 本地化字符串万一被改成不含 %1$d，也不能把 String.format 的原文漏给用户看
        assertEquals("未命名分P", MultiPageCacheEntry.childNameOf("", 0, "未命名分P"))
    }
}