package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 缓存标题「还在不在盘上」的批量判定（反馈 #211）。
 *
 * 这里钉的是**语义与重构前完全一致**：候选路径任一存在目录才算数、同名普通文件不算、
 * 标题里带分隔符时仍能找到落得更深的那层。性能优化本身（上千次 stat → 每个根一次 list）
 * 没有可断言的副作用，只能靠这几条保证没有改坏行为。
 */
class CacheTitleExistenceTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun 根下存在的标题才算数() {
        val root = temp.newFolder("root")
        File(root, "标题A").mkdirs()
        File(root, "标题B").mkdirs()

        val count = CacheTitleExistence.countExisting(
            root, emptyList(), listOf("标题A", "标题C", "标题B")
        )
        assertEquals(2, count)
    }

    @Test
    fun 同名普通文件不算目录() {
        val root = temp.newFolder("root")
        File(root, "标题A").writeText("这不是目录")

        assertEquals(0, CacheTitleExistence.countExisting(root, emptyList(), listOf("标题A")))
    }

    @Test
    fun 外部根里的同名目录也算数() {
        val root = temp.newFolder("root")
        val external = temp.newFolder("external")
        File(external, "标题A").mkdirs()

        assertEquals(
            1,
            CacheTitleExistence.countExisting(root, listOf(external), listOf("标题A"))
        )
    }

    @Test
    fun 标题清洗后才匹配外部根() {
        // FileUtil.stringToFile 会把半角斜杠换成全角，外部根里存的就是清洗后的名字
        val root = temp.newFolder("root")
        val external = temp.newFolder("external")
        File(external, "a／b").mkdirs()

        assertEquals(
            1,
            CacheTitleExistence.countExisting(root, listOf(external), listOf("a/b"))
        )
    }

    @Test
    fun 标题带分隔符时落到更深一层仍能找到() {
        val root = temp.newFolder("root")
        File(root, "a/b").mkdirs()

        assertEquals(
            1,
            CacheTitleExistence.countExisting(root, emptyList(), listOf("a/b"))
        )
    }

    @Test
    fun 空标题集合返回零() {
        val root = temp.newFolder("root")

        assertEquals(0, CacheTitleExistence.countExisting(root, emptyList(), emptyList()))
    }

    @Test
    fun 根目录不存在时返回零() {
        val missing = File(temp.root, "根本不存在的目录")

        assertEquals(0, CacheTitleExistence.countExisting(missing, emptyList(), listOf("x")))
    }

    @Test
    fun 整页索引复用创建时的根目录列表() {
        val root = temp.newFolder("root")
        File(root, "已有").mkdirs()
        val index = CacheTitleExistence.prepare(root, emptyList())
        File(root, "后创建").mkdirs()

        assertEquals(1, index.countExisting(listOf("已有")))
        assertEquals(0, index.countExisting(listOf("后创建")))
        // 新一轮显式重建索引仍能看到新目录，快照不是全局缓存。
        assertEquals(1, CacheTitleExistence.countExisting(root, emptyList(), listOf("后创建")))
    }
}
