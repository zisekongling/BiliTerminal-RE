package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 「推荐屏蔽词」名单单测：增删、忽略大小写去重、长度截断、上限、坏数据（反馈 #467）。 */
class BlockedKeywordStoreTest {

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
        BlockedKeywordStore.clear()
    }

    @After
    fun tearDown() {
        BlockedKeywordStore.clear()
        SharedPreferencesUtil.sharedPreferences = null
    }

    @Test
    fun add_thenRemove_ignoringCase() {
        assertTrue("首尾空白要去掉", BlockedKeywordStore.add(" 剧透 "))
        assertEquals(listOf("剧透"), BlockedKeywordStore.list())
        assertFalse("同一个词再加一次返回 false", BlockedKeywordStore.add("剧透"))

        assertTrue(BlockedKeywordStore.add("abc"))
        assertFalse("大小写不同也算同一个词", BlockedKeywordStore.add("ABC"))
        assertEquals(2, BlockedKeywordStore.list().size)

        assertTrue(BlockedKeywordStore.remove("ABC"))
        assertFalse("再删一次没有可删的", BlockedKeywordStore.remove("abc"))
        assertEquals(listOf("剧透"), BlockedKeywordStore.list())
    }

    @Test
    fun add_ignoresBlank() {
        assertFalse(BlockedKeywordStore.add(null))
        assertFalse(BlockedKeywordStore.add(""))
        assertFalse(BlockedKeywordStore.add("   "))
        assertTrue("空内容不该写进名单", BlockedKeywordStore.list().isEmpty())
    }

    @Test
    fun add_truncatesToMaxLength() {
        val long = "一二三四五六七八九十".repeat(3)
        assertTrue(BlockedKeywordStore.add(long))
        val stored = BlockedKeywordStore.list()[0]
        assertEquals(BlockedKeywordStore.MAX_LENGTH, stored.length)
        assertTrue("存的是前缀，不是别的截法", long.startsWith(stored))
    }

    @Test
    fun add_capsAtMaxDroppingOldest() {
        for (i in 1..(BlockedKeywordStore.MAX + 2)) {
            BlockedKeywordStore.add("w$i")
        }
        val list = BlockedKeywordStore.list()
        assertEquals(BlockedKeywordStore.MAX, list.size)
        assertEquals("最早的被挤掉", "w3", list.first())
        assertEquals("新加的在最后", "w" + (BlockedKeywordStore.MAX + 2), list.last())
    }

    @Test
    fun encodeDecode_roundTripAndBadData() {
        val raw = BlockedKeywordStore.encode(listOf("a", "  b ", "", "c"))
        assertEquals(listOf("a", "b", "c"), BlockedKeywordStore.decode(raw))
        assertTrue(BlockedKeywordStore.decode(null).isEmpty())
        assertTrue(BlockedKeywordStore.decode("").isEmpty())
        assertTrue(BlockedKeywordStore.decode("{oops").isEmpty())
        assertEquals(
            "解出来的重复项按忽略大小写去重、逐条去空白",
            listOf("a", "b"),
            BlockedKeywordStore.decode("[\"a\",\"A\",\" b \"]")
        )
        assertEquals("空列表编码成空数组，不是 null", "[]", BlockedKeywordStore.encode(null))
    }

    @Test
    fun clear_emptiesList() {
        BlockedKeywordStore.add("a")
        BlockedKeywordStore.clear()
        assertTrue(BlockedKeywordStore.list().isEmpty())
    }
}
