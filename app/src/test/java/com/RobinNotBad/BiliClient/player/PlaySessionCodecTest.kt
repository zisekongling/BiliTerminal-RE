package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.PlayerData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放会话哨兵的编解码单测：进程被杀后要靠这段文本把「播哪、播到哪、队列是什么」还原出来，
 * 任何一处字段顺序/转义错了都会静默丢会话，所以逐个字段钉死。
 */
class PlaySessionCodecTest {

    private fun session(
        title: String = "【测试】第 1 集",
        source: PlayQueueSource = PlayQueueSource.FAVORITE,
        hasQueueToken: Boolean = true
    ) = PlaySession(
        aid = 114514L,
        cid = 223344L,
        mid = 5566L,
        uploaderMid = 778899L,
        epid = 7788L,
        seasonId = 9900L,
        seasonType = 1,
        type = 1,
        title = title,
        positionMs = 123456L,
        durationMs = 654321L,
        source = source,
        pageIndex = 3,
        hasQueueToken = hasQueueToken,
        updatedAt = 1700000000000L
    )

    @Test
    fun `往返编码保留全部字段`() {
        val original = session()
        val decoded = PlaySessionCodec.decode(PlaySessionCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `标题里的制表符反斜杠换行不破坏编码`() {
        val original = session(title = "标题\t带\\反斜杠\n换行")
        val decoded = PlaySessionCodec.decode(PlaySessionCodec.encode(original))
        assertEquals("标题\t带\\反斜杠\n换行", decoded?.title)
        assertEquals(1, decoded?.type)
    }

    @Test
    fun `空标题与无队列标记也能恢复`() {
        val decoded = PlaySessionCodec.decode(PlaySessionCodec.encode(session(title = "", hasQueueToken = false)))
        assertEquals("", decoded?.title)
        assertFalse(decoded!!.hasQueueToken)
        assertTrue(decoded.isMeaningful())
    }

    @Test
    fun `非法输入返回空而不抛异常`() {
        assertNull(PlaySessionCodec.decode(null))
        assertNull(PlaySessionCodec.decode(""))
        assertNull(PlaySessionCodec.decode("garbage"))
        assertNull(PlaySessionCodec.decode("PLAYSESSION1\t1\t2"))
        assertNull(PlaySessionCodec.decode("PLAYSESSION2\t1\t2\t3\t4\t5\t1\t1\t1\t1\tfavorite\t0\t1\t1\tt"))
        assertNull(PlaySessionCodec.decode("PLAYSESSION1\ta\t2\t3\t4\t5\t1\t1\t1\t1\tfavorite\t0\t1\t1\tt"))
    }

    @Test
    fun `作者 mid 随会话往返保留`() {
        val decoded = PlaySessionCodec.decode(PlaySessionCodec.encode(session()))
        assertEquals(778899L, decoded?.uploaderMid)
        // 登录 mid 与作者 mid 是两个字段，不能串
        assertEquals(5566L, decoded?.mid)
    }

    /**
     * 老版本（26.11.06 之前）写下的会话文本只有 15 段、没有作者 mid：
     * 必须仍能解出其余字段，作者回落 0（播放器会按 aid 现查），**标题不能被当成数字读坏**。
     */
    @Test
    fun `旧格式会话缺作者字段时回落 0 且标题完好`() {
        val legacy = "PLAYSESSION1\t114514\t223344\t5566\t7788\t9900\t1\t1\t123456\t654321\tfavorite\t3\t1\t1700000000000\t旧标题"
        val decoded = PlaySessionCodec.decode(legacy)
        assertEquals("旧标题", decoded?.title)
        assertEquals(5566L, decoded?.mid)
        assertEquals(0L, decoded?.uploaderMid)
    }

    /**
     * 本地/缓存会话（反馈 #324）：位置之外还要记住「哪个目录、是不是只读」——
     * 首页「继续播放」靠这两个字段现场重建条目，缺一个就还原不到缓存里。
     */
    @Test
    fun `本地会话的目录与只读位随会话往返保留`() {
        val original = session().copy(
            type = PlayerData.TYPE_LOCAL,
            title = "【合集】第 1 集",
            localMediaDir = "/storage/emulated/0/Android/data/com.RobinNotBad.BiliClient/cache/合集/第 1 集",
            localReadOnly = true
        )
        val decoded = PlaySessionCodec.decode(PlaySessionCodec.encode(original))
        assertEquals(original, decoded)
        assertEquals(PlayerData.TYPE_LOCAL, decoded?.type)
        assertTrue(decoded!!.localReadOnly)
        assertEquals("/storage/emulated/0/Android/data/com.RobinNotBad.BiliClient/cache/合集/第 1 集", decoded.localMediaDir)
    }

    /** 路径里的小概率字符（反斜杠、制表符）也必须走同一套转义，否则整条会话错位。 */
    @Test
    fun `目录路径里的转义字符不破坏后续字段`() {
        val original = session().copy(
            localMediaDir = "/sdcard/怪名字\\带反斜杠\t和制表符/视频",
            localReadOnly = true
        )
        val decoded = PlaySessionCodec.decode(PlaySessionCodec.encode(original))
        assertEquals(original.localMediaDir, decoded?.localMediaDir)
        assertTrue(decoded!!.localReadOnly)
    }

    /**
     * 老文本（只有前 16 段，26.11.29 之前写下的在线会话）读出来必须是「非本地会话」：
     * 目录空串、只读位 false，这样 buildResumeIntent 会走原来的 aid/cid 路径而不是去找目录。
     */
    @Test
    fun `旧格式会话没有本地字段时回落成非本地会话`() {
        val legacy16 = "PLAYSESSION1\t114514\t223344\t5566\t7788\t9900\t1\t1\t123456\t654321\tfavorite\t3\t1\t1700000000000\t旧标题\t778899"
        val decoded = PlaySessionCodec.decode(legacy16)
        assertEquals("旧标题", decoded?.title)
        assertEquals(778899L, decoded?.uploaderMid)
        assertEquals("", decoded?.localMediaDir)
        assertFalse(decoded!!.localReadOnly)
    }

    /** 在线会话（非本地）不该凭空长出目录：encode/decode 必须把空串原样带回来。 */
    @Test
    fun `在线会话不写本地目录`() {
        val decoded = PlaySessionCodec.decode(PlaySessionCodec.encode(session()))
        assertEquals("", decoded?.localMediaDir)
        assertFalse(decoded!!.localReadOnly)
    }
}
