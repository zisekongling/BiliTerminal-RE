package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.model.VideoCard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 推荐视频跨刷新 / 跨会话去重库与策略的纯 JVM 单测。
 */
class RecommendDedupStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        RecommendDedupStore.resetForTest()
    }

    @After
    fun tearDown() {
        RecommendDedupStore.resetForTest()
    }

    private fun card(bvid: String, upMid: Long = 100L, title: String = "标题-$bvid"): VideoCard =
        VideoCard().apply {
            this.bvid = bvid
            this.upMid = upMid
            this.title = title
        }

    @Test
    fun prefs_dedupIsEnabledByDefault() {
        assertTrue("推荐视频去重必须默认打开", RecommendPrefs.DEDUP_DEFAULT)
        assertTrue("未写入 SP 时默认返回 true", RecommendPrefs.dedupEnabled())
    }

    @Test
    fun maxSize_is1000() {
        assertEquals("去重上限应为 1000 条", 1000, RecommendDedupStore.MAX_SIZE)
    }

    @Test
    fun filterBatch_enabledDropsHistoryBvidAndSameUpTitle() {
        val history = RecommendDedupStore.History(
            bvids = setOf("BV_OLD"),
            titles = setOf("42|重复标题")
        )
        val sessionBvids = setOf("BV_CUR")
        val sessionTitles = setOf("7|当前标题")
        val input = listOf(
            card(""),
            card("BV_CUR", 1L, "别的标题"),
            card("BV_CUR_DUP_TITLE", 7L, "当前标题"),
            card("BV_OLD", 2L, "新标题"),
            card("BV_REUPLOAD", 42L, "重复标题"),
            card("BV_DIFF_UP", 99L, "重复标题"),
            card("BV_NEW", 5L, "全新视频"),
            card("BV_NEW", 5L, "批内重复")
        )

        val result = RecommendDedupStore.filterBatch(
            cards = input,
            sessionBvids = sessionBvids,
            sessionTitles = sessionTitles,
            history = history,
            dedupEnabled = true
        )

        assertTrue("应标记命中历史去重", result.droppedByHistory)
        assertEquals(
            "严格结果只保留未在当前列表且未在历史中的卡片",
            listOf("BV_DIFF_UP", "BV_NEW"),
            result.fresh.map { it.bvid }
        )
        assertEquals(
            "sessionFresh 保留仅排除当前列表/批内重复的候选（用于首屏防白屏兜底）",
            listOf("BV_OLD", "BV_REUPLOAD", "BV_DIFF_UP", "BV_NEW"),
            result.sessionFresh.map { it.bvid }
        )
    }

    @Test
    fun filterBatch_disabledSkipsHistoryButStillDedupesCurrentList() {
        val history = RecommendDedupStore.History(
            bvids = setOf("BV_OLD"),
            titles = setOf("42|重复标题")
        )
        val input = listOf(
            card("BV_CUR", 1L, "A"),
            card("BV_OLD", 2L, "B"),
            card("BV_REUPLOAD", 42L, "重复标题"),
            card("BV_OLD", 2L, "批内重复")
        )

        val result = RecommendDedupStore.filterBatch(
            cards = input,
            sessionBvids = setOf("BV_CUR"),
            sessionTitles = emptySet(),
            history = history,
            dedupEnabled = false
        )

        assertFalse("关去重时不标记历史拦截", result.droppedByHistory)
        assertEquals(
            "关去重时允许命中历史的视频重新出现，但仍过滤当前列表与批内重复",
            listOf("BV_OLD", "BV_REUPLOAD"),
            result.fresh.map { it.bvid }
        )
        assertEquals(result.sessionFresh.map { it.bvid }, result.fresh.map { it.bvid })
    }

    @Test
    fun filterBatch_allHistoryHitLeavesFreshEmptyAndSessionFreshPopulated() {
        val history = RecommendDedupStore.History(
            bvids = setOf("BV1", "BV2"),
            titles = emptySet()
        )
        val result = RecommendDedupStore.filterBatch(
            cards = listOf(card("BV1"), card("BV2")),
            sessionBvids = emptySet(),
            sessionTitles = emptySet(),
            history = history,
            dedupEnabled = true
        )
        assertTrue(result.fresh.isEmpty())
        assertTrue(result.droppedByHistory)
        assertEquals(listOf("BV1", "BV2"), result.sessionFresh.map { it.bvid })
    }

    @Test
    fun merge_enforcesFifoCapAndRefreshesRepeatedTail() {
        val first = RecommendDedupStore.merge(
            current = listOf("BV1", "BV2", "BV3"),
            incoming = listOf("BV4", "BV5"),
            maxSize = 4
        )
        assertEquals("超出 4 条应淘汰最旧的 BV1", listOf("BV2", "BV3", "BV4", "BV5"), first.toList())

        val refreshed = RecommendDedupStore.merge(
            current = first,
            incoming = listOf("BV2", "BV6"),
            maxSize = 4
        )
        assertEquals("重复项 BV2 刷新到队尾，最旧的 BV3 被淘汰", listOf("BV4", "BV5", "BV2", "BV6"), refreshed.toList())
    }

    @Test
    fun merge_capsAt1000ItemsByDefault() {
        val incoming = (1..1205).map { "BV$it" }
        val merged = RecommendDedupStore.merge(emptyList(), incoming)
        assertEquals(1000, merged.size)
        assertFalse("最旧的 BV1 应被淘汰", merged.contains("BV1"))
        assertFalse("第 205 条应被淘汰", merged.contains("BV205"))
        assertTrue("第 206 条起保留", merged.contains("BV206"))
        assertTrue("最新的第 1205 条保留", merged.contains("BV1205"))
    }

    @Test
    fun encodeDecode_roundTripsSpecialCharactersAndToleratesCorruption() {
        val bvids = listOf("BV1xx", "BV2yy")
        val titles = listOf("100|带,逗号\"引号\n换行|竖线🔥")
        val encoded = RecommendDedupStore.encode(bvids, titles)
        val (decodedB, decodedT) = RecommendDedupStore.decode(encoded)
        assertEquals(bvids, decodedB.toList())
        assertEquals(titles, decodedT.toList())

        val (badB, badT) = RecommendDedupStore.decode("{broken json")
        assertTrue(badB.isEmpty() && badT.isEmpty())

        val (wrongVerB, wrongVerT) = RecommendDedupStore.decode("""{"v":99,"b":["BV1"],"t":["1|a"]}""")
        assertTrue(wrongVerB.isEmpty() && wrongVerT.isEmpty())
    }

    @Test
    fun persistence_survivesColdReloadAndIsolatesAccounts() {
        val dir = tempFolder.newFolder("dedup")
        val directExecutor: (Runnable) -> Unit = { it.run() }

        RecommendDedupStore.recordAsyncToDir(
            dir,
            ownerMid = 1001L,
            cards = listOf(card("BV_A1", 10L, "账号A视频")),
            executor = directExecutor
        )
        RecommendDedupStore.recordAsyncToDir(
            dir,
            ownerMid = 2002L,
            cards = listOf(card("BV_B1", 20L, "账号B视频")),
            executor = directExecutor
        )
        RecommendDedupStore.recordAsyncToDir(
            dir,
            ownerMid = -1L,
            cards = listOf(card("BV_GUEST", 30L, "游客视频")),
            executor = directExecutor
        )

        // 清空进程内热缓存，模拟重启冷加载
        RecommendDedupStore.resetForTest()

        val histA = RecommendDedupStore.loadFromDir(dir, 1001L)
        assertEquals(setOf("BV_A1"), histA.bvids)
        assertEquals(setOf("10|账号A视频"), histA.titles)

        val histB = RecommendDedupStore.loadFromDir(dir, 2002L)
        assertEquals(setOf("BV_B1"), histB.bvids)
        assertFalse("账号隔离：B 看不到 A 的记录", histB.bvids.contains("BV_A1"))

        val histGuest = RecommendDedupStore.loadFromDir(dir, 0L)
        assertEquals("负数与 0 都归一到游客槽", setOf("BV_GUEST"), histGuest.bvids)
    }

    @Test
    fun persistence_coldRecordMergesExistingDiskHistoryWithoutOverwriting() {
        val dir = tempFolder.newFolder("dedup_merge")
        val directExecutor: (Runnable) -> Unit = { it.run() }

        RecommendDedupStore.recordAsyncToDir(
            dir,
            ownerMid = 42L,
            cards = listOf(card("BV_FIRST", 1L, "第一批")),
            executor = directExecutor
        )

        // 清空热缓存后不先 load 直接写入第二批，应保留磁盘里的第一批
        RecommendDedupStore.resetForTest()
        RecommendDedupStore.recordAsyncToDir(
            dir,
            ownerMid = 42L,
            cards = listOf(card("BV_SECOND", 2L, "第二批")),
            executor = directExecutor
        )

        RecommendDedupStore.resetForTest()
        val loaded = RecommendDedupStore.loadFromDir(dir, 42L)
        assertEquals(setOf("BV_FIRST", "BV_SECOND"), loaded.bvids)
        assertEquals(setOf("1|第一批", "2|第二批"), loaded.titles)
    }

    @Test
    fun persistence_corruptedFileIsCleanedUpAndReturnsEmpty() {
        val dir = tempFolder.newFolder("dedup_corrupt")
        val file = RecommendDedupStore.fileIn(dir, 77L)
        file.writeText("not-json-at-all")
        assertTrue(file.exists())

        val loaded = RecommendDedupStore.loadFromDir(dir, 77L)
        assertTrue(loaded.isEmpty)
        assertFalse("坏文件应被静默清理", file.exists())
    }
}
