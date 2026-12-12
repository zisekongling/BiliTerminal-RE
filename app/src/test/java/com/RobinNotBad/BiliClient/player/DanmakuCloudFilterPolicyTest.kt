package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.DanmakuElem
import com.RobinNotBad.BiliClient.model.DanmakuFilterRule
import com.RobinNotBad.BiliClient.model.DanmakuFilterRuleType
import com.RobinNotBad.BiliClient.model.DmSegMobileReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 弹幕云屏蔽（账号规则 + 智能等级）的纯判据单测。
 *
 * 只钉三件事：**规则编译口径**（三桶怎么分类、坏正则怎么处理）、**命中口径**
 * （关键词区分大小写、正则不区分、UID 比哈希、等级比 weight）、**不做的事**
 * （放过自己的弹幕、空规则不误伤）。
 *
 * 真正的接线（解析层包装 + 窗口追加入口 + 直播不过滤）在 `DanmakuManager`，
 * 靠真机验证，不在单测范围。
 */
class DanmakuCloudFilterPolicyTest {

    private fun rule(type: Int, filter: String, id: Long = 1L) = DanmakuFilterRule(id, type, filter)

    private fun snapshot(vararg rules: DanmakuFilterRule, weight: Int = 0, ownMid: Long = 0L) =
        DanmakuCloudFilterPolicy.build(rules.toList(), weight, ownMid)

    @Test
    fun `没有任何规则且等级为 0 时是空快照`() {
        val snapshot = DanmakuCloudFilterPolicy.build(emptyList(), 0)
        assertTrue(snapshot.isEmpty)
        assertTrue(snapshot.rulesEmpty)
        assertFalse(snapshot.shouldDrop("随便一句话", null, 10))
        assertEquals(DanmakuCloudFilterPolicy.Snapshot.NONE.isEmpty, true)
    }

    @Test
    fun `只设了智能等级时也不算空快照`() {
        val snapshot = DanmakuCloudFilterPolicy.build(emptyList(), 5)
        assertFalse(snapshot.isEmpty)
        assertTrue(snapshot.rulesEmpty)
        assertTrue(snapshot.shouldDrop("正常弹幕", null, 3))
        assertFalse(snapshot.shouldDrop("正常弹幕", null, 5))
    }

    @Test
    fun `关键词按原样包含匹配且区分大小写`() {
        val snapshot = snapshot(rule(DanmakuFilterRuleType.KEYWORD, "SC"))
        assertTrue(snapshot.shouldDrop("这集真是 SC 高能", null, 0))
        // 与服务端口径一致：关键词不做归一化，大小写不同就不命中（本地"弹幕屏蔽词"才忽略大小写）
        assertFalse(snapshot.shouldDrop("这集真是 sc 高能", null, 0))
        assertFalse(snapshot.shouldDrop("完全不相关", null, 0))
    }

    @Test
    fun `正则剥掉斜杠外壳后再编译且不区分大小写`() {
        assertEquals("abc", DanmakuCloudFilterPolicy.stripRegexShell("/abc/"))
        assertEquals("a/b", DanmakuCloudFilterPolicy.stripRegexShell("/a/b/"))
        // 没有外壳时原样返回（服务端偶尔会存不带 // 的旧数据）
        assertEquals("abc", DanmakuCloudFilterPolicy.stripRegexShell("  abc  "))
        // 单个斜杠算不上外壳（与参考实现的正则 ^/(.*)/$ 一致）：原样留着，会被当普通字符
        assertEquals("/", DanmakuCloudFilterPolicy.stripRegexShell("/"))
        // 两个斜杠剥完是空模式，build() 会跳过它，否则空正则匹配一切、把弹幕全吞掉
        assertEquals("", DanmakuCloudFilterPolicy.stripRegexShell("//"))

        val snapshot = snapshot(rule(DanmakuFilterRuleType.REGEX, "/^a+bc$/"))
        assertTrue(snapshot.shouldDrop("AAABC", null, 0))
        assertFalse(snapshot.shouldDrop("xxabcxx", null, 0))
    }

    @Test
    fun `坏正则只丢自己不影响其它规则`() {
        val snapshot = snapshot(
            rule(DanmakuFilterRuleType.REGEX, "/[unclosed/", 1L),
            rule(DanmakuFilterRuleType.KEYWORD, "广告", 2L)
        )
        // 坏正则被跳过后仍然只剩关键词那一条
        assertEquals(1, snapshot.keywords.size)
        assertEquals(0, snapshot.regexes.size)
        assertTrue(snapshot.shouldDrop("这是广告", null, 0))
    }

    @Test
    fun `超长正则不编译`() {
        val tooLong = "/" + "a".repeat(DanmakuCloudFilterPolicy.MAX_REGEX_LENGTH + 1) + "/"
        val snapshot = snapshot(rule(DanmakuFilterRuleType.REGEX, tooLong))
        assertTrue(snapshot.regexes.isEmpty())
        assertFalse(snapshot.shouldDrop("aaaa", null, 0))
    }

    @Test
    fun `用户规则比对发送者哈希并与前导零大小写无关`() {
        val hash = DanmakuSelfStylePolicy.hexHash(123456L)
        val snapshot = snapshot(rule(DanmakuFilterRuleType.UID, hash))
        assertTrue(snapshot.shouldDrop("我是这个人的弹幕", hash, 0))
        // XML 侧可能给带前导零的大写写法，归一化后应当同样命中
        assertTrue(snapshot.shouldDrop("同一人", "0" + hash.uppercase(), 0))
        assertFalse(snapshot.shouldDrop("别人", "deadbeef", 0))
        assertFalse(snapshot.shouldDrop(null, null, 0))
    }

    @Test
    fun `本人弹幕一律不屏蔽`() {
        val ownMid = 9527L
        val ownHash = DanmakuSelfStylePolicy.hexHash(ownMid)
        val snapshot = DanmakuCloudFilterPolicy.build(
            listOf(
                rule(DanmakuFilterRuleType.KEYWORD, "高能"),
                rule(DanmakuFilterRuleType.UID, ownHash, 2L)
            ),
            0,
            ownMid
        )
        // 自己发的：既不吃关键词，也不吃"屏蔽这个 UID"
        assertFalse(snapshot.shouldDrop("高能预警", ownHash, 0))
        // 别人发的同一个词照拦
        assertTrue(snapshot.shouldDrop("高能预警", "deadbeef", 0))
    }

    @Test
    fun `等级未知的来源不参与等级过滤`() {
        val snapshot = snapshot(weight = 6)
        // 解析层拿不到 weight 时传 WEIGHT_UNKNOWN，不能因此把所有弹幕都判成"低于等级"
        assertFalse(
            snapshot.shouldDrop("解析阶段", null, DanmakuCloudFilterPolicy.WEIGHT_UNKNOWN)
        )
        assertTrue(snapshot.shouldDrop("追加阶段", null, 5))
    }

    @Test
    fun `等级越界被钳到 0 到 10`() {
        assertEquals(0, DanmakuCloudFilterPolicy.clampWeight(-3))
        assertEquals(DanmakuCloudFilterPolicy.MAX_WEIGHT, DanmakuCloudFilterPolicy.clampWeight(99))
        assertEquals(7, DanmakuCloudFilterPolicy.clampWeight(7))
        assertEquals(
            DanmakuCloudFilterPolicy.MAX_WEIGHT,
            DanmakuCloudFilterPolicy.build(emptyList(), 42).weightThreshold
        )
    }

    @Test
    fun `UID 输入转成服务端要的十六进制哈希`() {
        val expected = DanmakuSelfStylePolicy.hexHash(123456L)
        assertEquals(expected, DanmakuCloudFilterPolicy.uidToFilter("123456"))
        assertEquals(expected, DanmakuCloudFilterPolicy.uidToFilter(" 123456 "))
        assertNull(DanmakuCloudFilterPolicy.uidToFilter("abc"))
        assertNull(DanmakuCloudFilterPolicy.uidToFilter("0"))
        assertNull(DanmakuCloudFilterPolicy.uidToFilter(""))
        assertNull(DanmakuCloudFilterPolicy.uidToFilter("-1"))
    }

    @Test
    fun `规则 JSON 往返与服务端口径一致`() {
        val raw = """[
            {"id":11,"type":0,"filter":"广告"},
            {"id":12,"type":1,"filter":"/^a+bc$/"},
            {"id":13,"type":2,"filter":"83dcefb7"},
            {"id":14,"type":9,"filter":"未知类型应当丢弃"},
            {"id":15,"type":0,"filter":"   "}
        ]"""
        val rules = DanmakuFilterRule.listFromJson(raw)
        assertEquals(3, rules.size)
        assertEquals(DanmakuFilterRuleType.KEYWORD, rules[0].type)
        assertEquals(12L, rules[1].id)
        assertEquals("/^a+bc$/", rules[1].filter)

        // 缓存写回再读出来必须一模一样（本地缓存就是靠这个往返兜住断网场景）
        val json = org.json.JSONArray()
        for (rule in rules) json.put(rule.toJson())
        val again = DanmakuFilterRule.listFromJson(json.toString())
        assertEquals(rules, again)
    }

    @Test
    fun `坏 JSON 当成没有规则而不是崩溃`() {
        assertTrue(DanmakuFilterRule.listFromJson("not json").isEmpty())
        // 两个重载都收 null，必须显式标注类型，否则编译器判不了调哪个
        assertTrue(DanmakuFilterRule.listFromJson(null as String?).isEmpty())
        assertTrue(DanmakuFilterRule.listFromJson("").isEmpty())
        assertTrue(DanmakuFilterRule.listFromJson("""{"rule":[]}""").isEmpty())
    }

    // ---------- 等级过滤分段（首窗口用：解析层拿不到 weight） ----------

    private fun elem(weight: Int): DanmakuElem = DanmakuElem(
        1L, 0, 1, 25, 0xFFFFFF, "hash", "text", 0L, weight, "", 0, "1", 0, ""
    )

    private fun segment(vararg weights: Int): DmSegMobileReply =
        DmSegMobileReply(weights.map { elem(it) }.toMutableList())

    @Test
    fun `等级过滤丢掉低档弹幕且不改入参`() {
        val source = segment(0, 5, 2, 10)
        val filtered = DanmakuCloudFilterPolicy.filterSegmentByWeight(source, 3)
        assertEquals(listOf(5, 10), filtered.elems.map { it.weight })
        // 原分段不能被就地改：同一份还被窗口加载器 / 磁盘缓存持有
        assertEquals(listOf(0, 5, 2, 10), source.elems.map { it.weight })
    }

    @Test
    fun `等级过滤不需要时原样返回`() {
        val source = segment(5, 6)
        assertSame("阈值 0 不该新建对象", source, DanmakuCloudFilterPolicy.filterSegmentByWeight(source, 0))
        assertSame("全部达标也不该新建对象", source, DanmakuCloudFilterPolicy.filterSegmentByWeight(source, 3))
        // 负阈值（来源拿不到等级时的同口径）按 0 处理
        assertSame(source, DanmakuCloudFilterPolicy.filterSegmentByWeight(source, -1))
    }

    @Test
    fun `整段被滤空时返回空列表段`() {
        val filtered = DanmakuCloudFilterPolicy.filterSegmentByWeight(segment(0, 1), 5)
        assertTrue(filtered.elems.isEmpty())
    }

    @Test
    fun `批量等级过滤同样不动入参`() {
        val a = segment(0, 9)
        val b = segment(1)
        val filtered = DanmakuCloudFilterPolicy.filterSegmentsByWeight(listOf(a, b), 5)
        assertEquals(listOf(9), filtered[0].elems.map { it.weight })
        assertTrue(filtered[1].elems.isEmpty())
        assertEquals(listOf(0, 9), a.elems.map { it.weight })
        assertEquals(listOf(1), b.elems.map { it.weight })
        // 阈值 0 / 空列表都原样返回
        assertSame(a, DanmakuCloudFilterPolicy.filterSegmentByWeight(a, 0))
        val empty = emptyList<DmSegMobileReply>()
        assertSame(empty, DanmakuCloudFilterPolicy.filterSegmentsByWeight(empty, 5))
    }
}
