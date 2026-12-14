package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickPhraseStoreTest {

    @Test
    fun parseNullOrBrokenReturnsDefaults() {
        assertEquals(QuickPhrasePolicy.DEFAULT_PHRASES, QuickPhrasePolicy.parse(null))
        assertEquals(QuickPhrasePolicy.DEFAULT_PHRASES, QuickPhrasePolicy.parse("not-json"))
    }

    @Test
    fun parseEmptyArrayRespectsUserClear() {
        assertTrue(QuickPhrasePolicy.parse("[]").isEmpty())
    }

    @Test
    fun addRejectsBlankDuplicateAndOverLimit() {
        val base = listOf("a", "b")
        assertEquals(QuickPhrasePolicy.AddStatus.EMPTY, QuickPhrasePolicy.add(base, "   ").status)
        assertEquals(QuickPhrasePolicy.AddStatus.DUPLICATE, QuickPhrasePolicy.add(base, " a ").status)

        val added = QuickPhrasePolicy.add(base, "  新短语  ")
        assertEquals(QuickPhrasePolicy.AddStatus.ADDED, added.status)
        assertEquals(listOf("a", "b", "新短语"), added.phrases)

        val full = (1..QuickPhrasePolicy.MAX_COUNT).map { "p$it" }
        assertEquals(QuickPhrasePolicy.AddStatus.LIMIT_REACHED, QuickPhrasePolicy.add(full, "extra").status)
    }

    @Test
    fun addTruncatesOverMaxLength() {
        val longText = "一".repeat(QuickPhrasePolicy.MAX_LENGTH + 10)
        val res = QuickPhrasePolicy.add(emptyList(), longText)
        assertEquals(QuickPhrasePolicy.AddStatus.ADDED, res.status)
        assertEquals(QuickPhrasePolicy.MAX_LENGTH, res.phrases.single().length)
    }

    @Test
    fun removeAtHandlesValidAndOutOfBounds() {
        val list = listOf("一", "二", "三")
        assertEquals(listOf("一", "三"), QuickPhrasePolicy.removeAt(list, 1))
        assertEquals(list, QuickPhrasePolicy.removeAt(list, -1))
        assertEquals(list, QuickPhrasePolicy.removeAt(list, 5))
    }

    @Test
    fun encodeAndParseRoundTripDeduplicates() {
        val encoded = QuickPhrasePolicy.encode(listOf("666", " 666 ", "", "好耶"))
        assertEquals(listOf("666", "好耶"), QuickPhrasePolicy.parse(encoded))
    }

    @Test
    fun fitForLimitCapsLongDanmakuPhrase() {
        assertEquals("12345", QuickPhrasePolicy.fitForLimit("1234567890", 5))
        assertEquals("短", QuickPhrasePolicy.fitForLimit("短", 20))
        assertEquals("", QuickPhrasePolicy.fitForLimit("abc", 0))
    }
}
