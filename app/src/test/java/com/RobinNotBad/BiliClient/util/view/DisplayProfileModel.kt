package com.RobinNotBad.BiliClient.util.view

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 契约 §6（样本格式）与 §7（控件边界规则）的 Kotlin 侧模型与加载器。
 *
 * 规则数据来自 `app/src/test/resources/display-profiles/layout-rules.json`，
 * 与 `scripts/display_profile_preview.py` **共用同一份**；要改规则先改
 * `docs/display-samples.md` §7，再改这份 JSON，最后改两处实现。
 *
 * 这里只做「结构层」解析：字段集、类型、枚举、数组长度、禁字段（脱敏）。
 * 取值范围、几何是否越界、场景语义由 [DisplayProfileLayout] 负责，
 * 与预览工具的 `parse_sample` / `check_*` 一一对应。
 */

/** 样本结构不合法。把所有问题一次说清，不逐条抛，方便回归定位。 */
class SampleFormatException(val path: String, val errors: List<String>) :
    RuntimeException("$path 样本不合法：" + errors.joinToString("；"))

/** 一个控件的摆放规则（契约 §7 的落地参数）。 */
data class ControlRule(
    val id: String,
    val title: String,
    /** 横向来源：`band`（按纵向区间收进形状）或 `safe`（只吃页面级 safe()），两者不叠加。 */
    val source: String,
    /** 纵向锚点：`top` / `bottom`。 */
    val anchor: String,
    val order: Int,
    val heightPx: Int,
    val heightFracMaxPercent: Int,
    /** 是否要求可读（行高、文字宽度、文字不贴边）。 */
    val readable: Boolean,
    val marginPx: Int,
    val widthPx: Int,
    /** `fill` / `start` / `center` / `end`。 */
    val align: String
)

data class PageRule(val id: String, val title: String, val controls: List<String>)

data class Thresholds(
    val minUsableWidthPx: Int,
    val minRowHeightPx: Int,
    val minTextWidthPx: Int,
    val textInsetPx: Int
)

data class DisplayProfileRules(
    val rulesVersion: Int,
    val profileVersion: Int,
    val topLevelKeys: Set<String>,
    val deviceKeys: Set<String>,
    val displayKeys: Set<String>,
    val insetsKeys: Set<String>,
    val calibrationKeys: Set<String>,
    val categories: List<String>,
    val sources: List<String>,
    val shapes: List<String>,
    val forbiddenKeys: Set<String>,
    val expectKeys: Set<String>,
    val defaults: Thresholds,
    val paddingPercents: RoundInsets.PaddingPercents,
    val pages: List<PageRule>,
    val controls: Map<String, ControlRule>,
    val requiredScenarios: List<String>,
    val scenarioRules: Map<String, Map<String, Any>>
) {
    /** 阈值：样本可以在 `expect` 里自定（极小屏、极端长宽比用），否则用规则文件里的默认值。 */
    fun thresholds(expect: SampleExpect): Thresholds = Thresholds(
        expect.minUsableWidthPx ?: defaults.minUsableWidthPx,
        expect.minRowHeightPx ?: defaults.minRowHeightPx,
        expect.minTextWidthPx ?: defaults.minTextWidthPx,
        defaults.textInsetPx
    )
}

/** 样本的 `expect` 段：这个用例要防什么、允许什么。 */
data class SampleExpect(
    val notes: String,
    val scenarios: List<String>,
    val invalid: Boolean,
    val invalidReason: String?,
    val rotationPair: String?,
    val minUsableWidthPx: Int?,
    val minRowHeightPx: Int?,
    val minTextWidthPx: Int?,
    val allowOverlap: Boolean,
    val expectOutOfBounds: List<String>,
    /** controlId -> (yTop, yBottom)，用来把某个控件故意摆到越界位置做回归。 */
    val controlOverrides: Map<String, Pair<Int, Int>>
)

/** 一个屏幕样本（契约 §6）。 */
data class DisplayProfileSample(
    val path: String,
    val name: String,
    val category: String,
    val source: String,
    val brand: String,
    val model: String,
    val sdkInt: Int,
    val densityDpi: Int,
    val fontScale: Double,
    val uiScale: Double,
    val systemReportsRound: Boolean,
    /** 系统栏 Insets（px），只是记录，不参与几何。 */
    val insets: RoundInsets.Insets,
    val profile: ScreenProfile,
    val expect: SampleExpect
) {
    val invalid: Boolean get() = expect.invalid
    val scenarios: List<String> get() = expect.scenarios
}

/** 解析结果：要么给出样本，要么给出全部问题（不抛异常）。 */
data class ParseOutcome(val sample: DisplayProfileSample?, val errors: List<String>)

object DisplayProfileLoader {

    const val ROOT = "/display-profiles"
    const val RULES_PATH = "$ROOT/layout-rules.json"
    const val INDEX_PATH = "$ROOT/index.txt"

    /** IP 样式：导出样本必须脱敏，出现就拒绝。 */
    private val IP_REGEX = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""")

    // ------------------------------------------------------------ 资源读取

    /** 读 classpath 文本资源；不存在返回 null。 */
    fun resourceText(path: String): String? =
        DisplayProfileLoader::class.java.getResourceAsStream(path)
            ?.use { it.readBytes().toString(Charsets.UTF_8) }

    fun rules(): DisplayProfileRules {
        val text = checkNotNull(resourceText(RULES_PATH)) { "缺规则文件 $RULES_PATH" }
        return parseRules(JSONObject(text))
    }

    /** `index.txt` 里列的样本清单（相对 `display-profiles/`，用 `/` 分隔）。 */
    fun indexPaths(): List<String> =
        checkNotNull(resourceText(INDEX_PATH)) { "缺样本清单 $INDEX_PATH" }
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.replace('\\', '/') }
            .toList()

    /**
     * classpath 目录能列出来时（`file:` 协议，单测就是这样）返回实际文件清单；
     * 打成 jar 之后列不了目录，返回 null——此时只靠 [indexPaths] 并在测试里断言它非空。
     */
    fun listResourceFiles(): List<String>? {
        val url = DisplayProfileLoader::class.java.getResource(ROOT) ?: return null
        if (url.protocol != "file") return null
        val root = try {
            File(url.toURI())
        } catch (e: Exception) {
            return null
        }
        if (!root.isDirectory) return null
        return root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".json") && it.name != "layout-rules.json" }
            .map { root.toPath().relativize(it.toPath()).toString().replace('\\', '/') }
            .sorted()
            .toList()
    }

    // ------------------------------------------------------------ 规则文件

    private fun parseRules(obj: JSONObject): DisplayProfileRules {
        val contract = obj.getJSONObject("contract")
        val defaults = obj.getJSONObject("defaults")
        val pad = defaults.getJSONObject("paddingPercents")
        val pages = obj.getJSONArray("pages").mapObjects {
            PageRule(it.getString("id"), it.getString("title"), it.getJSONArray("controls").toStringList())
        }
        val controls = obj.getJSONArray("controls").mapObjects {
            ControlRule(
                id = it.getString("id"),
                title = it.getString("title"),
                source = it.getString("source"),
                anchor = it.getString("anchor"),
                order = it.getInt("order"),
                heightPx = it.getInt("heightPx"),
                heightFracMaxPercent = it.getInt("heightFracMaxPercent"),
                readable = it.optBoolean("readable", false),
                marginPx = it.optInt("marginPx", 0),
                widthPx = it.optInt("widthPx", 0),
                align = it.optString("align", "fill")
            )
        }.associateBy { it.id }
        val scenarioRules = LinkedHashMap<String, Map<String, Any>>()
        val scenarioObj = obj.getJSONObject("scenarioRules")
        for (tag in scenarioObj.keySetSafe()) {
            val ruleObj = scenarioObj.getJSONObject(tag)
            val rule = LinkedHashMap<String, Any>()
            for (key in ruleObj.keySetSafe()) {
                val value = ruleObj.opt(key)
                if (value != null && value != JSONObject.NULL) rule[key] = value
            }
            scenarioRules[tag] = rule
        }
        return DisplayProfileRules(
            rulesVersion = obj.getInt("rulesVersion"),
            profileVersion = contract.getInt("profileVersion"),
            topLevelKeys = contract.getJSONArray("topLevelKeys").toStringList().toSet(),
            deviceKeys = contract.getJSONArray("deviceKeys").toStringList().toSet(),
            displayKeys = contract.getJSONArray("displayKeys").toStringList().toSet(),
            insetsKeys = contract.getJSONArray("insetsKeys").toStringList().toSet(),
            calibrationKeys = contract.getJSONArray("calibrationKeys").toStringList().toSet(),
            categories = contract.getJSONArray("categories").toStringList(),
            sources = contract.getJSONArray("sources").toStringList(),
            shapes = contract.getJSONArray("shapes").toStringList(),
            forbiddenKeys = contract.getJSONArray("forbiddenKeys").toStringList().toSet(),
            expectKeys = obj.getJSONArray("expectKeys").toStringList().toSet(),
            defaults = Thresholds(
                defaults.getInt("minUsableWidthPx"),
                defaults.getInt("minRowHeightPx"),
                defaults.getInt("minTextWidthPx"),
                defaults.getInt("textInsetPx")
            ),
            paddingPercents = RoundInsets.PaddingPercents(
                pad.getInt("h"), pad.getInt("top"), pad.getInt("bottom")
            ),
            pages = pages,
            controls = controls,
            requiredScenarios = obj.getJSONArray("requiredScenarios").toStringList(),
            scenarioRules = scenarioRules
        )
    }

    // ------------------------------------------------------------ 样本解析

    /** 严格解析一个样本；不合法抛 [SampleFormatException]。 */
    fun parse(text: String, path: String, rules: DisplayProfileRules): DisplayProfileSample {
        val outcome = tryParse(text, path, rules)
        return outcome.sample ?: throw SampleFormatException(path, outcome.errors)
    }

    /** 按清单路径读 classpath 资源并解析；另外校验 name / category 与路径一致。 */
    fun load(path: String, rules: DisplayProfileRules = rules()): DisplayProfileSample {
        val text = resourceText("$ROOT/$path")
            ?: throw SampleFormatException(path, listOf("classpath 里没有这个资源"))
        val sample = parse(text, path, rules)
        val stem = path.substringAfterLast('/').removeSuffix(".json")
        val parent = path.substringBeforeLast('/', "")
        if (sample.name != stem) {
            throw SampleFormatException(path, listOf("name（${sample.name}）必须等于文件名（$stem）"))
        }
        if (sample.category != parent) {
            throw SampleFormatException(path, listOf("category（${sample.category}）必须等于所在目录名（$parent）"))
        }
        return sample
    }

    fun loadAll(rules: DisplayProfileRules = rules()): List<DisplayProfileSample> =
        indexPaths().map { load(it, rules) }

    /** 清单里每个条目的原始文本（参数化测试用，坏样本只让自己的那条参数失败）。 */
    fun indexTexts(rules: DisplayProfileRules = rules()): List<Pair<String, String>> =
        indexPaths().map { path ->
            path to (resourceText("$ROOT/$path")
                ?: throw SampleFormatException(path, listOf("classpath 里没有这个资源")))
        }

    fun tryParse(text: String, path: String, rules: DisplayProfileRules): ParseOutcome {
        val errors = ArrayList<String>()
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            return ParseOutcome(null, listOf("JSON 解析失败：${e.message}"))
        }

        // ---- 顶层字段集：多一个、少一个都拒绝（契约 §6）
        for (key in obj.keySetSafe()) {
            if (key in rules.forbiddenKeys) {
                errors += "出现禁字段 $key（导出必须脱敏）"
            } else if (key !in rules.topLevelKeys) {
                errors += "顶层出现契约 §6 之外的字段 $key"
            }
        }
        for (key in rules.topLevelKeys) {
            if (!obj.has(key)) errors += "缺字段 $key"
        }
        if (errors.isNotEmpty()) return ParseOutcome(null, errors)

        val profileVersion = intIfPresent(obj, "profileVersion", "顶层", errors)
        if (profileVersion != null && profileVersion != rules.profileVersion) {
            errors += "profileVersion 必须是 ${rules.profileVersion}（收到 $profileVersion）"
        }
        val name = stringIfPresent(obj, "name", "顶层", errors)
        if (name != null && name.isBlank()) errors += "name 必须是非空字符串"
        val category = stringIfPresent(obj, "category", "顶层", errors)
        if (category != null && category !in rules.categories) {
            errors += "category 必须是 ${rules.categories.joinToString("/")} 之一（收到 $category）"
        }
        val source = stringIfPresent(obj, "source", "顶层", errors)
        if (source != null && source !in rules.sources) {
            errors += "source 必须是 ${rules.sources.joinToString("/")} 之一（收到 $source）"
        }

        // ---- device
        var brand = ""
        var model = ""
        var sdkInt = 0
        val device = obj.opt("device")
        if (device !is JSONObject) {
            errors += "device 必须是对象"
        } else {
            for (key in device.keySetSafe()) {
                if (key in rules.forbiddenKeys) errors += "device 出现禁字段 $key"
                else if (key !in rules.deviceKeys) errors += "device 出现契约 §6 之外的字段 $key"
            }
            brand = stringIfPresent(device, "brand", "device", errors) ?: ""
            model = stringIfPresent(device, "model", "device", errors) ?: ""
            sdkInt = intRequired(device, "sdkInt", "device", errors) ?: 0
        }

        // ---- display
        var width = 0
        var height = 0
        var densityDpi = 0
        var rotation = 0
        var fontScale = 1.0
        var uiScale = 1.0
        var systemReportsRound = false
        var insets = RoundInsets.Insets(0, 0, 0, 0)
        val display = obj.opt("display")
        if (display !is JSONObject) {
            errors += "display 必须是对象"
        } else {
            for (key in display.keySetSafe()) {
                if (key in rules.forbiddenKeys) errors += "display 出现禁字段 $key"
                else if (key !in rules.displayKeys) errors += "display 出现契约 §6 之外的字段 $key"
            }
            for (key in rules.displayKeys) {
                if (!display.has(key)) errors += "display 缺字段 $key"
            }
            width = intIfPresent(display, "physicalWidthPx", "display", errors) ?: 0
            height = intIfPresent(display, "physicalHeightPx", "display", errors) ?: 0
            densityDpi = intIfPresent(display, "densityDpi", "display", errors) ?: 0
            rotation = intIfPresent(display, "rotation", "display", errors) ?: 0
            fontScale = numberIfPresent(display, "fontScale", "display", errors) ?: 1.0
            uiScale = numberIfPresent(display, "uiScale", "display", errors) ?: 1.0
            systemReportsRound = boolIfPresent(display, "systemReportsRound", "display", errors) ?: false
            val insetsObj = display.opt("insets")
            if (insetsObj !is JSONObject) {
                errors += "display.insets 必须是对象"
            } else {
                for (key in insetsObj.keySetSafe()) {
                    if (key !in rules.insetsKeys) errors += "display.insets 出现未知字段 $key"
                }
                insets = RoundInsets.Insets(
                    intRequired(insetsObj, "left", "display.insets", errors) ?: 0,
                    intRequired(insetsObj, "top", "display.insets", errors) ?: 0,
                    intRequired(insetsObj, "right", "display.insets", errors) ?: 0,
                    intRequired(insetsObj, "bottom", "display.insets", errors) ?: 0
                )
            }
        }

        // ---- calibration
        var shape = ScreenProfile.Shape.RECT
        var left = 0
        var top = 0
        var right = 0
        var bottom = 0
        var radii: List<Int> = listOf(0, 0, 0, 0)
        val calibration = obj.opt("calibration")
        if (calibration !is JSONObject) {
            errors += "calibration 必须是对象"
        } else {
            for (key in calibration.keySetSafe()) {
                if (key in rules.forbiddenKeys) errors += "calibration 出现禁字段 $key"
                else if (key !in rules.calibrationKeys) errors += "calibration 出现契约 §6 之外的字段 $key"
            }
            val shapeText = stringIfPresent(calibration, "shape", "calibration", errors)
            if (shapeText != null) {
                if (shapeText !in rules.shapes) {
                    errors += "calibration.shape 必须是 ${rules.shapes.joinToString("/")} 之一（收到 $shapeText）"
                } else {
                    shape = ScreenProfile.Shape.values().first { it.name.equals(shapeText, ignoreCase = true) }
                }
            }
            val bounds = calibration.opt("bounds")
            if (bounds !is JSONObject) {
                errors += "calibration.bounds 必须是对象"
            } else {
                for (key in bounds.keySetSafe()) {
                    if (key !in rules.insetsKeys) errors += "calibration.bounds 出现未知字段 $key"
                }
                left = intRequired(bounds, "left", "calibration.bounds", errors) ?: 0
                top = intRequired(bounds, "top", "calibration.bounds", errors) ?: 0
                right = intRequired(bounds, "right", "calibration.bounds", errors) ?: 0
                bottom = intRequired(bounds, "bottom", "calibration.bounds", errors) ?: 0
            }
            val radiiValue = calibration.opt("radii")
            if (radiiValue !is JSONArray || radiiValue.length() != 4 ||
                !(0 until 4).all { isInt(radiiValue.opt(it)) }
            ) {
                errors += "calibration.radii 必须是恰好 4 个整数"
            } else {
                radii = (0 until 4).map { intValue(radiiValue.opt(it))!! }
            }
        }

        // ---- expect
        var expect = SampleExpect(
            notes = "", scenarios = emptyList(), invalid = false, invalidReason = null,
            rotationPair = null, minUsableWidthPx = null, minRowHeightPx = null,
            minTextWidthPx = null, allowOverlap = false, expectOutOfBounds = emptyList(),
            controlOverrides = emptyMap()
        )
        val expectObj = obj.opt("expect")
        if (expectObj !is JSONObject) {
            errors += "expect 必须是对象"
        } else {
            for (key in expectObj.keySetSafe()) {
                if (key !in rules.expectKeys) errors += "expect 出现未知字段 $key"
            }
            val notes = stringIfPresent(expectObj, "notes", "expect", errors)
            if (notes == null || notes.isBlank()) errors += "expect.notes 必须写清这个用例要防什么"

            val scenarios = ArrayList<String>()
            val scenariosValue = expectObj.opt("scenarios")
            if (scenariosValue !is JSONArray || scenariosValue.length() == 0 ||
                !(0 until scenariosValue.length()).all { scenariosValue.opt(it) is String }
            ) {
                errors += "expect.scenarios 必须是非空字符串数组"
            } else {
                for (i in 0 until scenariosValue.length()) {
                    val tag = scenariosValue.getString(i)
                    if (tag !in rules.scenarioRules) errors += "expect.scenarios 出现未定义场景 $tag"
                    scenarios += tag
                }
            }

            val invalid = boolIfPresent(expectObj, "invalid", "expect", errors) ?: false
            val allowOverlap = boolIfPresent(expectObj, "allowOverlap", "expect", errors) ?: false
            val invalidReason = stringIfPresent(expectObj, "invalidReason", "expect", errors)
            val rotationPair = stringIfPresent(expectObj, "rotationPair", "expect", errors)
            val minUsable = positiveIntIfPresent(expectObj, "minUsableWidthPx", "expect", errors)
            val minRow = positiveIntIfPresent(expectObj, "minRowHeightPx", "expect", errors)
            val minText = positiveIntIfPresent(expectObj, "minTextWidthPx", "expect", errors)

            val expectOutOfBounds = ArrayList<String>()
            val oobValue = expectObj.opt("expectOutOfBounds")
            if (oobValue != null && oobValue != JSONObject.NULL) {
                if (oobValue !is JSONArray || !(0 until oobValue.length()).all { oobValue.opt(it) is String }) {
                    errors += "expect.expectOutOfBounds 必须是字符串数组"
                } else {
                    for (i in 0 until oobValue.length()) {
                        val cid = oobValue.getString(i)
                        if (cid !in rules.controls) errors += "expect.expectOutOfBounds 引用了未知控件 $cid"
                        expectOutOfBounds += cid
                    }
                }
            }

            val overrides = LinkedHashMap<String, Pair<Int, Int>>()
            val overridesValue = expectObj.opt("controlOverrides")
            if (overridesValue != null && overridesValue != JSONObject.NULL) {
                if (overridesValue !is JSONObject) {
                    errors += "expect.controlOverrides 必须是对象"
                } else {
                    for (cid in overridesValue.keySetSafe()) {
                        val spec = overridesValue.opt(cid)
                        if (cid !in rules.controls) {
                            errors += "expect.controlOverrides 引用了未知控件 $cid"
                        } else if (spec !is JSONObject || !isInt(spec.opt("yTop")) || !isInt(spec.opt("yBottom"))) {
                            errors += "expect.controlOverrides.$cid 必须是 {yTop:int,yBottom:int}"
                        } else {
                            overrides[cid] = intValue(spec.opt("yTop"))!! to intValue(spec.opt("yBottom"))!!
                        }
                    }
                }
            }

            expect = SampleExpect(
                notes = notes ?: "",
                scenarios = scenarios,
                invalid = invalid,
                invalidReason = invalidReason,
                rotationPair = rotationPair,
                minUsableWidthPx = minUsable,
                minRowHeightPx = minRow,
                minTextWidthPx = minText,
                allowOverlap = allowOverlap,
                expectOutOfBounds = expectOutOfBounds,
                controlOverrides = overrides
            )
        }

        // ---- 脱敏：顶层字符串里不许出现 IP 样式内容
        for (key in obj.keySetSafe()) {
            val value = obj.opt(key)
            if (value is String && IP_REGEX.containsMatchIn(value)) {
                errors += "字段 $key 的字符串里出现 IP 样式内容（导出必须脱敏）"
            }
        }

        if (errors.isNotEmpty()) return ParseOutcome(null, errors)

        val profile = ScreenProfile(
            width = width, height = height, rotation = rotation, shape = shape,
            left = left, top = top, right = right, bottom = bottom, radii = radii
        )
        return ParseOutcome(
            DisplayProfileSample(
                path = path,
                name = name!!,
                category = category!!,
                source = source!!,
                brand = brand,
                model = model,
                sdkInt = sdkInt,
                densityDpi = densityDpi,
                fontScale = fontScale,
                uiScale = uiScale,
                systemReportsRound = systemReportsRound,
                insets = insets,
                profile = profile,
                expect = expect
            ),
            emptyList()
        )
    }

    // ------------------------------------------------------------ 类型小工具

    /** JSON 整数：Int / Int 范围内的 Long / 恰好是整数的有限 Double（与预览工具 `_is_int` 一致）。 */
    private fun isInt(value: Any?): Boolean = when (value) {
        is Boolean -> false
        is Int -> true
        is Long -> value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()
        is Double -> value.isFinite() && value == Math.floor(value) &&
            value >= Int.MIN_VALUE.toDouble() && value <= Int.MAX_VALUE.toDouble()
        else -> false
    }

    private fun intValue(value: Any?): Int? = when {
        value is Int -> value
        value is Long -> value.toInt()
        value is Double -> value.toInt()
        else -> null
    }

    private fun describe(value: Any?): String = when {
        value == null || value == JSONObject.NULL -> "null"
        else -> value.toString()
    }

    /** 字段存在时必须是整数；缺字段不报错（缺字段由字段集检查负责）。 */
    private fun intIfPresent(obj: JSONObject, key: String, where: String, errors: MutableList<String>): Int? {
        if (!obj.has(key)) return null
        val value = obj.opt(key)
        if (!isInt(value)) {
            errors += "$where.$key 必须是整数（收到 ${describe(value)}）"
            return null
        }
        return intValue(value)
    }

    /** 字段必须存在且是整数。 */
    private fun intRequired(obj: JSONObject, key: String, where: String, errors: MutableList<String>): Int? {
        if (!obj.has(key)) {
            errors += "$where.$key 必须是整数（缺字段）"
            return null
        }
        return intIfPresent(obj, key, where, errors)
    }

    private fun positiveIntIfPresent(
        obj: JSONObject,
        key: String,
        where: String,
        errors: MutableList<String>
    ): Int? {
        if (!obj.has(key)) return null
        val value = intIfPresent(obj, key, where, errors) ?: return null
        if (value <= 0) {
            errors += "$where.$key 必须是正整数（收到 $value）"
            return null
        }
        return value
    }

    private fun numberIfPresent(obj: JSONObject, key: String, where: String, errors: MutableList<String>): Double? {
        if (!obj.has(key)) return null
        val value = obj.opt(key)
        if (value is Boolean || value !is Number || !value.toDouble().isFinite()) {
            errors += "$where.$key 必须是有限数值（收到 ${describe(value)}）"
            return null
        }
        return value.toDouble()
    }

    private fun boolIfPresent(obj: JSONObject, key: String, where: String, errors: MutableList<String>): Boolean? {
        if (!obj.has(key)) return null
        val value = obj.opt(key)
        if (value !is Boolean) {
            errors += "$where.$key 必须是 JSON 布尔（收到 ${describe(value)}）"
            return null
        }
        return value
    }

    private fun stringIfPresent(obj: JSONObject, key: String, where: String, errors: MutableList<String>): String? {
        if (!obj.has(key)) return null
        val value = obj.opt(key)
        if (value !is String) {
            errors += "$where.$key 必须是字符串（收到 ${describe(value)}）"
            return null
        }
        return value
    }
}

// ------------------------------------------------------------ org.json 小工具

private fun JSONObject.keySetSafe(): Set<String> {
    val out = LinkedHashSet<String>()
    val iterator = keys()
    while (iterator.hasNext()) out.add(iterator.next())
    return out
}

private fun JSONArray.toStringList(): List<String> = (0 until length()).map { getString(it) }

private fun <T> JSONArray.mapObjects(block: (JSONObject) -> T): List<T> =
    (0 until length()).map { block(getJSONObject(it)) }
