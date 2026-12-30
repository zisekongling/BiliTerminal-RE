package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放器报错判据的单测（反馈 #335 的 -10000）。
 *
 * 这些判据决定「静默重试几次 / 给用户看哪句话 / 引导里放哪几个入口」，写反了的后果是
 * 用户点着没反应的按钮或者被引导去做无用功（比如给本地缺失文件提供"换清晰度"）。
 */
class PlayerErrorPolicyTest {

    // ---- 归类 ----

    @Test
    fun `没有地址时在线算取流失败本地算文件缺失`() {
        assertEquals(
            PlayerErrorPolicy.Kind.NO_URL,
            PlayerErrorPolicy.classify(1, -10000, isOnline = true, hasUrl = false)
        )
        assertEquals(
            PlayerErrorPolicy.Kind.NO_FILE,
            PlayerErrorPolicy.classify(1, -10000, isOnline = false, hasUrl = false)
        )
    }

    @Test
    fun `有地址的负一万归为源端没给数据而不是没抓到链接`() {
        // 反馈 #335 的现场：地址是有的，节点就是不给数据。归成 NO_URL 会让文案说"没拿到地址"，
        // 那是错的，用户照着去登录也解决不了，所以必须单列一类。
        assertEquals(
            PlayerErrorPolicy.Kind.SOURCE_REJECTED,
            PlayerErrorPolicy.classify(
                PlayerErrorPolicy.WHAT_UNKNOWN, -10000, isOnline = true, hasUrl = true
            )
        )
    }

    @Test
    fun `连接类errno归为网络问题`() {
        val networkErrs = intArrayOf(-5, -32, -101, -104, -110, -1004)
        for (err in networkErrs) {
            assertEquals("errno=$err", PlayerErrorPolicy.Kind.NETWORK,
                PlayerErrorPolicy.classify(1, err, isOnline = true, hasUrl = true))
        }
    }

    @Test
    fun `IJK负一万的外壳不盖过明确附加码`() {
        val url = "https://example.com/live.flv"
        for ((extra, expected) in listOf(-5 to PlayerErrorPolicy.Kind.NETWORK,
                -110 to PlayerErrorPolicy.Kind.NETWORK, -22 to PlayerErrorPolicy.Kind.DECODE,
                -13 to PlayerErrorPolicy.Kind.SOURCE_REJECTED)) {
            assertEquals(expected, PlayerErrorPolicy.classify(-10000, extra, true, true))
        }
        assertTrue(PlayerErrorPolicy.describeContext(url, true, true, 80, false, -10000, -5)
            .contains("kind=NETWORK what=-10000 extra=-5"))
        assertEquals(PlayerErrorPolicy.Kind.NO_URL, PlayerErrorPolicy.classify(-10000, -5, true, false))
    }

    @Test
    fun `过期与拒绝类errno归为源端拒绝`() {
        val rejected = intArrayOf(-2, -13, -111)
        for (err in rejected) {
            assertEquals("errno=$err", PlayerErrorPolicy.Kind.SOURCE_REJECTED,
                PlayerErrorPolicy.classify(1, err, isOnline = true, hasUrl = true))
        }
    }

    @Test
    fun `实测的-10000不管从what还是extra传来都归为源端拒绝`() {
        // 反馈 #335 的日志原文是「错误码：-10000 附加：0」——-10000 落在 what 位。
        // IJK 也可能把它塞进 extra，两种都要认出，否则会落到笼统的 UNKNOWN，
        // 引导文案退回「播放器遇到了错误」，白丢「线路没给数据」这条最有用的信息。
        assertEquals(
            PlayerErrorPolicy.Kind.SOURCE_REJECTED,
            PlayerErrorPolicy.classify(-10000, 0, isOnline = true, hasUrl = true)
        )
        assertEquals(
            PlayerErrorPolicy.Kind.SOURCE_REJECTED,
            PlayerErrorPolicy.classify(1, -10000, isOnline = true, hasUrl = true)
        )
    }

    @Test
    fun `解码类错误归为解不开`() {
        assertEquals(
            PlayerErrorPolicy.Kind.DECODE,
            PlayerErrorPolicy.classify(1, -22, isOnline = true, hasUrl = true)
        )
        assertEquals(
            PlayerErrorPolicy.Kind.DECODE,
            PlayerErrorPolicy.classify(1, -1007, isOnline = true, hasUrl = true)
        )
        // what 本身是"解码器不支持"时，extra 认不出也算解码问题
        assertEquals(
            PlayerErrorPolicy.Kind.DECODE,
            PlayerErrorPolicy.classify(-1010, 0, isOnline = true, hasUrl = true)
        )
    }

    @Test
    fun `错误码10000在what或extra都归为清晰度问题`() {
        assertEquals(
            PlayerErrorPolicy.Kind.QUALITY,
            PlayerErrorPolicy.classify(10000, 0, isOnline = true, hasUrl = true)
        )
        assertEquals(
            PlayerErrorPolicy.Kind.QUALITY,
            PlayerErrorPolicy.classify(1, 10000, isOnline = true, hasUrl = true)
        )
        // 没有地址时仍按取流失败/文件缺失算，不把没地址说成清晰度问题
        assertEquals(
            PlayerErrorPolicy.Kind.NO_URL,
            PlayerErrorPolicy.classify(10000, 0, isOnline = true, hasUrl = false)
        )
        assertTrue(PlayerErrorPolicy.describeContext("https://a.b/v.m4s", true, false, 80, false,
            10000, 0).contains("kind=QUALITY"))
    }

    @Test
    fun `清晰度问题不走重新取流重试`() {
        assertFalse(PlayerErrorPolicy.isRetryableKind(PlayerErrorPolicy.Kind.QUALITY))
    }

    @Test
    fun `自动降档只挑比当前低的可用档位`() {
        val qualities = listOf(16, 32, 64, 80, 112)
        assertEquals(64, PlayerErrorPolicy.nextLowerQuality(qualities, 80))
        assertEquals(112, PlayerErrorPolicy.nextLowerQuality(qualities, 120))
        assertEquals(32, PlayerErrorPolicy.nextLowerQuality(qualities, 64))
        // 已经是最低档、列表为空、当前档位未知都不降
        assertEquals(0, PlayerErrorPolicy.nextLowerQuality(qualities, 16))
        assertEquals(0, PlayerErrorPolicy.nextLowerQuality(emptyList(), 80))
        assertEquals(0, PlayerErrorPolicy.nextLowerQuality(qualities, 0))
        // 非正数与重复档位不参与
        assertEquals(64, PlayerErrorPolicy.nextLowerQuality(listOf(0, -8, 64, 64), 80))
    }

    @Test
    fun `自动降清晰度只在在线点播且有预算时触发`() {
        assertTrue(PlayerErrorPolicy.shouldAutoSwitchQuality(10000, 0, true, false, false, 0))
        assertTrue(PlayerErrorPolicy.shouldAutoSwitchQuality(1, 10000, true, false, false, 1))
        assertFalse(PlayerErrorPolicy.shouldAutoSwitchQuality(10000, 0, true, false, false, 2))
        assertFalse(PlayerErrorPolicy.shouldAutoSwitchQuality(-10000, 0, true, false, false, 0))
        assertFalse(PlayerErrorPolicy.shouldAutoSwitchQuality(10000, 0, false, false, false, 0))
        assertFalse(PlayerErrorPolicy.shouldAutoSwitchQuality(10000, 0, true, true, false, 0))
        assertFalse(PlayerErrorPolicy.shouldAutoSwitchQuality(10000, 0, true, false, true, 0))
    }

    @Test
    fun `认不出的错误兜底为未知`() {
        assertEquals(
            PlayerErrorPolicy.Kind.UNKNOWN,
            PlayerErrorPolicy.classify(1, 0, isOnline = true, hasUrl = true)
        )
    }

    // ---- 自动重试预算 ----

    @Test
    fun `在线视频最多静默重试两次`() {
        assertTrue(PlayerErrorPolicy.shouldAutoRetry(isOnline = true, used = 0))
        assertTrue(PlayerErrorPolicy.shouldAutoRetry(isOnline = true, used = 1))
        // 第 3 次不再重试，改为弹引导（用户口径：重试 2 次仍失败才引导）
        assertFalse(PlayerErrorPolicy.shouldAutoRetry(isOnline = true, used = 2))
        assertFalse(PlayerErrorPolicy.shouldAutoRetry(isOnline = true, used = 3))
    }

    @Test
    fun `本地文件不做静默重试`() {
        // 文件没了 / 编码不支持，重建播放器解决不了，重试只会让用户多等
        assertFalse(PlayerErrorPolicy.shouldAutoRetry(isOnline = false, used = 0))
    }

    @Test
    fun `只有网络与源端问题值得重新取流`() {
        assertTrue(PlayerErrorPolicy.isRetryableKind(PlayerErrorPolicy.Kind.NETWORK))
        assertTrue(PlayerErrorPolicy.isRetryableKind(PlayerErrorPolicy.Kind.SOURCE_REJECTED))
        assertTrue(PlayerErrorPolicy.isRetryableKind(PlayerErrorPolicy.Kind.UNKNOWN))
        // 地址空着没有可重试的东西；文件没了、格式解不开，重取同一个源也是白等
        assertFalse(PlayerErrorPolicy.isRetryableKind(PlayerErrorPolicy.Kind.NO_URL))
        assertFalse(PlayerErrorPolicy.isRetryableKind(PlayerErrorPolicy.Kind.NO_FILE))
        assertFalse(PlayerErrorPolicy.isRetryableKind(PlayerErrorPolicy.Kind.DECODE))
    }

    @Test
    fun `重试退避单调递增且有上限`() {
        assertEquals(800L, PlayerErrorPolicy.retryDelayMs(1))
        assertEquals(1600L, PlayerErrorPolicy.retryDelayMs(2))
        // 冒失传 0 或负数也不许瞬间连打
        assertEquals(800L, PlayerErrorPolicy.retryDelayMs(0))
        assertEquals(1600L, PlayerErrorPolicy.retryDelayMs(9))
    }

    // ---- 引导入口 ----

    @Test
    fun `在线点播多档时给重试换清晰度和退出`() {
        val actions = PlayerErrorPolicy.guideActions(isOnline = true, isLive = false, qualityCount = 3)
        assertEquals(
            listOf(
                PlayerErrorPolicy.Action.RETRY,
                PlayerErrorPolicy.Action.SWITCH_QUALITY,
                PlayerErrorPolicy.Action.EXIT
            ),
            actions
        )
    }

    @Test
    fun `直播没有换清晰度只有重试和退出`() {
        assertEquals(
            listOf(PlayerErrorPolicy.Action.RETRY, PlayerErrorPolicy.Action.EXIT),
            PlayerErrorPolicy.guideActions(isOnline = true, isLive = true, qualityCount = 5)
        )
    }

    @Test
    fun `本地文件与唯一档位都不给换清晰度`() {
        assertEquals(
            listOf(PlayerErrorPolicy.Action.RETRY, PlayerErrorPolicy.Action.EXIT),
            PlayerErrorPolicy.guideActions(isOnline = false, isLive = false, qualityCount = 3)
        )
        assertEquals(
            listOf(PlayerErrorPolicy.Action.RETRY, PlayerErrorPolicy.Action.EXIT),
            PlayerErrorPolicy.guideActions(isOnline = true, isLive = false, qualityCount = 1)
        )
    }

    // ---- 地址判据 ----

    @Test
    fun `空白地址不许交给播放器`() {
        assertTrue(PlayerErrorPolicy.isBlankUrl(null))
        assertTrue(PlayerErrorPolicy.isBlankUrl(""))
        assertTrue(PlayerErrorPolicy.isBlankUrl("   "))
        assertFalse(PlayerErrorPolicy.isBlankUrl("https://example.com/a.m4s"))
    }

    @Test
    fun `地址解析只取host不取查询串`() {
        val url = "https://upos-sz-mirrorcos.bilivideo.com:443/x/y.m4s?e=12345&deadline=9999&uipk=5"
        assertEquals("https", PlayerErrorPolicy.schemeOf(url))
        assertEquals("upos-sz-mirrorcos.bilivideo.com", PlayerErrorPolicy.hostOf(url))
        assertTrue(PlayerErrorPolicy.hasQuery(url))
        assertNull(PlayerErrorPolicy.hostOf(""))
        assertNull(PlayerErrorPolicy.schemeOf("本地文件.mp4"))
    }

    @Test
    fun `userinfo不算host的一部分`() {
        assertEquals("cdn.example.com", PlayerErrorPolicy.hostOf("https://user:pass@cdn.example.com/a"))
    }

    @Test
    fun `PCDN节点能被认出来`() {
        assertTrue(PlayerErrorPolicy.isPcdnHost("xy1x2y3.edge.mountaintoys.cn"))
        assertTrue(PlayerErrorPolicy.isPcdnHost("upos-sz-mirrorcos.mcdn.bilivideo.com"))
        assertTrue(PlayerErrorPolicy.isPcdnHost("abc.szbdyd.com"))
        assertFalse(PlayerErrorPolicy.isPcdnHost("upos-sz-mirrorcos.bilivideo.com"))
        assertFalse(PlayerErrorPolicy.isPcdnHost(null))
    }

    // ---- 诊断串 ----

    @Test
    fun `诊断串只留地址轮廓不含签名参数`() {
        val url = "https://xy1x2y3.edge.mountaintoys.cn/v/a.m4s?e=12345&deadline=9999&sign=SECRET"
        val line = PlayerErrorPolicy.describeContext(
            url = url,
            isOnline = true,
            isLive = false,
            quality = 80,
            loggedIn = false,
            what = 1,
            extra = -10000
        )
        // 能用来判断"是取流问题还是节点问题"的字段要在
        assertTrue(line, line.contains("host=xy1x2y3.edge.mountaintoys.cn"))
        assertTrue(line, line.contains("scheme=https"))
        assertTrue(line, line.contains("query=有"))
        assertTrue(line, line.contains("pcdn=true"))
        assertTrue(line, line.contains("kind=SOURCE_REJECTED"))
        assertTrue(line, line.contains("qn=80"))
        assertTrue(line, line.contains("登录=否"))
        // 签名与过期时间这些凭证类内容一个都不许落盘
        assertFalse(line, line.contains("12345"))
        assertFalse(line, line.contains("SECRET"))
        assertFalse(line, line.contains("deadline="))
    }

    @Test
    fun `空地址的诊断串不会拼出半截域名`() {
        val line = PlayerErrorPolicy.describeContext(
            url = null,
            isOnline = true,
            isLive = false,
            quality = 64,
            loggedIn = true,
            what = 1,
            extra = -10000
        )
        assertTrue(line, line.contains("host=无"))
        assertTrue(line, line.contains("scheme=无"))
        assertTrue(line, line.contains("kind=NO_URL"))
        assertTrue(line, line.contains("登录=是"))
    }
}
