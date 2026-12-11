package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多P 投稿本地进度（反馈 #517 第三层）的编解码与合并规则测试。
 *
 * 这里只测纯函数：存储格式、脏数据容忍、条数上限淘汰，以及"服务端进度与本地进度怎么合并"。
 * 任何一层都不许跨 cid——跨 cid 的值在各自那一层就已经被丢弃了，到不了合并这一步。
 */
class MultiPageProgressCodecTest {

    private fun entry(
        aid: Long,
        cid: Long,
        positionMs: Long,
        durationMs: Long = 600_000L,
        completed: Boolean = false,
        updatedAt: Long = 1_000L
    ) = MultiPageProgress(aid, cid, positionMs, durationMs, completed, updatedAt)

    @Test
    fun keyOf_是aid冒号cid() {
        assertEquals("1001:2002", MultiPageProgressCodec.keyOf(1001L, 2002L))
    }

    @Test
    fun encode再decode_字段原样往返() {
        val entries = listOf(
            entry(1001L, 2001L, 120_000L, updatedAt = 10L),
            entry(1001L, 2002L, 0L, completed = true, updatedAt = 20L)
        )
        val decoded = MultiPageProgressCodec.decode(MultiPageProgressCodec.encode(entries))
        assertEquals(2, decoded.size)
        val first = decoded["1001:2001"]!!
        assertEquals(1001L, first.aid)
        assertEquals(2001L, first.cid)
        assertEquals(120_000L, first.positionMs)
        assertEquals(600_000L, first.durationMs)
        assertFalse(first.completed)
        assertEquals(10L, first.updatedAt)
        val second = decoded["1001:2002"]!!
        assertTrue(second.completed)
        assertEquals(0L, second.positionMs)
    }

    @Test
    fun decode_空串与null_返回空表() {
        assertTrue(MultiPageProgressCodec.decode(null).isEmpty())
        assertTrue(MultiPageProgressCodec.decode("").isEmpty())
        assertTrue(MultiPageProgressCodec.decode("   ").isEmpty())
    }

    @Test
    fun decode_脏数据_跳过而不是崩溃() {
        val text = buildString {
            append("只有三列\t1\t2\n")               // 列数不够
            append("abc\t2001\t1\t2\t0\t3\n")      // aid 不是数字
            append("0\t2001\t1\t2\t0\t3\n")        // aid <= 0
            append("1001\t0\t1\t2\t0\t3\n")        // cid <= 0
            append("1001\t2001\tx\t2\t0\t3\n")     // position 不是数字
            append("1001\t2002\t500\t600\t0\t9")    // 唯一一条好的
        }
        val decoded = MultiPageProgressCodec.decode(text)
        assertEquals(1, decoded.size)
        assertEquals(500L, decoded["1001:2002"]!!.positionMs)
    }

    @Test
    fun decode_负数位置与时长_归零() {
        val decoded = MultiPageProgressCodec.decode("1001\t2001\t-5\t-7\t0\t9")
        val p = decoded["1001:2001"]!!
        assertEquals(0L, p.positionMs)
        assertEquals(0L, p.durationMs)
    }

    @Test
    fun decode_同aid不同cid_各占一条互不覆盖() {
        val text = MultiPageProgressCodec.encode(
            listOf(entry(1001L, 2001L, 100L), entry(1001L, 2002L, 200L))
        )
        val decoded = MultiPageProgressCodec.decode(text)
        assertEquals(100L, decoded["1001:2001"]!!.positionMs)
        assertEquals(200L, decoded["1001:2002"]!!.positionMs)
    }

    @Test
    fun encode_超过上限_保留最近更新的那些() {
        val entries = (1..(MultiPageProgressCodec.MAX_ENTRIES + 10)).map { i ->
            entry(1000L + i, 1L, i.toLong(), updatedAt = i.toLong())
        }
        val decoded = MultiPageProgressCodec.decode(MultiPageProgressCodec.encode(entries))
        assertEquals(MultiPageProgressCodec.MAX_ENTRIES, decoded.size)
        // 最旧的 10 条被淘汰，最新的那条必须在
        assertNull(decoded[MultiPageProgressCodec.keyOf(1001L, 1L)])
        assertEquals(
            (MultiPageProgressCodec.MAX_ENTRIES + 10).toLong(),
            decoded[MultiPageProgressCodec.keyOf(1000L + MultiPageProgressCodec.MAX_ENTRIES + 10, 1L)]!!.positionMs
        )
    }

    @Test
    fun resolveResumeMs_服务端没有_用本地() {
        assertEquals(120_000L, MultiPageProgressCodec.resolveResumeMs(0L, 120_000L, false, false))
    }

    @Test
    fun resolveResumeMs_服务端没有且本地已看完_从头播() {
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, 0L, true, false))
        // 本地记着已看完时，即使还留着旧位置也按 0 参与
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, 120_000L, true, false))
    }

    @Test
    fun resolveResumeMs_服务端有值_取较大者() {
        // 本地更靠后：用本地（进度只前进）
        assertEquals(300_000L, MultiPageProgressCodec.resolveResumeMs(120_000L, 300_000L, false, false))
        // 服务端更靠后（另一台设备看过更后面）：用服务端，不被本地旧值盖掉
        assertEquals(300_000L, MultiPageProgressCodec.resolveResumeMs(300_000L, 120_000L, false, false))
        // 相等时取任一
        assertEquals(300_000L, MultiPageProgressCodec.resolveResumeMs(300_000L, 300_000L, false, false))
    }

    @Test
    fun resolveResumeMs_服务端有值且本地已看完_本地按0参与() {
        assertEquals(120_000L, MultiPageProgressCodec.resolveResumeMs(120_000L, 300_000L, true, false))
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, 300_000L, true, false))
    }

    @Test
    fun resolveResumeMs_两边都没有或本地为负_从头播() {
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, 0L, false, false))
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, -5L, false, false))
        // 服务端为负（脏数据）按没有处理
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(-1L, 0L, false, false))
    }

    @Test
    fun resolveResumeMs_服务端已看完_一律从头并忽略本地() {
        // 别的设备 / 网页把这一 P 看完了（观看记录 progress < 0）：本机旧位置作废
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, 120_000L, false, true))
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, 300_000L, true, true))
        // 即使服务端还带了个正数（正常不会出现），也以「已看完」为准
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(120_000L, 300_000L, false, true))
    }

    @Test
    fun resolveResumeMs_服务端没看完_规则与三参时代一致() {
        assertEquals(120_000L, MultiPageProgressCodec.resolveResumeMs(0L, 120_000L, false, false))
        assertEquals(300_000L, MultiPageProgressCodec.resolveResumeMs(120_000L, 300_000L, false, false))
        assertEquals(0L, MultiPageProgressCodec.resolveResumeMs(0L, 0L, true, false))
    }
}
