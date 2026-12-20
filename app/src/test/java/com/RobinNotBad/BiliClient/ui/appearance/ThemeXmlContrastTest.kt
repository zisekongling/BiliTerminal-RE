package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.ui.shortvideo.ShortVideoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 主题 XML 语义配色的对比度基线（ratchet）单测。
 *
 * 这是对比度防线的第二层：[ColorSchemeContrastTest] 量的是 Kotlin 色表在界面代码里的取色；
 * 本测试不运行 [ColorScheme]，直接读 `src/main/res` 的资源 XML，验证真正落在主题属性上的配对。
 * 两层互相补位：只改 Kotlin 色表会撞第一层，只改 XML 或 `values-notnight` 覆盖会撞这一层。
 *
 * 解析口径按 Android 资源选择的最小子集：
 * - 默认 `values/` 是夜间（暗色）；`values-notnight/` 是日间（亮色）；
 * - 同名 `<color>` 按目录覆盖，别名 `@color/…` 沿覆盖后的表继续解析；
 * - 样式先读 `values/themes.xml`、`values/themes_base.xml`；亮色下同名样式由
 *   `values-notnight/` 的完整 bag 替换（不是逐条 merge），再沿 parent 收集属性，子样式优先；
 * - 只收项目里显式声明的角色，不猜 Material 框架父主题提供的默认值。
 *
 * 只量真实配对的「前景 → 背景」：
 * - 主主题：六组 M3 对应色（OnPrimary/Primary、容器、Secondary、Tertiary 等），
 *   `colorOnBackground` 对 `android:colorBackground`，`colorOnSurface` / `colorOnSurfaceVariant`
 *   对各级 surface 容器。卡片实际取 `colorSurfaceContainer*`（见 `styles.xml` 的 CardStyle），
 *   主/次文字分别用 `colorOnSurface` / `colorOnSurfaceVariant`，所以七个 surface 角色都要量；
 * - 七个 `alertDialogTheme` overlay 只显式声明 `colorSurface`、`colorOnSurface`、`colorError`：
 *   前两者是弹窗正文配对，`colorError` 是破坏性按钮文字压在弹窗 surface 上。
 *
 * 基线记录当前实测值（向下截到千分位），不是 WCAG 合格线。目前主主题最低约 4.588，
 * 弹窗破坏性按钮文字最低约 2.377，本来就有低于 AA 4.5 的配对；这一层先锁住现状，防止
 * 暗底压黑字、亮底压白字或配对错位让对比度继续下降。要判是否达标是另一件事。
 *
 * 作用域：这里只管 `themes.xml` + `themes_base.xml` + 颜色资源及其 `values-notnight` 覆盖。
 * UiStyle、玻璃、Monet 等运行期再套的覆盖不在这份 XML 的解析口径内。
 *
 * ratchet 规则同第一层：每个实测值只要求不低于对应基线；上调不用改这里，确实要下调时
 * 必须在同一处显式下调基线并写明原因。
 */
class ThemeXmlContrastTest {

    @Test
    fun mainThemes_xmlSemanticRolePairs_doNotFallBelowBaseline() {
        assertPairs(mainStates, mainPairs, "主主题 XML")
    }

    @Test
    fun dialogOverlays_xmlSemanticRolePairs_doNotFallBelowBaseline() {
        assertPairs(dialogStates, dialogPairs, "弹窗 overlay XML")
    }

    private fun assertPairs(
        states: List<ThemeState>,
        pairs: List<SemanticPair>,
        layerName: String
    ) {
        val resourcesByMode = ResourceMode.values().associateWith { ThemeResources.load(it) }
        val failures = ArrayList<String>()
        var compared = 0

        for ((stateIndex, state) in states.withIndex()) {
            val resources = resourcesByMode.getValue(state.mode)
            val theme = resources.resolveTheme(state.styleName)
            for (pair in pairs) {
                assertEquals(
                    "${pair.foregroundName} on ${pair.backgroundName} 的基线必须覆盖全部状态",
                    states.size,
                    pair.floors.size
                )
                val foregroundRaw = theme.requireItem(pair.foregroundAttr, state)
                val backgroundRaw = theme.requireItem(pair.backgroundAttr, state)
                val usage = "${state.label} ${pair.foregroundName} on ${pair.backgroundName}"
                val foreground = resources.colorInt(foregroundRaw, "$usage 前景")
                val background = resources.colorInt(backgroundRaw, "$usage 背景")
                requireOpaque(foreground, foregroundRaw, "$usage 前景")
                requireOpaque(background, backgroundRaw, "$usage 背景")

                val actual = ShortVideoTheme.contrastRatio(foreground, background)
                val baseline = pair.floors[stateIndex]
                compared++
                if (actual + RATIO_EPSILON < baseline) {
                    failures += "${state.label} ${pair.foregroundName} on ${pair.backgroundName} " +
                        "实测 ${formatRatio(actual)} < 基线 ${formatRatio(baseline)}"
                }
            }
        }

        assertEquals("每个主题 × 明暗状态都必须比较全部真实配对", states.size * pairs.size, compared)
        if (failures.isNotEmpty()) {
            val report = buildString {
                append("$layerName 的语义配色对比度跌破基线（")
                append(failures.size)
                append(" 项）：\n")
                failures.forEach { append("  ").append(it).append('\n') }
                append("基线是下限。若是有意下调对比度，请在 ThemeXmlContrastTest 里显式下调对应基线并写明原因。")
            }
            assertTrue(report, false)
        }
    }

    private fun requireOpaque(argb: Int, rawValue: String, usage: String) {
        val alpha = (argb ushr 24) and 0xFF
        if (alpha != 0xFF) {
            throw AssertionError("$usage = $rawValue 带透明度 alpha=$alpha；半透明色压在未知底色上不能静态测对比度，配对色必须不透明")
        }
    }

    /**
     * 状态顺序：先七套暗色（默认 values），再同样七套亮色（values-notnight）。
     * 每条基线的 14 个数值按此顺序排列。
     */
    private val mainStates = buildStates { theme -> theme.styleName }
    private val dialogStates = buildStates { theme -> theme.dialogStyleName }

    private fun buildStates(styleOf: (ThemeDef) -> String): List<ThemeState> =
        ResourceMode.values().flatMap { mode ->
            themes.map { theme ->
                ThemeState(styleOf(theme), "${theme.label}·${mode.label}", mode)
            }
        }

    /**
     * 主主题：七套品牌 × 暗/亮，共 14 个状态的对比度下限。
     * 数值由现有主题 XML 按上述资源口径解析后用 [ShortVideoTheme.contrastRatio] 计算并向下截到千分位。
     */
    private val mainPairs = listOf(
        // 实底上的配套前景。
        pair("colorOnPrimary", "colorPrimary",
            7.744, 7.706, 7.735, 7.713, 7.726, 7.709, 7.744,
            6.452, 6.460, 6.436, 6.450, 6.449, 6.427, 6.452
        ),
        pair("colorOnSecondary", "colorSecondary",
            7.760, 7.735, 7.754, 7.739, 7.772, 7.683, 7.760,
            6.470, 6.471, 6.460, 6.447, 6.468, 6.492, 6.470
        ),
        pair("colorOnTertiary", "colorTertiary",
            7.689, 7.715, 7.720, 7.712, 7.714, 7.715, 7.689,
            6.451, 6.463, 6.457, 6.496, 6.499, 6.453, 6.451
        ),
        pair("colorOnPrimaryContainer", "colorPrimaryContainer",
            7.239, 7.261, 7.210, 7.261, 7.253, 7.237, 7.239,
            13.263, 13.243, 13.322, 13.293, 13.257, 13.234, 13.263
        ),
        pair("colorOnSecondaryContainer", "colorSecondaryContainer",
            7.247, 7.203, 7.231, 7.273, 7.244, 7.233, 7.247,
            13.268, 13.295, 13.280, 13.259, 13.289, 13.243, 13.268
        ),
        pair("colorOnTertiaryContainer", "colorTertiaryContainer",
            7.185, 7.207, 7.202, 7.260, 7.230, 7.227, 7.185,
            13.243, 13.263, 13.254, 13.272, 13.287, 13.268, 13.243
        ),
        SemanticPair(
            "colorOnBackground", "colorBackground", "colorOnBackground", "android:colorBackground",
            listOf(
                14.207, 15.830, 16.009, 14.787, 15.975, 13.258, 16.292,
                12.968, 13.598, 13.439, 13.828, 13.275, 13.603, 11.697
            )
        ),
        // 表面角色：正文 onSurface，次级正文 onSurfaceVariant。
        pair("colorOnSurface", "colorSurface",
            12.773, 14.232, 14.393, 13.294, 14.362, 11.920, 11.741,
            13.978, 14.615, 14.369, 14.802, 14.298, 14.684, 13.240
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceVariant",
            5.232, 6.262, 8.555, 6.203, 7.428, 5.411, 11.741,
            5.688, 5.648, 5.453, 6.578, 5.971, 5.936, 5.543
        ),
        pair("colorOnSurface", "colorSurfaceContainerLowest",
            14.207, 15.830, 16.009, 14.787, 15.975, 13.258, 16.292,
            12.968, 13.598, 13.439, 13.828, 13.275, 13.603, 11.697
        ),
        pair("colorOnSurface", "colorSurfaceContainerLow",
            12.773, 14.232, 14.393, 13.294, 14.362, 11.920, 11.741,
            13.978, 14.615, 14.369, 14.802, 14.298, 14.684, 13.240
        ),
        pair("colorOnSurface", "colorSurfaceContainer",
            11.788, 13.134, 13.283, 12.269, 13.255, 11.000, 11.741,
            14.797, 15.492, 15.280, 15.691, 15.144, 15.469, 13.240
        ),
        pair("colorOnSurface", "colorSurfaceContainerHigh",
            10.804, 12.039, 12.175, 11.245, 12.149, 10.083, 11.741,
            13.601, 14.219, 14.007, 14.430, 13.939, 14.225, 13.240
        ),
        pair("colorOnSurface", "colorSurfaceContainerHighest",
            9.474, 10.557, 10.676, 9.861, 10.653, 8.841, 9.533,
            12.008, 12.565, 12.400, 12.758, 12.304, 12.601, 11.241
        ),
        pair("colorOnSurface", "colorSurfaceDim",
            14.207, 15.830, 16.009, 14.787, 15.975, 13.258, 16.292,
            12.968, 13.598, 13.439, 13.828, 13.275, 13.603, 11.697
        ),
        pair("colorOnSurface", "colorSurfaceBright",
            10.804, 12.039, 12.175, 11.245, 12.149, 10.083, 11.741,
            13.601, 14.219, 14.007, 14.430, 13.939, 14.225, 13.240
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceContainerLowest",
            6.880, 8.234, 11.250, 8.157, 9.767, 7.115, 16.292,
            5.423, 5.402, 5.232, 6.304, 5.687, 5.676, 4.897
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceContainerLow",
            6.185, 7.403, 10.114, 7.334, 8.781, 6.397, 11.741,
            5.846, 5.806, 5.594, 6.748, 6.125, 6.128, 5.543
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceContainer",
            5.708, 6.832, 9.334, 6.768, 8.104, 5.903, 11.741,
            6.188, 6.154, 5.949, 7.153, 6.487, 6.455, 5.543
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceContainerHigh",
            5.232, 6.262, 8.555, 6.203, 7.428, 5.411, 11.741,
            5.688, 5.648, 5.453, 6.578, 5.971, 5.936, 5.543
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceContainerHighest",
            4.588, 5.491, 7.502, 5.440, 6.513, 4.745, 9.533,
            5.022, 4.991, 4.828, 5.816, 5.271, 5.258, 4.706
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceDim",
            6.880, 8.234, 11.250, 8.157, 9.767, 7.115, 16.292,
            5.423, 5.402, 5.232, 6.304, 5.687, 5.676, 4.897
        ),
        pair("colorOnSurfaceVariant", "colorSurfaceBright",
            5.232, 6.262, 8.555, 6.203, 7.428, 5.411, 11.741,
            5.688, 5.648, 5.453, 6.578, 5.971, 5.936, 5.543
        )
    )

    /**
     * 弹窗 overlay：显式语义色只有 surface、onSurface、error，因此只量前两者与正文、
     * 以及 error 作破坏性按钮文字压在 surface 上的两组真实配对。
     */
    private val dialogPairs = listOf(
        pair("colorOnSurface", "colorSurface",
            12.773, 14.232, 14.393, 13.294, 14.362, 11.920, 11.741,
            13.978, 14.615, 14.369, 14.802, 14.298, 14.684, 13.240
        ),
        pair("colorError", "colorSurface",
            4.226, 5.503, 5.503, 5.503, 5.503, 5.503, 5.485,
            3.236, 2.483, 2.473, 2.477, 2.480, 2.487, 2.377
        )
    )

    private fun pair(
        foreground: String,
        background: String,
        vararg floors: Double
    ): SemanticPair = SemanticPair(foreground, background, foreground, background, floors.toList())

    private fun formatRatio(value: Double): String =
        String.format(Locale.ROOT, "%.3f", value)

    private enum class ResourceMode(val dir: String, val label: String) {
        DARK("values", "暗色"),
        LIGHT("values-notnight", "亮色")
    }

    private data class ThemeState(
        val styleName: String,
        val label: String,
        val mode: ResourceMode
    )

    private data class ThemeDef(
        val styleName: String,
        val label: String,
        val dialogStyleName: String
    )

    private data class SemanticPair(
        val foregroundName: String,
        val backgroundName: String,
        val foregroundAttr: String,
        val backgroundAttr: String,
        val floors: List<Double>
    )

    private data class StyleDef(
        val parent: String?,
        val items: Map<String, String>
    )

    private data class ResolvedTheme(
        val styleName: String,
        val chain: List<String>,
        val items: Map<String, String>
    ) {
        fun requireItem(attr: String, state: ThemeState): String =
            items[attr] ?: throw AssertionError(
                "${state.label}（${state.styleName}）没有显式解析到 $attr；继承链：${chain.joinToString(" <- ")}"
            )
    }

    /**
     * 最小资源解析器：只读取本测试需要的颜色、`themes.xml`、`themes_base.xml`。
     * 纯 JVM，不依赖 Android 资源编译产物 R 或 Robolectric。
     */
    private class ThemeResources(
        val mode: ResourceMode,
        val colors: Map<String, String>,
        val styles: Map<String, StyleDef>
    ) {
        fun resolveTheme(styleName: String): ResolvedTheme {
            val items = LinkedHashMap<String, String>()
            val chain = ArrayList<String>()
            val visited = HashSet<String>()
            var current: String? = styleName
            while (current != null) {
                if (!visited.add(current)) {
                    failTheme("${mode.label} 样式继承成环：${chain.joinToString(" <- ")} <- $current")
                }
                val style = styles[current]
                if (style == null) {
                    if (chain.isEmpty()) failTheme("${mode.label} 找不到样式 $styleName")
                    break
                }
                chain += current
                for ((name, value) in style.items) {
                    if (!items.containsKey(name)) items[name] = value
                }
                current = style.parent
            }
            return ResolvedTheme(styleName, chain, items)
        }

        fun colorInt(rawValue: String, usage: String): Int {
            val value = rawValue.trim()
            return when {
                value.startsWith("@color/") -> resolveColorName(value.removePrefix("@color/"), emptyList(), usage)
                value.startsWith("#") -> parseHex(value, usage)
                else -> failTheme("$usage 的取值「$rawValue」不是 @color/… 或 # 字面量")
            }
        }

        private fun resolveColorName(name: String, trail: List<String>, usage: String): Int {
            if (name in trail) {
                failTheme("颜色别名成环：${(trail + name).joinToString(" -> ")}（$usage）")
            }
            val raw = colors[name]
                ?: failTheme("${mode.dir} 颜色表缺少 @color/$name（$usage）")
            val next = trail + name
            return when {
                raw.startsWith("@color/") -> resolveColorName(raw.removePrefix("@color/"), next, usage)
                raw.startsWith("#") -> parseHex(raw, "$usage（@color/$name）")
                else -> failTheme("$usage 的颜色 $name 取值「$raw」不是 @color/… 或 # 字面量")
            }
        }

        private fun parseHex(raw: String, usage: String): Int {
            val hex = raw.trim().removePrefix("#")
            val expanded = when (hex.length) {
                3, 4 -> hex.map { "$it$it" }.joinToString("")
                6 -> "FF$hex"
                8 -> hex
                else -> failTheme("$usage 的颜色字面量「$raw」不是 #RGB / #ARGB / #RRGGBB / #AARRGGBB")
            }
            val parsed = expanded.toLongOrNull(16)
                ?: failTheme("$usage 的颜色字面量「$raw」含非十六进制字符")
            return parsed.toInt()
        }

        companion object {
            private val resRoot = File("src/main/res")
            private val themeFiles = listOf("themes.xml", "themes_base.xml")

            fun load(mode: ResourceMode): ThemeResources {
                val colors = LinkedHashMap<String, String>()
                for (dir in listOf("values", mode.dir).distinct()) {
                    val directory = File(resRoot, dir)
                    val files = directory.listFiles { file ->
                        file.isFile && file.name.startsWith("colors") && file.name.endsWith(".xml")
                    }?.sortedBy { it.name }
                    if (files.isNullOrEmpty()) failTheme("目录 ${directory.path} 下没有 colors*.xml")
                    for (file in files) {
                        val root = parseXml(file).documentElement
                        for (color in root.childElements("color")) {
                            val name = color.getAttribute("name").trim()
                            val value = color.textContent.trim()
                            if (name.isEmpty() || value.isEmpty()) failTheme("${file.path} 存在空的 <color>")
                            // 同目录内由 AAPT 禁止重名；跨目录同名是 Android 配置覆盖，后读的 values-notnight 生效。
                            colors[name] = value
                        }
                    }
                }

                val styles = LinkedHashMap<String, StyleDef>()
                for (dir in listOf("values", mode.dir).distinct()) {
                    for (themeFile in themeFiles) {
                        val file = File(resRoot, "$dir/$themeFile")
                        if (!file.isFile) continue
                        val root = parseXml(file).documentElement
                        for (styleElement in root.childElements("style")) {
                            val name = styleElement.getAttribute("name").trim()
                            if (name.isEmpty()) failTheme("${file.path} 存在无 name 的 <style>")
                            val parent = styleElement.getAttribute("parent").trim().takeIf { it.isNotEmpty() }
                            val items = LinkedHashMap<String, String>()
                            for (item in styleElement.childElements("item")) {
                                val itemName = item.getAttribute("name").trim()
                                if (itemName.isEmpty()) failTheme("${file.path} 样式 $name 存在无 name 的 <item>")
                                items[itemName] = item.textContent.trim()
                            }
                            // 亮色配置里的同名样式是完整 bag 替换；只写一条 parent 也必须丢掉默认配置的 items。
                            styles[name] = StyleDef(parent, items)
                        }
                    }
                }

                return ThemeResources(mode, colors, styles)
            }

            private fun parseXml(file: File): Document {
                val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
                return factory.newDocumentBuilder().parse(file)
            }
        }
    }

    private companion object {
        /** 仅吸收浮点运算的末位误差；实际的基线下调以千分位为最小步长。 */
        const val RATIO_EPSILON = 1e-9

        /** 七套用户可见主题；顺序与 [ColorSchemeContrastTest] 及基线数值一致。 */
        val themes = listOf(
            ThemeDef("Theme.BiliClient", "B站粉", "ThemeOverlay.BiliClient.Dialog"),
            ThemeDef("Theme.ZhihuBlue", "知乎蓝", "ThemeOverlay.ZhihuBlue.Dialog"),
            ThemeDef("Theme.IQIYIGreen", "爱奇艺绿", "ThemeOverlay.IQIYIGreen.Dialog"),
            ThemeDef("Theme.PurpleFantasy", "紫色空灵", "ThemeOverlay.PurpleFantasy.Dialog"),
            ThemeDef("Theme.RainbowFantasy", "五彩斑斓", "ThemeOverlay.RainbowFantasy.Dialog"),
            ThemeDef("Theme.ClassicGray", "经典灰", "ThemeOverlay.ClassicGray.Dialog"),
            ThemeDef("Theme.ClassicTerminal", "经典终端", "ThemeOverlay.ClassicTerminal.Dialog")
        )

        fun failTheme(message: String): Nothing =
            throw AssertionError("主题 XML 资源解析失败：$message")

        fun Element.childElements(tagName: String): List<Element> {
            val result = ArrayList<Element>()
            val nodes = childNodes
            for (index in 0 until nodes.length) {
                val element = nodes.item(index) as? Element ?: continue
                if (element.tagName == tagName) result += element
            }
            return result
        }
    }
}
