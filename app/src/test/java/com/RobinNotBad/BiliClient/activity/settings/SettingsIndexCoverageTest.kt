package com.RobinNotBad.BiliClient.activity.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「界面与外观」重做成 [AppearanceTree] 之后，设置总搜索里的外观条目全部由这张表派生，
 * 硬编码版已经删掉，所以这里不再按文案扫描源码，而是直接断言树本身。
 *
 * 纯 JVM 单测拿不到 Context，**只能断言 res id 层面的事**：不要在这里调 SettingsIndex.text()。
 */
class SettingsIndexCoverageTest {

    private val source = File(
        "src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt"
    ).readText()

    /** 去掉空白后的源码，用来断言「写法」而不受换行 / 缩进影响。 */
    private val compact = source.replace(Regex("\\s+"), "")

    private val groups = AppearanceTree.GROUPS
    private val nodes = AppearanceTree.NODES

    @Test
    fun `节点 id 全局唯一`() {
        val duplicated = nodes.groupBy { it.id }.filterValues { it.size > 1 }.keys
        assertTrue("节点 id 重复：$duplicated", duplicated.isEmpty())
        // id 是 node(id) 的唯一键，取不回来就说明表里写错了。
        for (node in nodes) {
            assertEquals("node(${node.id}) 取回的不是自己", node, AppearanceTree.node(node.id))
        }
    }

    @Test
    fun `一个 key 只能有一个入口`() {
        val keys = nodes.map { it.key }.filter { it.isNotEmpty() }
        val duplicated = keys.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue("同一个 key 出现在多个节点里：$duplicated", duplicated.isEmpty())
        // 成对输入的第二键同样对应一份落盘数据，不能和别的节点的 key 撞车。
        val clash = nodes.map { it.key2 }.filter { it.isNotEmpty() && it in keys.toSet() }
        assertTrue("key2 与某个节点的 key 撞车：$clash", clash.isEmpty())
    }

    @Test
    fun `每个节点与每个分组都有标题资源`() {
        // 只断言 title：desc 允许为 0（Kind.TITLE 这类纯标题行本来就没有描述）。
        for (group in groups) {
            assertTrue("分组 ${group.id} 没有标题资源", group.title != 0)
        }
        for (node in nodes) {
            assertTrue("节点 ${node.id} 没有标题资源", node.title != 0)
        }
    }

    @Test
    fun `每个分组都有节点且没有孤儿节点`() {
        for (group in groups) {
            assertTrue("分组 ${group.id} 没有任何节点", AppearanceTree.nodesOf(group.id).isNotEmpty())
            assertEquals("group(${group.id}) 取回的不是自己", group, AppearanceTree.group(group.id))
        }
        val declared = groups.map { it.id }.toSet()
        val used = nodes.map { it.group }.toSet()
        assertEquals("GROUPS 与 NODES 的分组集合不一致（孤儿节点或空分组）", declared, used)
    }

    @Test
    fun `灵动岛入口仍在树里且索引仍受功能总开关控制`() {
        assertTrue(
            "树里应当还有 gate = ISLAND_ENABLED 的灵动岛入口",
            nodes.any { it.gate == AppearanceTree.Gate.ISLAND_ENABLED }
        )
        assertTrue(
            "SettingsIndex 里的灵动岛条目必须跟着 IslandPolicy.FEATURE_ENABLED 一起出现 / 消失",
            source.contains("IslandPolicy.FEATURE_ENABLED")
        )
    }

    @Test
    fun `外观索引由树派生且高亮名与页内同源`() {
        assertTrue("外观索引应从 AppearanceTree.GROUPS 派生", compact.contains("AppearanceTree.GROUPS"))
        assertTrue("外观索引应遍历组内节点", compact.contains("AppearanceTree.nodesOf(group.id)"))
        // highlight 必须用 text(node.title)：设置页那一行的 SettingSection.name 取的是同一个 res id，
        // 换个写法就会跳过去但不高亮。
        assertTrue("highlight 必须用 text(node.title)", compact.contains("text(node.title)"))
    }

    @Test
    fun `索引不再跳向已废弃的 appearance 与 layout 分组`() {
        assertTrue("SettingsIndex 不应再引用 GROUP_APPEARANCE", !source.contains("GROUP_APPEARANCE"))
        assertTrue("SettingsIndex 不应再跳向已消失的 \"layout\" 分组", !source.contains("\"layout\""))
        // 「界面与外观」这个一级条目本身要留着：SettingMainActivity 的入口卡仍然用 "ui"。
        assertTrue("「界面与外观」一级条目必须保留", compact.contains("openGroup(a,\"ui\",groupUi)"))
    }

    @Test
    fun `翻译分组的叶子设置项会带上高亮名进入搜索`() {
        assertTrue(
            "翻译叶子项的名字来自门面 translateSettingsSearchLabels",
            compact.contains("OptionalFeatures.translateSettingsSearchLabels(")
        )
        assertTrue(
            "翻译叶子项命中后要带 label 高亮定位",
            compact.contains("openGroup(a,GROUP_TRANSLATE,translateTitle,label)")
        )
    }

    @Test
    fun `播放器设置收录表冠与弹幕可选附加项的搜索名`() {
        assertTrue(
            "表冠设置各行的名字来自 inputSettingsSearchLabels",
            compact.contains("OptionalFeatures.inputSettingsSearchLabels(")
        )
        assertTrue(
            "弹幕附加行要按 SettingSection.name 收录",
            compact.contains("OptionalFeatures.danmakuExtraSettingsRows(") && compact.contains(".map{it.name}")
        )
    }
}
