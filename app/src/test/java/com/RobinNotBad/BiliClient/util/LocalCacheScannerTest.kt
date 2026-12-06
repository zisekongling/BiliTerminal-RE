package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 反馈 #211：夹页白名单与全量恢复的边界。 */
class LocalCacheScannerTest {

    @Test
    fun `空白名单不检查任何根目录子项`() {
        assertFalse(LocalCacheScanner.shouldInspectEntry("任意目录", emptySet()))
    }

    @Test
    fun `非空白名单只检查命中目录`() {
        val titles = setOf("属于本夹")

        assertTrue(LocalCacheScanner.shouldInspectEntry("属于本夹", titles))
        assertFalse(LocalCacheScanner.shouldInspectEntry("别的夹", titles))
    }

    @Test
    fun `白名单按磁盘目录名规则清洗后比较`() {
        assertTrue(LocalCacheScanner.shouldInspectEntry("a／b", setOf("a／b")))
    }

    @Test
    fun `无限定扫描保持读取全部子项`() {
        assertTrue(LocalCacheScanner.shouldInspectEntry("任意目录", null))
    }

    @Test
    fun `合法空夹扫描为空也不触发全量恢复`() {
        assertFalse(LocalCacheScanner.shouldRecoverFull(emptySet(), 0))
    }

    @Test
    fun `已知非空夹扫描为空时保留全量恢复`() {
        assertTrue(LocalCacheScanner.shouldRecoverFull(setOf("旧缓存"), 0))
    }

    @Test
    fun `已有结果或索引不可用时不重复全量恢复`() {
        assertFalse(LocalCacheScanner.shouldRecoverFull(setOf("旧缓存"), 1))
        assertFalse(LocalCacheScanner.shouldRecoverFull(null, 0))
    }
}
