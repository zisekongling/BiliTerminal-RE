package com.RobinNotBad.BiliClient.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [DurationText] 的单测：覆盖五种接口口径（数值秒 / `"MM:SS"` / `duration_text` / `length` /
 * APP feed 的 `player_args.duration` 与角标文案）与各种残缺输入。
 */
class DurationTextTest {

    @Test
    fun playerPadsHoursWithoutChangingBadges() {
        assertEquals("00:00", StringUtil.toTime(0))
        assertEquals("59:59", StringUtil.toTime(3599))
        assertEquals("01:02:03", StringUtil.toTime(3723))
        assertEquals("1:02:03", DurationText.format(3723))
        assertEquals("10:00:00", StringUtil.toTime(36000))
        assertEquals("100:00:00", StringUtil.toTime(360000))
    }

    @Test
    fun missingAndNullFieldsFallThrough() {
        assertEquals(65L, DurationText.secondsOf(JSONObject("""{"duration":null,"length":"1:05"}""")))
        assertEquals(0L, DurationText.secondsOf(JSONObject()))
    }

    @Test
    fun playPositionKeepsZeroAndTruncatesMilliseconds() {
        assertEquals("00:00", TimeUtil.formatPlayPosition(Long.MIN_VALUE))
        assertEquals("00:00", TimeUtil.formatPlayPosition(999L))
        assertEquals("00:01", TimeUtil.formatPlayPosition(1000L))
        assertEquals("59:59", TimeUtil.formatPlayPosition(3_599_999L))
        assertEquals("1:00:00", TimeUtil.formatPlayPosition(3_600_000L))
        assertEquals("100:09:10", DurationText.format(360_550L))
    }

    @Test
    fun secondsOf_readsNumericSeconds() {
        // 热门 / 排行 / 推荐这一批：duration 是数值秒
        assertEquals(754L, DurationText.secondsOf(JSONObject("""{"duration":754}""")))
    }

    @Test
    fun secondsOf_readsSearchStyleClock() {
        // 搜索：duration 是字符串，且不保证补零
        assertEquals(754L, DurationText.secondsOf(JSONObject("""{"duration":"12:34"}""")))
        assertEquals(242L, DurationText.secondsOf(JSONObject("""{"duration":"4:2"}""")))
        assertEquals(13027L, DurationText.secondsOf(JSONObject("""{"duration":"217:7"}""")))
    }

    @Test
    fun secondsOf_readsDurationTextAndLength() {
        assertEquals(314L, DurationText.secondsOf(JSONObject("""{"duration_text":"05:14"}""")))
        assertEquals(314L, DurationText.secondsOf(JSONObject("""{"length":"05:14"}""")))
    }

    @Test
    fun secondsOf_prefersDurationThenFallsBack() {
        // duration 是 0 或缺失时继续往后找，不能让一个占位 0 把后面的真值挡掉
        assertEquals(314L, DurationText.secondsOf(JSONObject("""{"duration":0,"duration_text":"05:14"}""")))
        assertEquals(314L, DurationText.secondsOf(JSONObject("""{"length":"05:14"}""")))
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"title":"x"}""")))
    }

    @Test
    fun secondsOf_toleratesMissingAndNull() {
        assertEquals(0L, DurationText.secondsOf(null))
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"duration":null}""")))
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"duration":""}""")))
        // 消息卡片那种只有 uri / title / image 的响应
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"uri":"BV1xx","title":"t","image":"c"}""")))
    }

    @Test
    fun secondsOf_readsAppFeedPlayerArgs() {
        // 首页 feed：顶层没有任何时长字段，只有嵌套的 player_args.duration（数值秒）
        // 形状取自 bilibili-API/docs/video/recommend.md 的样例
        assertEquals(
            80L,
            DurationText.secondsOf(
                JSONObject("""{"player_args":{"aid":411978753,"cid":1423365216,"type":"av","duration":80}}"""),
            ),
        )
    }

    @Test
    fun secondsOf_prefersTopLevelOverPlayerArgs() {
        // 老接口一旦自己带了时长，就不能被嵌套的那份盖掉
        assertEquals(
            754L,
            DurationText.secondsOf(JSONObject("""{"duration":754,"player_args":{"duration":80}}""")),
        )
    }

    @Test
    fun secondsOf_fallsBackToCoverRightText() {
        // 只有角标文案时也能出时长：cover_right_text 是 "1:20" 这种不补零的时钟串
        assertEquals(80L, DurationText.secondsOf(JSONObject("""{"cover_right_text":"1:20"}""")))
        assertEquals(103L, DurationText.secondsOf(JSONObject("""{"cover_right_text":"1:43"}""")))
    }

    @Test
    fun secondsOf_ignoresNonVideoCoverRightText() {
        // 直播等卡片的角标不是时长，解析不出来就当没有，不能显示成 00:00
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"cover_right_text":"直播中"}""")))
    }

    @Test
    fun secondsOf_toleratesBrokenPlayerArgs() {
        // player_args 有时是 0 时长（占位）、有时干脆不是对象；都不许抛，能往后找就往后找
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"player_args":{"duration":0}}""")))
        assertEquals(103L, DurationText.secondsOf(JSONObject("""{"player_args":{"duration":0},"cover_right_text":"1:43"}""")))
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"player_args":[]}""")))
        assertEquals(0L, DurationText.secondsOf(JSONObject("""{"player_args":null}""")))
    }

    @Test
    fun parse_handlesClockAndPlainNumbers() {
        assertEquals(754L, DurationText.parse("12:34"))
        assertEquals(3723L, DurationText.parse("1:02:03"))
        assertEquals(45L, DurationText.parse(" 45 "))
        assertEquals(0L, DurationText.parse(""))
        assertEquals(0L, DurationText.parse(null))
        assertEquals(0L, DurationText.parse("abc"))
        assertEquals(0L, DurationText.parse("1:-2"))
    }

    @Test
    fun format_usesMinutesBelowOneHour() {
        assertEquals("12:34", DurationText.format(754L))
        assertEquals("00:09", DurationText.format(9L))
        assertEquals("", DurationText.format(0L))
        assertEquals("", DurationText.format(-5L))
    }

    @Test
    fun format_usesCompactHoursFromOneHour() {
        assertEquals("1:02:03", DurationText.format(3723L))
        // 正好一小时：不能退化成 "60:00"
        assertEquals("1:00:00", DurationText.format(3600L))
    }
}
