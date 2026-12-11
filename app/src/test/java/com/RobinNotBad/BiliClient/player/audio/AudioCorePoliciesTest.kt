package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.model.Subtitle
import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AudioCorePoliciesTest {

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @Test
    fun `断点编解码往返与末尾归零保护`() {
        val rec = AudioResumeRecord(
            sourceKey = "fav_12345",
            trackKey = "bili:100:200",
            aid = 100L,
            cid = 200L,
            positionMs = 64_500L,
            durationMs = 210_000L,
            title = "测试\t换行\n反斜杠\\",
            updatedAt = 1_700_000_000L
        )
        val encoded = AudioResumeCodec.encode(rec)
        val decoded = AudioResumeCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(rec, decoded)

        // 末尾 95% 以上归零从头听
        assertEquals(0L, AudioResumeCodec.sanitizeResumePositionMs(208_000L, 210_000L))
        assertEquals(64_500L, AudioResumeCodec.sanitizeResumePositionMs(64_500L, 210_000L))
    }

    @Test
    fun `不同收藏夹独立记忆断点互不覆盖`() {
        val recA = AudioResumeRecord("fav_1", "bili:10:11", 10L, 11L, 12_000L, 180_000L, "歌A", 100L)
        val recB = AudioResumeRecord("fav_2", "bili:20:21", 20L, 21L, 45_000L, 200_000L, "歌B", 200L)
        AudioResumeStore.save(recA)
        AudioResumeStore.save(recB)

        assertEquals(10L, AudioResumeStore.readForSource("fav_1")?.aid)
        assertEquals(20L, AudioResumeStore.readForSource("fav_2")?.aid)
        assertEquals(20L, AudioResumeStore.readLast()?.aid)
        assertNull(AudioResumeStore.readForSource("fav_999"))
    }

    @Test
    fun `LRC多时间戳与双语翻译合并及二分查找`() {
        val lrc = """
            [00:10.50][01:00.00]Hello Watch
            [00:20.000]Second Line
        """.trimIndent()
        val trans = """
            [00:10.60]你好手表
            [00:20.10]第二行
        """.trimIndent()
        val lines = AudioLyricParser.parseLrc(lrc, trans)
        assertEquals(3, lines.size)
        assertEquals(10_500L, lines[0].startMs)
        assertEquals("你好手表", lines[0].translation)
        assertEquals(20_000L, lines[1].startMs)
        assertEquals(60_000L, lines[2].startMs)

        assertEquals(-1, AudioLyricParser.findActiveIndex(lines, 5_000L))
        assertEquals(0, AudioLyricParser.findActiveIndex(lines, 10_500L))
        assertEquals(1, AudioLyricParser.findActiveIndex(lines, 25_000L))
        assertEquals(2, AudioLyricParser.findActiveIndex(lines, 65_000L))
    }

    @Test
    fun `B站字幕转换与标题清洗和网易云打分`() {
        val subs = arrayOf(
            Subtitle("第二句", 12.5, 15.0),
            Subtitle("第一句", 2.0, 5.0),
            Subtitle("   ", 6.0, 8.0)
        )
        val lines = AudioLyricParser.fromBiliSubtitles(subs)
        assertEquals(2, lines.size)
        assertEquals("第一句", lines[0].text)
        assertEquals(2_000L, lines[0].startMs)

        assertEquals("晴天", AudioLyricParser.cleanTitleForSearch("【Hi-Res】周杰伦《晴天》4K官方完整版MV"))
        assertEquals("周杰伦 稻香", AudioLyricParser.cleanTitleForSearch("【无损】周杰伦 - 稻香 (官方版MV)"))

        val high = AudioLyricParser.scoreNeteaseCandidate("晴天", 269, "晴天", "周杰伦", 269_000L, 0)
        val low = AudioLyricParser.scoreNeteaseCandidate("晴天", 269, "完全无关的歌曲", "某某", 120_000L, 4)
        assertTrue("高分应高于阈值: $high", high >= AudioLyricParser.MIN_NETEASE_SCORE)
        assertTrue("低分应低于阈值: $low", low < AudioLyricParser.MIN_NETEASE_SCORE)
    }

    @Test
    fun `睡眠定时器与预缓存LRU淘汰保护当前播放文件`() {
        val st = AudioSleepTimerPolicy.countdownMinutes(15, 1_000L)
        assertTrue(st.isActive)
        assertFalse(st.isExpired(10_000L))
        assertTrue(st.isExpired(1_000L + 15 * 60_000L))
        assertEquals("1首", AudioSleepTimerPolicy.formatShort(AudioSleepTimerPolicy.endOfTrack(), 0L))

        val entries = listOf(
            AudioCacheEntry("old_playing.m4a", 30L, 100L),
            AudioCacheEntry("mid.m4a", 30L, 200L),
            AudioCacheEntry("new.m4a", 30L, 300L)
        )
        val evicted = AudioPrefetchCachePolicy.planEviction(entries, maxBytes = 60L, protectedName = "old_playing.m4a")
        assertEquals(listOf("mid.m4a"), evicted)

        assertFalse(AudioPrefetchCachePolicy.shouldTriggerPrefetch(2_000L, 180_000L))
        assertTrue(AudioPrefetchCachePolicy.shouldTriggerPrefetch(9_000L, 180_000L))
        assertTrue(AudioPrefetchCachePolicy.shouldTriggerPrefetch(4_000L, 30_000L))
    }

    @Test
    fun `圆屏弧形进度触点换算与尺寸缩放`() {
        // 圆心(100,100), 半径90, 正下方(100,190)对应270°即弧中点0.5
        val mid = AudioUiSpec.arcFraction(100f, 190f, 100f, 100f, 90f, 24f, false)
        assertNotNull(mid)
        assertEquals(0.5f, mid!!, 0.02f)

        // 圆心附近不应误触发弧形进度
        assertNull(AudioUiSpec.arcFraction(100f, 100f, 100f, 100f, 90f, 24f, false))

        assertTrue(AudioUiSpec.roundCoverSizeDp(200f, 200f) in 48f..64f)
        assertEquals("03:05", AudioUiSpec.formatTime(185_000L))
        assertEquals("1:01:01", AudioUiSpec.formatTime(3_661_000L))
    }

    @Test
    fun `方屏底部圆钮恒为正方形且不超宽`() {
        // 常见方表宽度：圆钮一律封顶 32dp，保证 oval 背景画出来是正圆而不是椭圆
        assertEquals(32f, AudioUiSpec.squareBottomButtonSizeDp(280f), 0.001f)
        assertEquals(32f, AudioUiSpec.squareBottomButtonSizeDp(213f), 0.001f)
        assertEquals(32f, AudioUiSpec.squareBottomButtonSizeDp(176f), 0.001f)

        // 极窄方屏：缩到能放下 4 枚 + 间距为止，不溢出
        for (rowWidth in listOf(196f, 176f, 160f, 140f, 120f)) {
            val side = AudioUiSpec.squareBottomButtonSizeDp(rowWidth)
            val total = side * 4 + AudioUiSpec.SQUARE_BOTTOM_BTN_GAP_DP * 2f * 4
            assertTrue("rowWidth=$rowWidth total=$total 溢出", total <= rowWidth + 0.001f)
            assertTrue(side > 0f)
        }

        // 5 枚圆钮（含音量键）：同样 1:1 正方形且窄屏自动缩放不超宽
        for (rowWidth in listOf(240f, 213f, 196f, 176f, 160f, 140f)) {
            val side = AudioUiSpec.squareBottomButtonSizeDp(
                rowWidthDp = rowWidth,
                count = 5,
                gapDp = AudioUiSpec.SQUARE_BOTTOM_BTN_GAP_5_DP
            )
            val total = side * 5 + AudioUiSpec.SQUARE_BOTTOM_BTN_GAP_5_DP * 2f * 5
            assertTrue("5键 rowWidth=$rowWidth total=$total 溢出", total <= rowWidth + 0.001f)
            assertTrue(side > 0f && side <= AudioUiSpec.SQUARE_BOTTOM_BTN_MAX_DP)
        }

        // 圆屏底部 5 枚沿弧圆钮尺寸与圆屏顶栏安全留白
        assertEquals(24f, AudioUiSpec.roundBottomActionButtonSizeDp(196f), 0.001f)
        assertEquals(26f, AudioUiSpec.roundBottomActionButtonSizeDp(212f), 0.001f)
        assertEquals(28f, AudioUiSpec.roundBottomActionButtonSizeDp(233f), 0.001f)
        assertTrue(AudioUiSpec.roundTopHeaderHorizontalInsetDp(233f) in 22f..44f)

        // 主控行 5 键（上一首 / 音量- / 播放 / 音量+ / 下一首）在各档手表屏宽下均不越界
        for (avail in listOf(176f, 184f, 196f, 209f, 210f, 233f, 280f)) {
            val row = AudioUiSpec.transportRowSizesDp(avail)
            assertTrue(
                "avail=$avail total=${row.totalWidthDp()} 越界",
                row.totalWidthDp() <= avail + 0.001f
            )
            assertTrue(row.playDp > row.skipDp && row.skipDp > row.volDp && row.volDp >= 22f)
        }

        // 非法入参兜底
        assertEquals(0f, AudioUiSpec.squareBottomButtonSizeDp(280f, 0), 0.001f)
    }
}
