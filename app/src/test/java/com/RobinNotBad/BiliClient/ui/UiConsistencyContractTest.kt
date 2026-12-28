package com.RobinNotBad.BiliClient.ui

import com.RobinNotBad.BiliClient.activity.settings.AppearanceTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 界面一致性反馈的布局守卫（26.12.17 反馈探查）。
 *
 * 这些不是“像素好不好看”的 L2 验收，而是能从布局 XML 直接读出的规范：
 * 同一语义必须走同一个 ReBili 外观角色，底部同类操作不能一半主题色一半灰色。
 * 纯 JVM 单测，Gradle 单测工作目录为 `app/`。
 *
 * 对应反馈：
 * - #568 / #588 / #629 / #592：设置页标题、行标题、说明的字号/字重各写一套；
 * - #567：设置开关已有 `Widget.ReBili.SettingsSwitch`，这里守住别再退回默认开关；
 * - #595：列表底部多选操作条里「听全部」是主题色，其余同类文字操作都是灰色。
 *
 * **本文件故意不是全绿基线**：它新增时就是要让上面几处现存不一致变红，
 * 之后修布局才允许逐项转绿。不要把断言放宽成“出现任意 textAppearance”或“任意 textColor”，
 * 那样恰好放过反馈里暴露的问题。
 */
class UiConsistencyContractTest {

    private val layoutDir = File("src/main/res/layout")

    private fun layoutFiles(): List<File> {
        assertTrue("找不到布局目录：${layoutDir.absolutePath}", layoutDir.isDirectory)
        return layoutDir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }!!.sortedBy { it.name }
    }

    private fun parse(file: File): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(file)

    private fun Element.attr(ns: String, name: String): String? =
        getAttributeNS(ns, name).takeIf { it.isNotEmpty() }

    private fun Document.elements(): List<Element> {
        val nodes = getElementsByTagName("*")
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Document.elementById(id: String): Element? =
        elements().firstOrNull { el ->
            val raw = el.attr(ANDROID_NS, "id") ?: return@firstOrNull false
            raw.substringAfter('/') == id
        }

    /** 校验占位控件引用的布局，操作条和每个动作都必须实际存在。 */
    private fun Document.listBar(id: String): Element? {
        val stub = elementById(id + "Stub") ?: return null
        if (stub.tagName != "ViewStub") return null
        val layout = stub.attr(ANDROID_NS, "layout")?.removePrefix("@layout/") ?: return null
        return parse(File(layoutDir, "$layout.xml")).elementById(id)
    }

    private fun Element.descendantElements(): List<Element> {
        val out = ArrayList<Element>()
        fun visit(node: org.w3c.dom.Node) {
            var child = node.firstChild
            while (child != null) {
                if (child is Element) {
                    out += child
                    visit(child)
                }
                child = child.nextSibling
            }
        }
        visit(this)
        return out
    }

    private fun Element.shortName(): String = tagName.substringAfterLast('.')

    /**
     * 顶栏标题是一个语义角色，不是“每页各调一个顺眼的字号”。
     *
     * 所有 `@id/pageName` 都必须声明 `TextAppearance.ReBili.PageTitle`，且不能再挂一个直接
     * `android:textSize` 把这个角色覆盖掉（哪怕是 `@dimen/text_topbar` 也会脱离主题的角色值）。
     * 这是 #568/#588 中「设置各页顶栏大小/字重像来自两套设计」的静态表现。
     */
    @Test
    fun everyTopbarTitleUsesThePageTitleRoleWithoutOverridingItsSize() {
        val problems = ArrayList<String>()
        var titles = 0
        for (file in layoutFiles()) {
            val title = parse(file).elementById("pageName") ?: continue
            titles++
            val appearance = title.attr(ANDROID_NS, "textAppearance")
            if (appearance != PAGE_TITLE_APPEARANCE) {
                problems += "${file.name}: @id/pageName 的 textAppearance=" +
                    "${appearance ?: "<缺失>"}，应为 $PAGE_TITLE_APPEARANCE。" +
                    "各页顶栏标题应共用 PageTitle 角色（字号/字重/颜色随主题走）"
            }
            title.attr(ANDROID_NS, "textSize")?.let { size ->
                problems += "${file.name}: @id/pageName 另外硬写了 android:textSize=\"$size\"，" +
                    "覆盖了 PageTitle 角色；删掉这个直接字号"
            }
        }
        assertTrue("没有扫描到 @id/pageName，测试可能失效", titles > 40)
        assertEquals(
            "以下顶栏标题没有统一到 PageTitle 角色（反馈 #568/#588/#629）：\n" +
                problems.joinToString("\n"),
            0,
            problems.size
        )
    }

    /**
     * 设置项的「名称 / 说明」是两个固定文字角色。
     *
     * `item_menu_setting.xml` 是旧式自绘设置项：它现在连 textAppearance 都没有，直接 15sp/12sp。
     * 同一份设置列表里，新卡片用 CardTitle/CardCaption，旧行却是另一套字号，正是 #568 的成因。
     */
    @Test
    fun menuSettingRowsUseSemanticTitleAndCaptionRoles() {
        val file = File(layoutDir, "item_menu_setting.xml")
        assertTrue("找不到 ${file.absolutePath}", file.isFile)
        val doc = parse(file)
        val problems = ArrayList<String>()

        val expected = linkedMapOf(
            "item_name" to CARD_TITLE_APPEARANCE,
            "item_fixed" to CARD_CAPTION_APPEARANCE
        )
        for ((id, role) in expected) {
            val node = doc.elementById(id)
            if (node == null) {
                problems += "item_menu_setting.xml 缺少 @id/$id，契约可能已过期"
                continue
            }
            val actual = node.attr(ANDROID_NS, "textAppearance")
            if (actual != role) {
                problems += "item_menu_setting.xml: @id/$id 的 textAppearance=" +
                    "${actual ?: "<缺失>"}，应为 $role"
            }
        }
        assertEquals(
            "设置菜单行没有使用 ReBili 语义文字角色（反馈 #568）：\n" +
                problems.joinToString("\n"),
            0,
            problems.size
        )
    }

    /**
     * 设置卡片/设置菜单行里不许有字面 SP 字号。
     *
     * 这些布局已经大面积声明了 ReBili 的 textAppearance，却又在节点上写死 `12sp` / `14sp`，
     * 直接覆盖角色；也有旧行完全靠字面量。于是用户调「字体大小倍率」时，一部分文字跟着变、
     * 一部分纹丝不动，设置主页、账号页、详情页各像一套字号（#568 / #588）。
     * 输入框文字同样属于设置界面，一并要求走主题/尺寸角色，而不是散落的数字。
     */
    @Test
    fun settingsLayoutsDoNotHardcodeLiteralSpTextSizes() {
        val literalSp = Regex("""^\s*\d+(?:\.\d+)?sp\s*$""")
        val offenders = ArrayList<String>()
        for (file in layoutFiles()) {
            val name = file.name
            if (!(name.startsWith("cell_setting_") || name.startsWith("item_menu_setting"))) continue
            for (el in parse(file).elements()) {
                val raw = el.attr(ANDROID_NS, "textSize") ?: continue
                if (!literalSp.matches(raw)) continue
                val id = el.attr(ANDROID_NS, "id")?.substringAfter('/')?.let { "@id/$it" } ?: "(无 id)"
                offenders += "$name: ${el.shortName()} $id 写死 android:textSize=\"$raw\""
            }
        }
        assertEquals(
            "设置界面仍有字面 SP 字号，绕开 TextAppearance/尺寸角色（反馈 #568/#588）：\n" +
                offenders.distinct().sorted().joinToString("\n"),
            0,
            offenders.size
        )
    }

    /** 每个 MaterialSwitch 都必须用统一的 SettingsSwitch 样式（反馈 #567；正常情况下应保持全绿）。 */
    @Test
    fun everyMaterialSwitchUsesTheSettingsSwitchStyle() {
        val problems = ArrayList<String>()
        var switches = 0
        for (file in layoutFiles()) {
            for (el in parse(file).elements()) {
                if (!el.tagName.endsWith("MaterialSwitch")) continue
                switches++
                val style = el.getAttribute("style").takeIf { it.isNotEmpty() }
                if (style != SETTINGS_SWITCH_STYLE) {
                    problems += "${file.name}: MaterialSwitch 的 style=${style ?: "<缺失>"}，" +
                        "应为 $SETTINGS_SWITCH_STYLE"
                }
            }
        }
        // 26.12.28 引导页圆屏开关改为入口卡片后全仓布局共 9 个 MaterialSwitch
        assertTrue("只扫描到 $switches 个 MaterialSwitch，测试可能失效", switches >= 9)
        assertEquals(
            "有开关退回了默认 Material 样式，会和设置页其它开关尺寸/颜色不一致（反馈 #567）：\n" +
                problems.joinToString("\n"),
            0,
            problems.size
        )
    }

    /**
     * 会转的加载圈必须跟随主题主色，不能再让一部分页面回到框架默认黑色（反馈 #590）。
     *
     * 水平进度条是确定进度，不在此列；真正 indeterminate 的 ProgressBar 统一从主题取色。
     */
    @Test
    fun indeterminateProgressBarsUseThemePrimaryTint() {
        val problems = ArrayList<String>()
        var bars = 0
        for (file in layoutFiles()) {
            for (el in parse(file).elements()) {
                if (el.shortName() != "ProgressBar") continue
                if (el.getAttribute("style").contains("progressBarStyleHorizontal")) continue
                if (el.attr(ANDROID_NS, "indeterminate") == "false") continue
                bars++
                val id = el.attr(ANDROID_NS, "id")?.substringAfter('/') ?: "(无 id)"
                val tint = el.attr(ANDROID_NS, "indeterminateTint")
                if (tint != PRIMARY_TINT) {
                    problems += "${file.name}: $id 的 indeterminateTint=${tint ?: "<缺失>"}，应为 $PRIMARY_TINT"
                }
            }
        }
        assertTrue("只扫描到 $bars 个不定进度圈，测试可能失效", bars >= 5)
        assertEquals(
            "不定进度圈没有统一跟随主题主色，会和其它加载态一黑一彩（反馈 #590）：\n" +
                problems.joinToString("\n"),
            0,
            problems.size
        )
    }

    /**
     * 「界面大小」和「字体大小倍率」是同一种缩放设置，必须用同一种进入交互（反馈 #593）。
     *
     * 前者原先直接在行内改数值，后者是点进去弹输入框；这里锁住两项都走导航 + 输入弹窗。
     * 设置整理后字号倍率提到「外观与字体」首页，界面大小仍在「布局与尺寸」，
     * 两处分别断言所在页；「恢复默认 / 查看预览」仍在布局与尺寸页最上面。
     */
    @Test
    fun layoutScaleControlsShareOneInteractionAndRecoveryActionsComeFirst() {
        val nodes = AppearanceTree.nodesOf(AppearanceTree.GROUP_LAYOUT)
        val ids = nodes.map { it.id }
        assertTrue("布局与尺寸页缺少 ui_size，契约可能已过期", "ui_size" in ids)

        assertEquals(
            "「恢复默认 / 查看预览」应位于布局与尺寸页最上面，#593：实际顺序=$ids",
            listOf("layout_reset", "layout_preview"),
            ids.take(2)
        )
        val byId = nodes.associateBy { it.id }
        val uiSize = byId.getValue("ui_size")
        val fontScale = AppearanceTree.nodesOf(AppearanceTree.GROUP_UI).firstOrNull { it.id == "font_size_scale" }
        assertNotNull("外观与字体首页缺少 font_size_scale，契约可能已过期", fontScale)
        assertEquals(
            "界面大小与字体大小倍率应统一为点按进入输入弹窗，不能一个行内改、一个弹窗改（反馈 #593）",
            AppearanceTree.Kind.NAV,
            uiSize.kind
        )
        assertEquals(
            "界面大小与字体大小倍率的交互类型不一致（反馈 #593）",
            fontScale!!.kind,
            uiSize.kind
        )
        assertEquals(
            "字体大小倍率也应点按进入输入弹窗（反馈 #593）",
            AppearanceTree.Kind.NAV,
            fontScale.kind
        )
    }

    /**
     * 收藏夹的「听全部」是底栏的一等文字动作，不能只由 Activity 临时 new 出来并单独上色（反馈 #595）。
     * 布局里必须明明白白声明它，才能和「多选」共用同一份颜色/尺寸角色，也才能被上面的契约扫描到。
     */
    @Test
    fun multiEntryBarDeclaresListenAllAsALayoutAction() {
        val file = File(layoutDir, "activity_simple_refresh.xml")
        val doc = parse(file)
        val bar = doc.listBar("multiEntryBar")
        assertTrue("找不到 @id/multiEntryBar，契约可能已过期", bar != null)
        val actionIds = bar!!.descendantElements()
            .filter { it.tagName == "TextView" }
            .mapNotNull { it.attr(ANDROID_NS, "id")?.substringAfter('/') }
        assertTrue(
            "multiEntryBar 必须在布局里声明 multiEntryListenAll，不能藏在 Activity 的临时 TextView 里（反馈 #595）：实际=$actionIds",
            "multiEntryListenAll" in actionIds
        )
    }

    /**
     * 列表底部操作条里的文字动作是同一级控件，应当共用一个文字色角色。
     *
     * 默认收藏夹截图（反馈 #595）里「多选」是灰的，「听全部」却单独用主题粉色；两者同排、同尺寸、
     * 同样有 ripple，看上去像「听全部」是唯一主按钮，其它动作像禁用。若产品决定改真按钮，应另做
     * 设计验收；只统一为文字操作时，这里守住所有动作同一 color role，而不是逐个写死同一种颜色。
     */
    @Test
    fun listBottomTextActionsShareOneColorRole() {
        val bars = linkedMapOf(
            "activity_simple_main_refresh.xml" to listOf("multiSelectBar"),
            "activity_simple_refresh.xml" to listOf("manageBar", "multiEntryBar")
        )
        val colorToActions = LinkedHashMap<String, MutableList<String>>()
        var actions = 0

        for ((fileName, barIds) in bars) {
            val file = File(layoutDir, fileName)
            assertTrue("找不到 ${file.absolutePath}", file.isFile)
            val doc = parse(file)
            for (barId in barIds) {
                val bar = doc.listBar(barId)
                assertTrue("$fileName 缺少 @id/$barId，契约可能已过期", bar != null)
                val textActions = bar!!.descendantElements().filter { el ->
                    el.tagName == "TextView" &&
                        el.attr(ANDROID_NS, "background") == "?attr/selectableItemBackground"
                }
                assertTrue("$fileName 的 $barId 没找到可点击文字动作", textActions.isNotEmpty())
                for (action in textActions) {
                    val id = action.attr(ANDROID_NS, "id")?.substringAfter('/') ?: "(无 id)"
                    val color = action.attr(ANDROID_NS, "textColor") ?: "<未声明 textColor>"
                    colorToActions.getOrPut(color) { ArrayList() } += "$fileName:$barId/$id"
                    actions++
                }
            }
        }

        assertTrue("只扫描到 $actions 个底部文字动作，测试可能失效", actions >= 10)
        assertEquals(
            "底部文字操作使用了 ${colorToActions.size} 种文字色角色，应统一为同一种（反馈 #595）：\n" +
                colorToActions.entries.joinToString("\n") { (color, names) ->
                    "  $color ← ${names.joinToString("、")}"
                },
            1,
            colorToActions.size
        )
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        const val PAGE_TITLE_APPEARANCE = "@style/TextAppearance.ReBili.PageTitle"
        const val CARD_TITLE_APPEARANCE = "@style/TextAppearance.ReBili.CardTitle"
        const val CARD_CAPTION_APPEARANCE = "@style/TextAppearance.ReBili.CardCaption"
        const val SETTINGS_SWITCH_STYLE = "@style/Widget.ReBili.SettingsSwitch"
        const val PRIMARY_TINT = "?attr/colorPrimary"
    }
}
