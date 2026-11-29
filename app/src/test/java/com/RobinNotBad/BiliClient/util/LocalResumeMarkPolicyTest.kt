package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 锁住「上次看到」标记的选取口径（反馈 #324）。
 *
 * 这里只做两件事：单页条目还轮不到标（返回 null）、多页合集挑哪一页。
 * 阈值不在这里重算——一律走 [LocalVideoProgress]，免得列表标的和播放器跳的不是同一个位置。
 */
class LocalResumeMarkPolicyTest {

    // ==================== ofSingle：单页条目该不该出现标记 ====================

    @Test
    fun `没存过进度就不标`() {
        assertNull(LocalResumeMarkPolicy.ofSingle(0L, 600_000L))
    }

    @Test
    fun `位置不足 5 秒不标`() {
        assertNull(LocalResumeMarkPolicy.ofSingle(5_000L, 600_000L))
        val mark = LocalResumeMarkPolicy.ofSingle(5_001L, 600_000L)
        assertEquals(5_001L, mark!!.positionMs)
        assertEquals(0, mark.pageIndex)
    }

    @Test
    fun `距结尾 5 秒内算看完不标`() {
        assertNull(LocalResumeMarkPolicy.ofSingle(595_000L, 600_000L))
        // 差一秒就还该标：这是同一条阈值的另一侧，防止以后把边界挪错方向
        assertEquals(594_000L, LocalResumeMarkPolicy.ofSingle(594_000L, 600_000L)!!.positionMs)
    }

    @Test
    fun `总时长未知时只按位置判断`() {
        val mark = LocalResumeMarkPolicy.ofSingle(90_000L, 0L)
        assertEquals(90_000L, mark!!.positionMs)
        assertEquals(0L, mark.durationMs)
    }

    @Test
    fun `标记带上总时长给显示用`() {
        val mark = LocalResumeMarkPolicy.ofSingle(90_000L, 600_000L)
        assertEquals(90_000L, mark!!.positionMs)
        assertEquals(600_000L, mark.durationMs)
    }

    // ==================== pick：多 P 合集挑哪一页 ====================

    @Test
    fun `空候选没有标记`() {
        assertNull(LocalResumeMarkPolicy.pick(emptyList()))
    }

    @Test
    fun `位置为 0 的候选不算`() {
        assertNull(
            LocalResumeMarkPolicy.pick(
                listOf(
                    LocalResumeMarkPolicy.Candidate(0, 0L, 600_000L),
                    LocalResumeMarkPolicy.Candidate(1, 0L, 600_000L)
                )
            )
        )
    }

    @Test
    fun `取位置最靠后的那一页`() {
        val chosen = LocalResumeMarkPolicy.pick(
            listOf(
                LocalResumeMarkPolicy.Candidate(0, 30_000L, 600_000L),
                LocalResumeMarkPolicy.Candidate(1, 300_000L, 600_000L),
                LocalResumeMarkPolicy.Candidate(2, 90_000L, 600_000L)
            )
        )
        assertEquals(1, chosen!!.pageIndex)
        assertEquals(300_000L, chosen.positionMs)
    }

    @Test
    fun `位置相同取页码小的`() {
        // 同一位置出现在两页（比如用户在两集里都停在了 2:00），挑前面那页，保证每次算出来一样
        val chosen = LocalResumeMarkPolicy.pick(
            listOf(
                LocalResumeMarkPolicy.Candidate(2, 120_000L, 600_000L),
                LocalResumeMarkPolicy.Candidate(0, 120_000L, 600_000L)
            )
        )
        assertEquals(0, chosen!!.pageIndex)
    }

    @Test
    fun `多页里只看有位置的页`() {
        val chosen = LocalResumeMarkPolicy.pick(
            listOf(
                LocalResumeMarkPolicy.Candidate(0, 0L, 600_000L),
                LocalResumeMarkPolicy.Candidate(3, 45_000L, 600_000L)
            )
        )
        assertEquals(3, chosen!!.pageIndex)
    }

    // ==================== pickIndex：选集页要的是「哪一行」 ====================

    @Test
    fun `没有候选时选集页不标任何一行`() {
        assertEquals(-1, LocalResumeMarkPolicy.pickIndex(emptyList()))
        assertEquals(
            -1,
            LocalResumeMarkPolicy.pickIndex(
                listOf(LocalResumeMarkPolicy.Candidate(0, 0L, 600_000L))
            )
        )
    }

    @Test
    fun `pickIndex 与 pick 选的是同一页`() {
        // 选集页要靠 pickIndex 定「标哪行 + 滚到哪」，两处若算法分叉就会出现
        // 「标在第 1 行、却滚到第 2 行」这种错位
        val candidates = listOf(
            LocalResumeMarkPolicy.Candidate(0, 30_000L, 600_000L),
            LocalResumeMarkPolicy.Candidate(2, 300_000L, 600_000L)
        )
        assertEquals(2, LocalResumeMarkPolicy.pickIndex(candidates))
        assertEquals(2, LocalResumeMarkPolicy.pick(candidates)!!.pageIndex)
    }
}