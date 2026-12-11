package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 控制台反馈 #515：视频详情页要不要自动跳到所属番剧的详情页。
 *
 * 钉的是两件事：
 * 1. **默认开**——老用户升级后行为必须与改动前完全一样（改前是 `epid != -1L` 就跳）；
 * 2. 关掉开关后**一律不跳**，不管这个视频是不是番剧——用户要的是「停在视频自己的详情页」。
 *
 * 判据只读传入的两个参数、不读资源也不读存档，所以能直接跑纯 JVM。
 */
class BangumiAutoJumpPolicyTest {

    /** 一个「确实关联番剧」的视频：redirect_url 里带 bangumi 时解析出来的 epid。 */
    private val bangumiEpid = 1234567L

    @Test
    fun 默认开_与改动前一致() {
        // 改动前详情页写死的是 `epid != -1L` 就跳；默认必须是开，否则老用户一升级行为就变了。
        assertTrue("默认值必须是开", BangumiAutoJumpPolicy.DEFAULT_ENABLED)
    }

    @Test
    fun 不是番剧_开关开也不跳() {
        assertFalse(
            "epid 为哨兵值说明这个视频不关联番剧，没有番剧可跳",
            BangumiAutoJumpPolicy.shouldAutoJumpToBangumi(BangumiAutoJumpPolicy.EPID_NONE, true)
        )
    }

    @Test
    fun 是番剧且开关开_跳() {
        assertTrue(
            "开关开着时与改动前完全一样",
            BangumiAutoJumpPolicy.shouldAutoJumpToBangumi(bangumiEpid, true)
        )
    }

    @Test
    fun 是番剧但开关关_不跳() {
        assertFalse(
            "关掉开关后停在视频自己的详情页",
            BangumiAutoJumpPolicy.shouldAutoJumpToBangumi(bangumiEpid, false)
        )
    }

    @Test
    fun 不是番剧且开关关_不跳() {
        assertFalse(
            BangumiAutoJumpPolicy.shouldAutoJumpToBangumi(BangumiAutoJumpPolicy.EPID_NONE, false)
        )
    }

    @Test
    fun epid为零_开关开时照跳() {
        // 改动前是 `epid != -1L` 就跳，0 也会跳（未经 getInfoByJson 解析的 VideoInfo 实例默认就是 0）。
        // 这里刻意不替它补判据：补了就是改行为，超出本条反馈的范围。
        assertTrue(
            "口径与改动前一致：只有 -1 才算「不是番剧」",
            BangumiAutoJumpPolicy.shouldAutoJumpToBangumi(0L, true)
        )
    }

    @Test
    fun epid为零_开关关时不跳() {
        assertFalse(BangumiAutoJumpPolicy.shouldAutoJumpToBangumi(0L, false))
    }

    @Test
    fun 哨兵值就是负一() {
        // VideoInfoApi.getInfoByJson 在「没有 redirect_url / 不含 bangumi / 解析抛异常」三种情况下写的就是 -1。
        assertEquals(-1L, BangumiAutoJumpPolicy.EPID_NONE)
    }
}
