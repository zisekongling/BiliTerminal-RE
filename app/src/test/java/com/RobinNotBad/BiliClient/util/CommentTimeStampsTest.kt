package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 评论时间戳识别的纯函数测试。
 *
 * 覆盖口径（C5/C6）：两种格式、两种冒号、秒/分越界、超出视频时长、拿不到时长、粘贴边界。
 */
class CommentTimeStampsTest {

    private fun seconds(text: String, durationSec: Int): List<Int> =
        CommentTimeStamps.find(text, durationSec).map { it.seconds }

    @Test
    fun shortFormHalfWidthColon() {
        assertEquals(listOf(83), seconds("前情提要在 1:23 左右", 600))
    }

    @Test
    fun shortFormFullWidthColon() {
        assertEquals(listOf(83), seconds("前情提要在 1：23 左右", 600))
    }

    @Test
    fun longFormCountsAsOneMatch() {
        // 关键的顺序问题：先认长格式，否则 1:02:03 会被认成 02:03
        assertEquals(listOf(3723), seconds("整场 1:02:03 见", 7200))
    }

    @Test
    fun longFormFullWidthColon() {
        assertEquals(listOf(3723), seconds("整场 1：02：03 见", 7200))
    }

    @Test
    fun mixedFormsAreOrderedByPosition() {
        val text = "开头 0:12 中间 1:05:30 结尾"
        val matches = CommentTimeStamps.find(text, 7200)
        assertEquals(listOf(12, 3930), matches.map { it.seconds })
        assertEquals("0:12", text.substring(matches[0].start, matches[0].end))
        assertEquals("1:05:30", text.substring(matches[1].start, matches[1].end))
    }

    @Test
    fun secondsOutOfRangeIsIgnored() {
        assertTrue(seconds("1:60", 600).isEmpty())
    }

    @Test
    fun minutesOutOfRangeInLongFormIsIgnored() {
        // 1:60:00 —— 长格式的分位超过 59，非法
        assertTrue(seconds("1:60:00", 7200).isEmpty())
    }

    @Test
    fun beyondDurationIsIgnored() {
        assertTrue(seconds("5:00 那段", 240).isEmpty())
    }

    @Test
    fun exactlyAtDurationIsAccepted() {
        assertEquals(listOf(300), seconds("5:00 收尾", 300))
    }

    @Test
    fun zeroTimestampIsIgnored() {
        assertTrue(seconds("0:00", 600).isEmpty())
    }

    @Test
    fun unknownDurationDisablesEverything() {
        assertTrue(seconds("1:23", 0).isEmpty())
        assertTrue(seconds("1:23", -1).isEmpty())
    }

    @Test
    fun doesNotSliceDigitsFromLongerNumber() {
        // 1234:56 不是合法的 mm:ss——不许截出 234:56
        assertTrue(seconds("1234:56", 999_999).isEmpty())
    }

    @Test
    fun doesNotMatchInsideThreePartStamp() {
        // 12:34:56:78 多了一段，不该被认成 12:34:56
        assertTrue(seconds("12:34:56:78", 999_999).isEmpty())
    }

    @Test
    fun longVideoMinutesMayExceedFiftyNine() {
        assertEquals(listOf(6030), seconds("100:30 处", 6100))
    }

    @Test
    fun plainTextHasNoMatch() {
        assertTrue(seconds("这个视频真好看", 600).isEmpty())
    }

    /**
     * 回归守卫：两条正则的字面量里都不许出现 `[:`（先 `[` 后 `:`）。
     *
     * ART 上的 `java.util.regex` 是 ICU 实现，会把 `[:` 当成 POSIX 字符组（`[[:alpha:]]`）或
     * Unicode 属性的开头，后面只要还有 `:]` 就抛 `PatternSyntaxException: Incorrect Unicode property`。
     * 这一抛在真机上等于整个评论列表崩（CommentTimeStamps 变 erroneous 类 → NoClassDefFoundError），
     * 而 JVM 接受这种写法，功能测试一条都抓不到，所以只能直接盯字面量。
     * 原因详见 CommentTimeStamps.COLON 的注释。
     */
    @Test
    fun regexTextsNeverContainPosixClassPrefix() {
        val patterns = listOf(CommentTimeStamps.LONG_PATTERN, CommentTimeStamps.SHORT_PATTERN)
        for (pattern in patterns) {
            assertFalse("正则里出现 `[:`，Android 上会被当成 POSIX 字符组：$pattern", pattern.contains("[:"))
        }
    }
}
