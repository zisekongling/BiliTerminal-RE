package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.ui.widget.IslandPolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** 分组页的源码：与搜索索引共用同一个可见性判据，这里断言它没再自己另写一套。 */
    private val groupPageSource = File(
        "src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt"
    ).readText()

    /** 去掉空白后的源码，用来断言「写法」而不受换行 / 缩进影响。 */
    private val compact = source.replace(Regex("\\s+"), "")

    /** 播放器设置的任务子页目录：设置搜索里播放器各条目的名字来自这里。 */
    private val playerCatalog = File(
        "src/main/java/com/RobinNotBad/BiliClient/activity/settings/PlayerSettingsCatalog.kt"
    ).readText().replace(Regex("\\s+"), "")

    /** 播放器设置分组的组装处：弹幕可选附加行在这里并入弹幕组。 */
    private val playerGroups = File(
        "src/main/java/com/RobinNotBad/BiliClient/player/PlayerSettingsGroups.kt"
    ).readText().replace(Regex("\\s+"), "")

    private val groups = AppearanceTree.GROUPS
    private val nodes = AppearanceTree.NODES

    @Test
    fun `圆屏适配二级页入口及内部细粒度开关均是独立搜索目标`() {
        val entry = AppearanceTree.node("round_adapt")!!
        assertEquals(AppearanceTree.GROUP_LAYOUT, entry.group)
        assertEquals(AppearanceTree.Kind.NAV, entry.kind)
        assertEquals(AppearanceTree.Effect.OPEN_ROUND_ADAPT, entry.effect)
        assertEquals(GROUP_ROUND_ADAPT, entry.navTarget)
        assertTrue("SettingsIndex 必须索引 GROUP_ROUND_ADAPT 路径", compact.contains("titles[GROUP_ROUND_ADAPT]"))
        for (itemId in listOf(
            "round_enable_all",
            "round_disable_all",
            "round_general",
            "round_list",
            "round_player_controls",
            "round_player_video_fit",
            "round_media_layout",
            "round_dialog_image"
        )) {
            assertTrue("SettingsIndex 缺少圆屏适配子页条目 $itemId", compact.contains("item(GROUP_ROUND_ADAPT,\"$itemId\""))
        }
        assertTrue("圆屏列表必须在二级页索引中带独立搜索别名", source.contains("圆屏列表"))
        assertTrue("SettingGroupActivity 必须路由 GROUP_ROUND_ADAPT", groupPageSource.contains("GROUP_ROUND_ADAPT -> buildRoundAdaptGroup()"))
        val setupSource = File("src/main/java/com/RobinNotBad/BiliClient/activity/settings/setup/SetupUIActivity.kt").readText()
        assertTrue("SetupUIActivity 必须跳往 GROUP_ROUND_ADAPT 二级页", setupSource.contains("GROUP_ROUND_ADAPT"))
        assertTrue("引导页重置须关闭全部圆屏适配", setupSource.contains("RoundScreenCompat.applyAllRoundAdaptations(false)"))
    }

    @Test
    fun `弹窗与图片查看器的索引和设置行使用同一独立键且参与布局重置`() {
        val key = "SettingsKeys.UI_ROUND_DIALOG_IMAGE"
        assertTrue(compact.contains("item(GROUP_ROUND_ADAPT,\"round_dialog_image\"," +
            "R.string.setting_round_dialog_image,R.string.desc_round_dialog_image,$key,"))
        val group = groupPageSource.substringAfter("private fun buildRoundAdaptGroup() {")
            .substringBefore("\n    }").replace(Regex("\\s+"), "")
        assertEquals(6, Regex("switch\\(").findAll(group).count())
        assertTrue(group.contains("switch(getString(R.string.setting_round_dialog_image)," +
            "getString(R.string.desc_round_dialog_image),$key,RoundScreenCompat.isDialogImageRoundEnabled(this)"))
        val reset = groupPageSource.substringAfter("private fun resetLayout() {").substringBefore("\n    }")
        assertTrue(reset.contains("SharedPreferencesUtil.putBoolean($key, false)"))
    }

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
        val declared = groups.map { it.id }.toSet() + AppearanceTree.GROUP_UI
        val used = nodes.map { it.group }.toSet()
        assertEquals("GROUPS 与 NODES 的分组集合不一致（孤儿节点或空分组）", declared, used)
    }

    @Test
    fun `灵动岛入口仍在树里且搜索与分组页共用同一个可见性判据`() {
        val island = nodes.firstOrNull { it.gate == AppearanceTree.Gate.ISLAND_ENABLED }
        assertTrue("树里应当还有 gate = ISLAND_ENABLED 的灵动岛入口", island != null)
        // 总闸关着时 isNodeVisible 必须把它挡掉；默认参数也要真的接上 IslandPolicy.FEATURE_ENABLED。
        assertFalse(
            "总闸关着时灵动岛入口不应可见",
            AppearanceTree.isNodeVisible(island!!, liquid = false, island = false)
        )
        assertTrue(
            "isNodeVisible 的默认 island 参数必须读 IslandPolicy.FEATURE_ENABLED",
            AppearanceTree.isNodeVisible(island, liquid = false) == IslandPolicy.FEATURE_ENABLED
        )
        assertTrue(
            "SettingsIndex 必须用 AppearanceTree.visibleNodesOf 取可见条目（不能直接 nodesOf）",
            compact.contains("AppearanceTree.visibleNodesOf(group.id)") && !compact.contains("AppearanceTree.nodesOf(group.id)")
        )
        assertTrue(
            "分组页也必须用 AppearanceTree.visibleNodesOf，不能再自己 gateOpen",
            groupPageSource.contains("AppearanceTree.visibleNodesOf(groupId)") && !groupPageSource.contains("gateOpen")
        )
    }

    @Test
    fun `莫奈调色板仅在旧系统开启取色时显示并紧跟开关`() {
        val theme = AppearanceTree.nodesOf(AppearanceTree.GROUP_THEME)
        val palette = theme.single { it.id == "monet_palette" }
        assertEquals(theme.indexOfFirst { it.id == "monet_color" } + 1, theme.indexOf(palette))
        for (sdk in listOf(19, 30, 31, 35)) {
            assertFalse(AppearanceTree.isNodeVisible(palette, sdk = sdk, monet = false))
            assertEquals(sdk < 31, AppearanceTree.isNodeVisible(palette, sdk = sdk, monet = true))
        }
    }

    @Test
    fun `液态玻璃开启时旧的玻璃质感与预设从页面和搜索一起隐藏`() {
        val glass = nodes.filter {
            it.effect == AppearanceTree.Effect.GLASS || it.effect == AppearanceTree.Effect.GLASS_PRESET
        }
        assertEquals("树里应当还有玻璃质感开关与预设两行", 2, glass.size)
        for (node in glass) {
            assertFalse("液态玻璃开启时应隐藏 ${node.id}", AppearanceTree.isNodeVisible(node, liquid = true))
            assertTrue("液态玻璃关闭时应显示 ${node.id}", AppearanceTree.isNodeVisible(node, liquid = false))
        }
        val switch = AppearanceTree.node("liquid_glass")
        assertTrue("树里应有液态玻璃开关节点", switch != null)
        assertTrue("液态玻璃开关自身不能因液态玻璃开启而被隐藏", AppearanceTree.isNodeVisible(switch!!, liquid = true))
    }

    @Test
    fun `外观索引由树派生且高亮名与页内同源`() {
        assertTrue("外观索引应从 AppearanceTree.GROUPS 派生", compact.contains("AppearanceTree.GROUPS"))
        assertTrue("外观索引应遍历组内可见节点", compact.contains("AppearanceTree.visibleNodesOf(group.id)"))
        // highlight 必须用 text(node.title)：设置页那一行的 SettingSection.name 取的是同一个 res id，
        // 换个写法就会跳过去但不高亮。
        assertTrue("highlight 必须用 text(node.title)", compact.contains("text(node.title)"))
    }

    @Test
    fun `索引不再跳向已废弃的 appearance 与 layout 分组`() {
        assertTrue("SettingsIndex 不应再引用 GROUP_APPEARANCE", !source.contains("GROUP_APPEARANCE"))
        assertTrue("SettingsIndex 不应再跳向已消失的 \"layout\" 分组", !source.contains("\"layout\""))
        // 「外观与字体」这个一级条目本身要留着：SettingMainActivity 的入口卡仍然用 "ui"。
        assertTrue("「外观与字体」一级条目必须保留", compact.contains("group(\"ui\",R.string.reorganize_ui,"))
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
            "播放器设置索引应取自 PlayerSettingsCatalog.entries",
            compact.contains("PlayerSettingsCatalog.entries(context)")
        )
        assertTrue(
            "弹幕可选附加行仍应并入播放器设置分组",
            playerGroups.contains("OptionalFeatures.danmakuExtraSettingsRows(context)")
        )
        assertTrue(
            "弹幕附加行要按 SettingSection.name 收录进搜索",
            playerCatalog.contains("SettingsIndex.Entry(row.name,desc,keywords")
        )
    }
}
