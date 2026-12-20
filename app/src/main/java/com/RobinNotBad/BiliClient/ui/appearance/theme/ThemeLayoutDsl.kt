package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Layout DSL v2 纯数据声明式整页 / 整卡结构协议（API 19 兼容、零脚本、零第三方依赖）。
 *
 * 设计目标：
 * - 允许 `.rebtheme` 主题包通过 `layouts/<name>.json` 从零定义原生 Android View 树；
 * - 严格限制节点白名单、最大嵌套深度、最大总节点数、资源路径与宿主动作白名单；
 * - 所有解析与校验逻辑纯 Kotlin + `org.json`，可在纯 JVM 环境下完整单元测试。
 */
data class LayoutDocument(
    val dslVersion: Int = 2,
    val target: String = "",
    val root: LayoutNode,
    val variants: List<LayoutVariant> = emptyList()
) {
    fun variantId(screen: ScreenProfile): String =
        variants.firstOrNull { it.matches(screen) }?.id ?: "default"

    /** 缓存完整 AST；每次绑定按当前环境选择，不把上一环境的结果放进文件缓存。 */
    fun forScreen(screen: ScreenProfile): LayoutDocument {
        if (variants.isEmpty()) return this
        return copy(root = variants.firstOrNull { it.matches(screen) }?.root ?: root, variants = emptyList())
    }

    fun allViews(): List<LayoutDocument> = listOf(copy(variants = emptyList())) +
        variants.map { copy(root = it.root, variants = emptyList()) }

    /** 收集整棵树中所有 `slot` 节点声明的插槽 ID。 */
    fun collectSlotIds(): Set<String> {
        val out = LinkedHashSet<String>()
        walkNodes(root) { node ->
            if (node.type == "slot" && !node.slot.isNullOrBlank()) {
                out.add(node.slot)
            }
        }
        return out
    }

    /** 收集整棵树中所有节点声明的 `bind` 键。 */
    fun collectBindKeys(): Set<String> {
        val out = LinkedHashSet<String>()
        walkNodes(root) { node ->
            if (!node.bind.isNullOrBlank()) out.add(node.bind)
        }
        return out
    }

    /** 校验该页面 DSL 是否包含全部必留插槽，返回缺失的插槽 ID 列表。 */
    fun validateRequiredSlots(requiredSlots: Set<String>): List<String> {
        if (requiredSlots.isEmpty()) return emptyList()
        val present = collectSlotIds()
        return requiredSlots.filter { it !in present }
    }

    /** 统计总节点数。 */
    fun countNodes(): Int {
        var count = 0
        walkNodes(root) { count++ }
        return count
    }

    private fun walkNodes(node: LayoutNode, visitor: (LayoutNode) -> Unit) {
        visitor(node)
        for (child in node.children) walkNodes(child, visitor)
    }
}

/** 单个声明式布局节点（不可变 AST）。 */
data class LayoutNode(
    val type: String,
    val id: String? = null,
    val width: String = "wrap",
    val height: String = "wrap",
    val weight: Float = 0f,
    val aspectRatio: Float = 0f,
    val minWidthDp: Float = 0f,
    val minHeightDp: Float = 0f,
    val paddingDp: Float? = null,
    val paddingHDp: Float? = null,
    val paddingVDp: Float? = null,
    val paddingStartDp: Float? = null,
    val paddingTopDp: Float? = null,
    val paddingEndDp: Float? = null,
    val paddingBottomDp: Float? = null,
    val marginDp: Float? = null,
    val marginHDp: Float? = null,
    val marginVDp: Float? = null,
    val marginStartDp: Float? = null,
    val marginTopDp: Float? = null,
    val marginEndDp: Float? = null,
    val marginBottomDp: Float? = null,
    val gapDp: Float = 0f,
    val columns: Int = 2,
    val bg: String? = null,
    val radiusDp: Float? = null,
    val strokeDp: Float? = null,
    val strokeColor: String? = null,
    val elevationDp: Float? = null,
    val alpha: Float = 1f,
    val gravity: String? = null,
    val layoutGravity: String? = null,
    val text: String? = null,
    val textSizeSp: Float? = null,
    val bold: Boolean = false,
    val maxLines: Int? = null,
    val singleLine: Boolean = false,
    val ellipsize: Boolean = true,
    val textColor: String? = null,
    val textAlign: String? = null,
    val svgAsset: String? = null,
    val svgTint: String? = null,
    val scaleType: String? = null,
    val bind: String? = null,
    val slot: String? = null,
    val action: String? = null,
    val radialStart: Float = 0f,
    val radialSweep: Float = 360f,
    val radialRadius: Float = 1f,
    val visibleWhen: String? = null,
    val actionSetting: String? = null,
    val visibleSetting: String? = null,
    val orderSetting: String? = null,
    val gesture: String? = null,
    val itemsSource: String? = null,
    val pageSize: Int = 8,
    val activation: String = "tap",
    val showMenuIcons: Boolean = false,
    val clipChildren: Boolean = true,
    val children: List<LayoutNode> = emptyList(),
    val menuGeometry: String? = null,
    val hostGlyph: String? = null
)

/** 解析结果（携带错误原因，便于校验与调试）。 */
data class LayoutParseResult(
    val document: LayoutDocument?,
    val errors: List<String>
) {
    val isValid: Boolean get() = document != null && errors.isEmpty()
}

/** 渐变背景解析结果（方向 + 起止 ARGB 色值）。 */
data class ResolvedGradientSpec(
    val direction: String, // "tb" | "bt" | "lr" | "rl" | "tl_br" | "tr_bl"
    val colors: IntArray
)

/** Layout DSL v2 解析与安全校验器。 */
object ThemeLayoutParser {

    const val MAX_LAYOUT_BYTES = 256 * 1024
    const val MAX_DEPTH = 12
    const val MAX_NODES = 80
    const val MAX_CHILDREN_PER_NODE = 32

    /** 允许的声明式节点类型白名单。 */
    val ALLOWED_NODE_TYPES: Set<String> = setOf(
        "column",
        "row",
        "stack",
        "grid",
        "radial",
        "seek",
        "card",
        "text",
        "image",
        "svg",
        "button",
        "spacer",
        "slot"
    )

    /** 宿主允许主题节点触发的安全动作白名单（全部只路由既有宿主功能，绝不执行脚本）。 */
    val ALLOWED_ACTIONS: Set<String> = setOf(
        "@action/back",
        "@action/open_menu",
        "@action/open_search",
        "@action/open_recommend",
        "@action/open_history",
        "@action/open_downloads",
        "@action/open_dynamic",
        "@action/open_myspace",
        "@action/open_settings",
        "@action/open_theme_manager",
        "@action/refresh"
    )

    /** 解析并强校验 JSON 文本。 */
    fun parse(jsonText: String): LayoutParseResult {
        if (jsonText.isBlank()) {
            return LayoutParseResult(null, listOf("布局文件为空"))
        }
        val byteLen = jsonText.toByteArray(Charsets.UTF_8).size
        if (byteLen > MAX_LAYOUT_BYTES) {
            return LayoutParseResult(null, listOf("布局文件超过体积上限 ${MAX_LAYOUT_BYTES}B（实际 ${byteLen}B）"))
        }
        val rootJson = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            return LayoutParseResult(null, listOf("布局 JSON 解析失败：${e.message}"))
        }

        val errors = ArrayList<String>()
        val dslVersion = rootJson.optInt("dslVersion", 2)
        if (dslVersion !in 1..2) {
            errors.add("不支持的 dslVersion=$dslVersion（仅支持 1..2）")
        }
        val target = rootJson.optString("target", "").trim()
        val surfaceErrors = ListPageSurfaceContract.checkRaw(rootJson, target) + NativeFrameContract.checkRaw(rootJson, target)
        if (surfaceErrors.isNotEmpty()) return LayoutParseResult(null, surfaceErrors)
        val nodeJson = rootJson.optJSONObject("root") ?: rootJson
        val counter = intArrayOf(0)
        val rootNode = parseNode(nodeJson, depth = 1, counter = counter, path = "root", errors = errors)
        if (rootNode == null || errors.isNotEmpty()) {
            return LayoutParseResult(null, errors.ifEmpty { listOf("缺少合法根节点") })
        }
        val variants = LayoutVariants.parse(rootJson, errors) { node, path ->
            parseNode(node, depth = 1, counter = intArrayOf(0), path = path, errors = errors)
        }
        if (errors.isNotEmpty()) return LayoutParseResult(null, errors)
        val doc = LayoutDocument(dslVersion, target, rootNode, variants)
        val defaultSlots = doc.collectSlotIds()
        val scoped = doc.allViews().flatMap { view ->
            val lost = view.validateRequiredSlots(defaultSlots)
            (if (lost.isNotEmpty()) listOf("变体必须保留默认布局的原生插槽：$lost") else emptyList()) +
                PlayerHudContract.validate(view, target) + MenuSurfaceContract.validate(view, target)
        }
        return LayoutParseResult(if (scoped.isEmpty()) doc else null, scoped)
    }

    private fun parseNode(
        obj: JSONObject,
        depth: Int,
        counter: IntArray,
        path: String,
        errors: MutableList<String>
    ): LayoutNode? {
        if (depth > MAX_DEPTH) {
            errors.add("$path: 节点嵌套深度超过上限 $MAX_DEPTH")
            return null
        }
        counter[0]++
        if (counter[0] > MAX_NODES) {
            errors.add("$path: 布局总节点数超过上限 $MAX_NODES")
            return null
        }
        val type = obj.optString("type", "").trim().lowercase(Locale.ROOT)
        if (type !in ALLOWED_NODE_TYPES) {
            errors.add("$path: 不支持的节点类型 '$type'")
            return null
        }

        val action = obj.optString("action", "").trim().ifEmpty { null }
        if (action != null && action !in ALLOWED_ACTIONS && action !in PlayerHudContract.actions && action !in PlayerControlScene.extraActions) {
            errors.add("$path: 不允许的宿主动作 '$action'")
        }

        val hostGlyph = obj.opt("hostGlyph") as? String
        if (obj.has("hostGlyph") && (hostGlyph !in ThemeHostGlyphs.resources || type != "button" ||
                (obj.opt("text") as? String).isNullOrBlank() || obj.has("svgAsset"))) {
            errors.add("$path.hostGlyph: use a registered alias on a labelled text button, without svgAsset")
        }
        val svgAsset = obj.optString("svgAsset", "").trim().ifEmpty { null }
        if (svgAsset != null) {
            if (!svgAsset.startsWith("assets/icons/") || svgAsset.contains("..") || !svgAsset.lowercase(Locale.ROOT).endsWith(".svg")) {
                errors.add("$path: 非法 svgAsset 路径 '$svgAsset'")
            }
        }

        val slot = obj.optString("slot", "").trim().ifEmpty { null }
        if (type == "slot" && slot == null) {
            errors.add("$path: slot 节点缺少必填字段 'slot'")
        }

        val weight = optFloat(obj, "weight", 0f).coerceIn(0f, 100f)
        val aspectRatio = optFloat(obj, "aspectRatio", 0f).coerceIn(0f, 10f)
        val alpha = optFloat(obj, "alpha", 1f).coerceIn(0f, 1f)
        val columns = obj.optInt("columns", 2).coerceIn(1, 4)

        val children = ArrayList<LayoutNode>()
        val childrenArr: JSONArray? = obj.optJSONArray("children")
        if (childrenArr != null) {
            if (childrenArr.length() > MAX_CHILDREN_PER_NODE) {
                errors.add("$path: 直接子节点数量超过上限 $MAX_CHILDREN_PER_NODE")
            } else {
                for (i in 0 until childrenArr.length()) {
                    val childObj = childrenArr.optJSONObject(i)
                    if (childObj == null) {
                        errors.add("$path.children[$i]: 必须是对象")
                        continue
                    }
                    val parsed = parseNode(childObj, depth + 1, counter, "$path.children[$i]", errors)
                    if (parsed != null) children.add(parsed)
                    if (counter[0] > MAX_NODES) break
                }
            }
        }

        fun finite(key: String, default: Float, range: ClosedFloatingPointRange<Float>): Float {
            if (!obj.has(key)) return default
            val value = (obj.opt(key) as? Number)?.toFloat()
            if (value == null || !value.isFinite() || value !in range) {
                errors.add("$path: $key 超出有效范围")
                return default
            }
            return value
        }
        if (obj.optString("items", "") == "menu.enabled" && obj.has("showIcons") && obj.opt("showIcons") !is Boolean) {
            errors.add("$path: showIcons 必须是布尔值")
        }
        fun field(key: String) = if (obj.has(key)) obj.optString(key, "") else null
        return LayoutNode(
            type = type,
            id = obj.optString("id", "").trim().ifEmpty { null },
            width = obj.optString("width", "wrap").trim().ifEmpty { "wrap" },
            height = obj.optString("height", "wrap").trim().ifEmpty { "wrap" },
            weight = weight,
            aspectRatio = aspectRatio,
            minWidthDp = optFloat(obj, "minWidthDp", 0f).coerceIn(0f, 600f),
            minHeightDp = optFloat(obj, "minHeightDp", 0f).coerceIn(0f, 600f),
            paddingDp = optNullableFloat(obj, "paddingDp", 0f, 120f),
            paddingHDp = optNullableFloat(obj, "paddingHDp", 0f, 120f),
            paddingVDp = optNullableFloat(obj, "paddingVDp", 0f, 120f),
            paddingStartDp = optNullableFloat(obj, "paddingStartDp", 0f, 120f),
            paddingTopDp = optNullableFloat(obj, "paddingTopDp", 0f, 120f),
            paddingEndDp = optNullableFloat(obj, "paddingEndDp", 0f, 120f),
            paddingBottomDp = optNullableFloat(obj, "paddingBottomDp", 0f, 120f),
            marginDp = optNullableFloat(obj, "marginDp", 0f, 120f),
            marginHDp = optNullableFloat(obj, "marginHDp", 0f, 120f),
            marginVDp = optNullableFloat(obj, "marginVDp", 0f, 120f),
            marginStartDp = optNullableFloat(obj, "marginStartDp", 0f, 120f),
            marginTopDp = optNullableFloat(obj, "marginTopDp", 0f, 120f),
            marginEndDp = optNullableFloat(obj, "marginEndDp", 0f, 120f),
            marginBottomDp = optNullableFloat(obj, "marginBottomDp", 0f, 120f),
            gapDp = optFloat(obj, "gapDp", 0f).coerceIn(0f, 64f),
            columns = columns,
            bg = obj.optString("bg", "").trim().ifEmpty { null },
            radiusDp = optNullableFloat(obj, "radiusDp", 0f, 999f),
            strokeDp = optNullableFloat(obj, "strokeDp", 0f, 8f),
            strokeColor = obj.optString("strokeColor", "").trim().ifEmpty { null },
            elevationDp = optNullableFloat(obj, "elevationDp", 0f, 16f),
            alpha = alpha,
            gravity = obj.optString("gravity", "").trim().ifEmpty { null },
            layoutGravity = obj.optString("layoutGravity", "").trim().ifEmpty { null },
            text = if (obj.has("text") && !obj.isNull("text")) obj.optString("text", "") else null,
            textSizeSp = optNullableFloat(obj, "textSizeSp", 7f, 40f),
            bold = obj.optBoolean("bold", false),
            maxLines = if (obj.has("maxLines") && !obj.isNull("maxLines")) obj.optInt("maxLines", 1).coerceIn(1, 20) else null,
            singleLine = obj.optBoolean("singleLine", false),
            ellipsize = obj.optBoolean("ellipsize", true),
            textColor = obj.optString("textColor", "").trim().ifEmpty { null },
            textAlign = obj.optString("textAlign", "").trim().ifEmpty { null },
            svgAsset = svgAsset,
            hostGlyph = hostGlyph,
            svgTint = obj.optString("svgTint", "").trim().ifEmpty { null },
            scaleType = obj.optString("scaleType", "").trim().ifEmpty { null },
            bind = obj.optString("bind", "").trim().ifEmpty { null },
            slot = slot,
            action = action,
            radialStart = finite("startDeg", 0f, -360f..360f),
            radialSweep = finite("sweepDeg", 360f, -360f..360f),
            radialRadius = finite("radiusFraction", 1f, 0f..1f),
            itemsSource = field("items"), pageSize = if (!obj.has("pageSize")) 8 else
                ((obj.opt("pageSize") as? Number)?.takeIf { it.toDouble() == it.toInt().toDouble() }?.toInt() ?: -1),
            activation = obj.optString("activation", "tap"), showMenuIcons = obj.optBoolean("showIcons", false),
            menuGeometry = field("menuGeometry"),
            visibleWhen = field("visibleWhen"), actionSetting = field("actionSetting"),
            visibleSetting = field("visibleSetting"), orderSetting = field("orderSetting"), gesture = field("gesture"),
            clipChildren = obj.optBoolean("clipChildren", true),
            children = children
        )
    }

    /**
     * 解析纯色令牌或 `#RRGGBB` / `#AARRGGBB` 表达式。
     * 支持语义变量：`$primary` / `$secondary` / `$background` / `$surface` / `$card` /
     * `$textPrimary` / `$textSecondary` / `$onPrimary` / `$error` / `$link` / `$transparent`。
     */
    fun resolveColorSpec(rawSpec: String?, appearance: ResolvedAppearance): Int? {
        val spec = rawSpec?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (spec.startsWith("gradient:", ignoreCase = true)) return null
        return when (spec.lowercase(Locale.ROOT)) {
            "\$primary" -> appearance.primaryColor.value
            "\$secondary" -> appearance.secondaryColor.value
            "\$background" -> appearance.backgroundColor.value
            "\$surface" -> appearance.surfaceColor.value
            "\$card" -> appearance.cardColor.value
            "\$textprimary" -> appearance.textPrimaryColor.value
            "\$textsecondary" -> appearance.textSecondaryColor.value
            "\$onprimary" -> appearance.onPrimaryColor.value
            "\$error" -> appearance.errorColor.value
            "\$link" -> appearance.linkColor.value
            "\$transparent", "transparent" -> 0x00000000
            else -> parseHexColorOrNull(spec)
        }
    }

    /**
     * 解析渐变背景表达式：
     * - `gradient:#00000000->#E6080D16`（默认 `tb` 自上而下）
     * - `gradient:lr:$primary->$secondary`（自左向右）
     * - 支持 2~4 个色标，用 `->` 分隔。
     */
    fun resolveGradientSpec(rawSpec: String?, appearance: ResolvedAppearance): ResolvedGradientSpec? {
        val spec = rawSpec?.trim()?.takeIf { it.startsWith("gradient:", ignoreCase = true) } ?: return null
        val body = spec.substringAfter(':').trim()
        if (body.isEmpty()) return null
        val knownDirs = setOf("tb", "bt", "lr", "rl", "tl_br", "tr_bl")
        val firstColon = body.indexOf(':')
        val (dir, stopsPart) = if (firstColon > 0) {
            val maybeDir = body.substring(0, firstColon).trim().lowercase(Locale.ROOT)
            if (maybeDir in knownDirs) maybeDir to body.substring(firstColon + 1).trim()
            else "tb" to body
        } else {
            "tb" to body
        }
        val stops = stopsPart.split("->").mapNotNull { resolveColorSpec(it.trim(), appearance) }
        if (stops.size < 2) return null
        return ResolvedGradientSpec(direction = dir, colors = stops.take(4).toIntArray())
    }

    internal fun parseHexColorOrNull(raw: String): Int? {
        if (!raw.startsWith("#")) return null
        val hex = raw.substring(1)
        return try {
            val parsed = hex.toLong(16)
            when (hex.length) {
                6 -> (0xFF000000L or parsed).toInt()
                8 -> parsed.toInt()
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun optFloat(obj: JSONObject, key: String, fallback: Float): Float {
        if (!obj.has(key) || obj.isNull(key)) return fallback
        val raw = obj.opt(key)
        return when (raw) {
            is Number -> raw.toFloat()
            is String -> raw.removeSuffix("dp").removeSuffix("sp").trim().toFloatOrNull() ?: fallback
            else -> fallback
        }
    }

    private fun optNullableFloat(obj: JSONObject, key: String, min: Float, max: Float): Float? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key)
        val parsed = when (raw) {
            is Number -> raw.toFloat()
            is String -> raw.removeSuffix("dp").removeSuffix("sp").trim().toFloatOrNull()
            else -> null
        } ?: return null
        return parsed.coerceIn(min, max)
    }
}
