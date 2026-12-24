package com.RobinNotBad.BiliClient.util.display

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min

/** 客户端信息（`client` 段）。 */
data class DisplayClientInfo(
    val appVersionName: String,
    val appVersionCode: Int,
    val flavor: String,
    val geometryVersion: Int = DisplaySamplePayload.GEOMETRY_VERSION
)

/**
 * 设备信息（`device` 段）。
 *
 * [brand] / [model] 为 null 表示**整个字段省略**（契约 §1.1：用户关闭「包含设备型号」时
 * 不是空串、是不出现）。采集侧负责在开关关闭时传 null，这里只保证「null 就不写键」。
 */
data class DisplayDeviceInfo(
    val category: String,
    val brand: String?,
    val model: String?,
    val sdkInt: Int
) {
    companion object {
        /** 不带型号的设备信息（用户关闭「包含设备型号」时用）。 */
        fun withoutModel(category: String, sdkInt: Int) = DisplayDeviceInfo(category, null, null, sdkInt)
    }
}

/** 物理屏幕轮廓与系统限制（`display` 段）。 */
data class DisplayMetricsInfo(
    val physicalWidthPx: Int,
    val physicalHeightPx: Int,
    val windowWidthPx: Int,
    val windowHeightPx: Int,
    val densityDpi: Int,
    val density: Float,
    val fontScale: Float,
    val uiScale: Float,
    val rotation: Int,
    val systemReportsRound: Boolean,
    val insets: InsetsBox,
    val cutout: InsetsBox?
)

/** 自动识别结果（`calibration.autoDetected`）。 */
data class AutoDetectedShape(
    val shape: String,
    val bounds: InsetsBox,
    val radii: List<Int>
)

/** 用户确认的可视区域（`calibration` 段，圆心 / 直径 / 半轴由边界推导）。 */
data class CalibrationShape(
    val source: String,
    val shape: String,
    val bounds: InsetsBox,
    val radii: List<Int>,
    val previewConfirmed: Boolean,
    val autoDetected: AutoDetectedShape? = null
)

/** 原有百分比边距（`calibration.paddingPercents`）。 */
data class PaddingPercents(val h: Int, val top: Int, val bottom: Int)

/** 个人布局偏好（`layout` 段）。 */
data class LayoutPrefs(val roundMode: Boolean, val immersive: Boolean, val topbarHeightPx: Int)

/** 适配结果（`result` 段，默认全 false / 0）。 */
data class SampleResult(
    val clipped: Boolean = false,
    val unclickable: Boolean = false,
    val overWhitespace: Boolean = false,
    val pages: List<String> = emptyList(),
    val rating: Int = 0
)

/** 一份待上传样本的全部输入。 */
data class SampleInput(
    val client: DisplayClientInfo,
    val device: DisplayDeviceInfo,
    val display: DisplayMetricsInfo,
    val calibration: CalibrationShape,
    val padding: PaddingPercents,
    val layout: LayoutPrefs,
    val result: SampleResult = SampleResult()
)

/** 一条适配效果反馈的全部输入。 */
data class FeedbackInput(
    val client: DisplayClientInfo,
    val device: DisplayDeviceInfo,
    val page: String,
    val issues: List<String>,
    val rating: Int,
    val comment: String,
    val sampleId: String? = null
)

/**
 * 屏幕样本报文的**构造与本地自校验**（纯函数，不碰 android.*，可单测）。
 *
 * 唯一口径是 `docs/display-samples.md`：§0 总则（禁止收集清单、体积上限、schemaVersion）、
 * §1 样本上报、§2 反馈。构造完必须过一遍 [validateSampleText] / [validateFeedbackText]，
 * 不合法就**不上传**——服务端是「超限直接拒绝」，客户端先自拦一次才不会把坏数据堆进队列。
 */
object DisplaySamplePayload {

    /** 报文版本（契约 §0.2）。服务端收到缺失 / <1 / >1 一律 400。 */
    const val SCHEMA_VERSION = 1

    /** 几何算法版本（`client.geometryVersion`，`ScreenProfile` 结构变更时 +1）。 */
    const val GEOMETRY_VERSION = 1

    /** 上传体积上限：64 KiB（契约 §0.5）。 */
    const val MAX_BYTES = 64 * 1024

    /** 备注上限（契约 §2）。 */
    const val MAX_COMMENT_CHARS = 200

    const val MAX_ISSUES = 6
    const val MAX_PAGES = 8

    /** 可视区域占物理尺寸的下限（契约 §1.2 第 2 条：低于 70% 说明客户端或数据异常）。 */
    const val MIN_VISIBLE_PERCENT = 70

    const val MAX_APP_VERSION_NAME = 32
    const val MAX_FLAVOR = 16
    const val MAX_BRAND = 32
    const val MAX_MODEL = 64
    const val MAX_ID = 64

    val CATEGORIES = listOf("watch", "phone", "dictionary_pen", "other")
    val SHAPES = listOf("rect", "rounded", "circle", "ellipse")
    val SOURCES = listOf("manual", "preset", "auto")
    val FLAVORS = listOf("standard", "coexist")

    // 页面类型与问题类型是契约 §2 规定的**枚举值**（不是 SP 键，别跟 SettingsKeys 混）。
    // 界面层按这些常量取文案，两边各写一份字面量迟早走偏。
    const val PAGE_PLAYER = "player"
    const val PAGE_SHORTVIDEO = "shortvideo"
    const val PAGE_REPLY = "reply"
    const val PAGE_LIST = "list"
    const val PAGE_DIALOG = "dialog"
    const val PAGE_SETTINGS = "settings"
    const val PAGE_DISGUISE = "disguise"
    const val PAGE_OTHER = "other"

    const val ISSUE_CLIPPED = "clipped"
    const val ISSUE_UNCLICKABLE = "unclickable"
    const val ISSUE_OVER_WHITESPACE = "over_whitespace"
    const val ISSUE_MISALIGNED = "misaligned"
    const val ISSUE_TEXT_TOO_SMALL = "text_too_small"
    const val ISSUE_OTHER = "other"

    val PAGES = listOf(
        PAGE_PLAYER, PAGE_SHORTVIDEO, PAGE_REPLY, PAGE_LIST,
        PAGE_DIALOG, PAGE_SETTINGS, PAGE_DISGUISE, PAGE_OTHER
    )
    val ISSUES = listOf(
        ISSUE_CLIPPED, ISSUE_UNCLICKABLE, ISSUE_OVER_WHITESPACE,
        ISSUE_MISALIGNED, ISSUE_TEXT_TOO_SMALL, ISSUE_OTHER
    )

    private val HEX = "0123456789abcdef".toCharArray()

    /**
     * 新生成一个随机 ID（`sampleId` / `feedbackId`）。
     *
     * 契约 §0.4：每次生成待上传样本时**新生成**一个 UUID，不复用、不派生自任何设备标识。
     * 这里只依赖 `java.util.UUID.randomUUID()`，与安装号、设备号、ANDROID_ID 毫无关系。
     */
    fun newId(): String = UUID.randomUUID().toString().replace("-", "")

    // ==================== 构造 ====================

    /**
     * 按契约 §1 生成样本报文。
     *
     * @param sampleId 默认新生成；单测可以传固定值
     */
    fun buildSample(input: SampleInput, sampleId: String = newId()): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("sampleId", sampleId)
        root.put("client", clientJson(input.client))
        root.put("device", deviceJson(input.device))
        root.put("display", displayJson(input.display))
        root.put("calibration", calibrationJson(input.calibration, input.display, input.padding))
        root.put("layout", layoutJson(input.layout))
        root.put("result", resultJson(input.result))
        return root
    }

    /** 样本报文的文本形式（就是最终上传的那串）。 */
    fun buildSampleText(input: SampleInput, sampleId: String = newId()): String =
        buildSample(input, sampleId).toString()

    /** 按契约 §2 生成反馈报文。 */
    fun buildFeedback(input: FeedbackInput, feedbackId: String = newId()): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("feedbackId", feedbackId)
        // 关联样本是可选字段：没有就整个省略（契约 §2）。
        if (!input.sampleId.isNullOrBlank()) root.put("sampleId", input.sampleId)
        root.put("client", clientJson(input.client))
        root.put("device", deviceJson(input.device))
        root.put("page", input.page)
        val issues = JSONArray()
        val seen = LinkedHashSet<String>()
        for (issue in input.issues) if (seen.add(issue)) issues.put(issue)
        root.put("issues", issues)
        root.put("rating", input.rating)
        root.put("comment", stripControlChars(input.comment))
        return root
    }

    fun buildFeedbackText(input: FeedbackInput, feedbackId: String = newId()): String =
        buildFeedback(input, feedbackId).toString()

    private fun clientJson(client: DisplayClientInfo): JSONObject = JSONObject()
        .put("appVersionName", clip(client.appVersionName, MAX_APP_VERSION_NAME))
        .put("appVersionCode", client.appVersionCode)
        .put("flavor", clip(client.flavor, MAX_FLAVOR))
        .put("geometryVersion", client.geometryVersion)

    private fun deviceJson(device: DisplayDeviceInfo): JSONObject {
        val o = JSONObject()
        o.put("category", device.category)
        // 型号开关关闭时调用方传 null，这里就**不写这个键**（不是写空串）。
        val brand = device.brand?.let { clip(it, MAX_BRAND) }
        if (!brand.isNullOrBlank()) o.put("brand", brand)
        val model = device.model?.let { clip(it, MAX_MODEL) }
        if (!model.isNullOrBlank()) o.put("model", model)
        o.put("sdkInt", device.sdkInt)
        return o
    }

    private fun displayJson(display: DisplayMetricsInfo): JSONObject {
        val o = JSONObject()
        o.put("physicalWidthPx", display.physicalWidthPx)
        o.put("physicalHeightPx", display.physicalHeightPx)
        o.put("windowWidthPx", display.windowWidthPx)
        o.put("windowHeightPx", display.windowHeightPx)
        o.put("densityDpi", display.densityDpi)
        o.put("density", display.density.toDouble())
        o.put("fontScale", display.fontScale.toDouble())
        o.put("uiScale", display.uiScale.toDouble())
        o.put("rotation", display.rotation)
        o.put("systemReportsRound", display.systemReportsRound)
        o.put("insets", boxJson(display.insets))
        // 缺口取不到就是 JSON null（契约 §1.1），不能省键。
        if (display.cutout == null) o.put("cutout", JSONObject.NULL) else o.put("cutout", boxJson(display.cutout))
        return o
    }

    private fun calibrationJson(
        calibration: CalibrationShape,
        display: DisplayMetricsInfo,
        padding: PaddingPercents
    ): JSONObject {
        val o = JSONObject()
        o.put("source", calibration.source)
        o.put("shape", calibration.shape)
        o.put("bounds", boxJson(calibration.bounds))
        o.put("radii", JSONArray(calibration.radii))
        // 圆心 / 直径 / 半轴一律**由边界推导**，不让调用方各写一份（否则同一份边界能算出两个圆心）。
        val w = display.physicalWidthPx - calibration.bounds.left - calibration.bounds.right
        val h = display.physicalHeightPx - calibration.bounds.top - calibration.bounds.bottom
        o.put("center", JSONObject()
            .put("x", calibration.bounds.left + w / 2.0)
            .put("y", calibration.bounds.top + h / 2.0))
        // 圆屏直径；非圆屏填可视区域短边（契约 §1.1）。
        o.put("diameterPx", min(w, h).toDouble())
        o.put("semiAxes", JSONObject().put("a", w / 2.0).put("b", h / 2.0))
        o.put("previewConfirmed", calibration.previewConfirmed)
        val auto = calibration.autoDetected
        if (auto == null) {
            o.put("autoDetected", JSONObject.NULL)
        } else {
            o.put("autoDetected", JSONObject()
                .put("shape", auto.shape)
                .put("bounds", boxJson(auto.bounds))
                .put("radii", JSONArray(auto.radii)))
        }
        o.put("paddingPercents", JSONObject()
            .put("h", padding.h)
            .put("top", padding.top)
            .put("bottom", padding.bottom))
        return o
    }

    private fun layoutJson(layout: LayoutPrefs): JSONObject = JSONObject()
        .put("roundMode", layout.roundMode)
        .put("immersive", layout.immersive)
        .put("topbarHeightPx", layout.topbarHeightPx)

    private fun resultJson(result: SampleResult): JSONObject = JSONObject()
        .put("clipped", result.clipped)
        .put("unclickable", result.unclickable)
        .put("overWhitespace", result.overWhitespace)
        .put("pages", JSONArray(result.pages))
        .put("rating", result.rating)

    /** 机器生成的短字符串：去控制字符后按上限截断（服务端对超限是直接拒绝，客户端先截）。 */
    private fun clip(raw: String, limit: Int): String {
        val clean = stripControlChars(raw)
        return if (clean.length > limit) clean.substring(0, limit) else clean
    }

    // ==================== 去重键 ====================

    /**
     * 本地内容去重键：同一份几何（设备 + 显示 + 校准）只入队一次。
     *
     * 口径跟契约 §1.3 的服务端去重键一致——`layout` 与 `result` 是个人偏好、不参与；
     * `center` / `diameterPx` / `semiAxes` 由边界推导，不重复参与（否则只是把同一份数据算两遍）。
     * 浮点固定 3 位小数，缺省字段按 `-` 占位，字段顺序固定，所以同一份几何的键一定相同。
     */
    fun contentKey(input: SampleInput): String {
        val d = input.display
        val c = input.calibration
        val sb = StringBuilder(256)
        sb.append("v1|device|").append(input.device.category).append('|')
            .append(input.device.brand ?: "-").append('|')
            .append(input.device.model ?: "-").append('|')
            .append(input.device.sdkInt).append('|')
        sb.append("display|").append(d.physicalWidthPx).append('|').append(d.physicalHeightPx).append('|')
            .append(d.windowWidthPx).append('|').append(d.windowHeightPx).append('|')
            .append(d.densityDpi).append('|').append(fixed3(d.density)).append('|')
            .append(fixed3(d.fontScale)).append('|').append(fixed3(d.uiScale)).append('|')
            .append(d.rotation).append('|').append(d.systemReportsRound).append('|')
            .append(boxKey(d.insets)).append('|').append(d.cutout?.let { boxKey(it) } ?: "-").append('|')
        sb.append("calibration|").append(c.source).append('|').append(c.shape).append('|')
            .append(boxKey(c.bounds)).append('|').append(c.radii.joinToString(",")).append('|')
            .append(c.previewConfirmed).append('|')
            .append(c.autoDetected?.let {
                it.shape + "/" + boxKey(it.bounds) + "/" + it.radii.joinToString(",")
            } ?: "-").append('|')
            .append(input.padding.h).append('|').append(input.padding.top).append('|')
            .append(input.padding.bottom)
        return sha256Hex(sb.toString())
    }

    /**
     * 反馈去重键：同一份「页面 + 问题 + 评分 + 备注」不重复入队。
     *
     * 问题类型是**集合**语义：勾选顺序不同但集合相同的两份反馈是同一份，不该各入队一次，所以排序后再拼。
     */
    fun feedbackKey(input: FeedbackInput): String = sha256Hex(
        "feedback|" + input.page + "|" + input.issues.distinct().sorted().joinToString(",") + "|" +
            input.rating + "|" + stripControlChars(input.comment)
    )

    private fun boxKey(box: InsetsBox): String =
        box.left.toString() + "," + box.top + "," + box.right + "," + box.bottom

    private fun fixed3(value: Float): String = String.format(Locale.US, "%.3f", value)

    /** SHA-256 的小写十六进制串。 */
    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    // ==================== 本地自校验 ====================

    /** 校验最终要上传的那串文本：JSON 合法性 + 几何规则 + 体积上限。 */
    fun validateSampleText(text: String): Validation {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return Validation.failed("报文不是合法 JSON")
        }
        val validation = validateSample(root)
        val size = utf8Size(text)
        if (size > MAX_BYTES) {
            return validation.copy(
                ok = false,
                errors = validation.errors + "体积 ${size} 字节，超过上限 $MAX_BYTES 字节"
            )
        }
        return validation
    }

    fun validateFeedbackText(text: String): Validation {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return Validation.failed("报文不是合法 JSON")
        }
        val validation = validateFeedback(root)
        val size = utf8Size(text)
        if (size > MAX_BYTES) {
            return validation.copy(
                ok = false,
                errors = validation.errors + "体积 ${size} 字节，超过上限 $MAX_BYTES 字节"
            )
        }
        return validation
    }

    /** 契约 §1.1 字段口径 + §1.2 几何有效性，全部在本地先过一遍。 */
    fun validateSample(root: JSONObject): Validation {
        val r = Report()
        val schema = root.intValue("schemaVersion")
        if (schema == null || schema != SCHEMA_VERSION) r.err("schemaVersion 必须是 $SCHEMA_VERSION")
        checkId(root, "sampleId", r)

        checkClient(root.objectValue("client"), r)
        checkDevice(root.objectValue("device"), r)

        var physW = 0
        var physH = 0
        val display = root.objectValue("display")
        if (display == null) {
            r.err("display 段缺失")
        } else {
            val pw = display.intValue("physicalWidthPx")
            val ph = display.intValue("physicalHeightPx")
            if (pw == null || pw !in 16..16384) r.err("display.physicalWidthPx 必须在 16..16384")
            if (ph == null || ph !in 16..16384) r.err("display.physicalHeightPx 必须在 16..16384")
            if (pw != null && ph != null && pw in 16..16384 && ph in 16..16384) {
                physW = pw
                physH = ph
            }
            val ww = display.intValue("windowWidthPx")
            val wh = display.intValue("windowHeightPx")
            if (ww == null || ww !in 1..16384) r.err("display.windowWidthPx 必须在 1..16384")
            else if (pw != null && ww > pw) r.err("display.windowWidthPx 不得大于物理宽度")
            if (wh == null || wh !in 1..16384) r.err("display.windowHeightPx 必须在 1..16384")
            else if (ph != null && wh > ph) r.err("display.windowHeightPx 不得大于物理高度")
            val dpi = display.intValue("densityDpi")
            if (dpi == null || dpi !in 40..1280) r.err("display.densityDpi 必须在 40..1280")
            val density = display.finiteNumber("density")
            if (density == null || density < 0.25 || density > 8.0) r.err("display.density 必须在 0.25..8")
            val fontScale = display.finiteNumber("fontScale")
            if (fontScale == null || fontScale < 0.5 || fontScale > 3.0) r.err("display.fontScale 必须在 0.5..3")
            val uiScale = display.finiteNumber("uiScale")
            if (uiScale == null || uiScale < 0.25 || uiScale > 4.0) r.err("display.uiScale 必须在 0.25..4")
            val rotation = display.intValue("rotation")
            if (rotation == null || rotation !in 0..3) r.err("display.rotation 必须在 0..3")
            if (display.boolValue("systemReportsRound") == null) r.err("display.systemReportsRound 必须是布尔")
            val insets = display.objectValue("insets")
            if (insets == null) {
                r.err("display.insets 缺失")
            } else {
                val box = boxFrom(insets)
                if (box == null) {
                    r.err("display.insets 四边必须是非负整数")
                } else if (physW > 0 && physH > 0 &&
                    (box.left > physW || box.right > physW || box.top > physH || box.bottom > physH)
                ) {
                    r.err("display.insets 单边不得超过对应物理边")
                }
            }
            val cutoutRaw = display.opt("cutout")
            if (cutoutRaw != null && cutoutRaw !== JSONObject.NULL) {
                val cutout = display.objectValue("cutout")
                if (cutout == null) r.err("display.cutout 必须是对象或 null")
                else if (boxFrom(cutout) == null) r.err("display.cutout 四边必须是非负整数")
            }
        }

        checkCalibration(root.objectValue("calibration"), physW, physH, r)

        val layout = root.objectValue("layout")
        if (layout == null) {
            r.err("layout 段缺失")
        } else {
            if (layout.boolValue("roundMode") == null) r.err("layout.roundMode 必须是布尔")
            if (layout.boolValue("immersive") == null) r.err("layout.immersive 必须是布尔")
            val topbar = layout.intValue("topbarHeightPx")
            if (topbar == null || topbar !in 0..512) r.err("layout.topbarHeightPx 必须在 0..512")
        }

        val result = root.objectValue("result")
        if (result == null) {
            r.err("result 段缺失")
        } else {
            for (key in listOf("clipped", "unclickable", "overWhitespace")) {
                if (result.boolValue(key) == null) r.err("result.$key 必须是布尔")
            }
            val pages = result.arrayValue("pages")
            if (pages == null) {
                r.err("result.pages 必须是数组")
            } else {
                if (pages.length() > MAX_PAGES) r.err("result.pages 最多 $MAX_PAGES 个")
                for (i in 0 until pages.length()) {
                    val page = pages.opt(i) as? String
                    if (page == null || page !in PAGES) {
                        r.err("result.pages[$i] 不在允许的页面类型里")
                        break
                    }
                }
            }
            val rating = result.intValue("rating")
            if (rating == null || rating !in 0..5) r.err("result.rating 必须在 0..5")
        }
        return r.build()
    }

    /** 契约 §2 反馈报文校验。 */
    fun validateFeedback(root: JSONObject): Validation {
        val r = Report()
        val schema = root.intValue("schemaVersion")
        if (schema == null || schema != SCHEMA_VERSION) r.err("schemaVersion 必须是 $SCHEMA_VERSION")
        checkId(root, "feedbackId", r)
        val sampleId = root.stringValue("sampleId")
        if (sampleId != null && (sampleId.length > MAX_ID || hasControlChars(sampleId))) {
            r.err("sampleId 超长或含控制字符")
        }
        checkClient(root.objectValue("client"), r)
        checkDevice(root.objectValue("device"), r)

        val page = root.stringValue("page")
        if (page == null || page !in PAGES) r.err("page 不在允许的页面类型里")

        val issues = root.arrayValue("issues")
        if (issues == null) {
            r.err("issues 必须是数组")
        } else {
            if (issues.length() > MAX_ISSUES) r.err("issues 最多 $MAX_ISSUES 个")
            val seen = HashSet<String>()
            for (i in 0 until issues.length()) {
                val issue = issues.opt(i) as? String
                if (issue == null || issue !in ISSUES) {
                    r.err("issues[$i] 不在允许的问题类型里")
                    break
                }
                if (!seen.add(issue)) {
                    r.err("issues 里有重复项：$issue")
                    break
                }
            }
        }

        val rating = root.intValue("rating")
        if (rating == null || rating !in 0..5) r.err("rating 必须在 0..5")

        val comment = root.stringValue("comment")
        if (comment == null) {
            r.err("comment 缺失（可以是空串，但不能没有这个键）")
        } else if (comment.length > MAX_COMMENT_CHARS) {
            r.err("comment 超过 $MAX_COMMENT_CHARS 字")
        } else if (hasControlChars(comment)) {
            r.err("comment 含控制字符")
        }
        return r.build()
    }

    private fun checkId(root: JSONObject, key: String, r: Report) {
        val id = root.stringValue(key)
        if (id == null || id.isBlank()) r.err("$key 缺失")
        else if (id.length > MAX_ID) r.err("$key 超过 $MAX_ID 字符")
        else if (hasControlChars(id)) r.err("$key 含控制字符")
    }

    private fun checkClient(client: JSONObject?, r: Report) {
        if (client == null) {
            r.err("client 段缺失")
            return
        }
        val name = client.stringValue("appVersionName")
        if (name == null || name.isBlank() || name.length > MAX_APP_VERSION_NAME) {
            r.err("client.appVersionName 缺失或超过 $MAX_APP_VERSION_NAME 字符")
        }
        val code = client.intValue("appVersionCode")
        if (code == null || code < 0) r.err("client.appVersionCode 必须 ≥ 0")
        val flavor = client.stringValue("flavor")
        if (flavor == null || flavor !in FLAVORS) r.err("client.flavor 必须是 standard / coexist")
        val geometry = client.intValue("geometryVersion")
        if (geometry == null || geometry < 1) r.err("client.geometryVersion 必须 ≥ 1")
    }

    private fun checkDevice(device: JSONObject?, r: Report) {
        if (device == null) {
            r.err("device 段缺失")
            return
        }
        val category = device.stringValue("category")
        if (category == null || category !in CATEGORIES) {
            r.err("device.category 必须是 watch / phone / dictionary_pen / other")
        }
        // brand / model 是可选字段：缺失合法（用户关闭了「包含设备型号」），出现则必须是合规字符串。
        val brand = device.stringValue("brand")
        if (brand != null && (brand.length > MAX_BRAND || hasControlChars(brand))) {
            r.err("device.brand 超过 $MAX_BRAND 字符或含控制字符")
        }
        val model = device.stringValue("model")
        if (model != null && (model.length > MAX_MODEL || hasControlChars(model))) {
            r.err("device.model 超过 $MAX_MODEL 字符或含控制字符")
        }
        val sdk = device.intValue("sdkInt")
        if (sdk == null || sdk !in 1..40) r.err("device.sdkInt 必须在 1..40")
    }

    private fun checkCalibration(calibration: JSONObject?, physW: Int, physH: Int, r: Report) {
        if (calibration == null) {
            r.err("calibration 段缺失")
            return
        }
        val source = calibration.stringValue("source")
        if (source == null || source !in SOURCES) r.err("calibration.source 必须是 manual / preset / auto")
        val shape = calibration.stringValue("shape")
        if (shape == null || shape !in SHAPES) r.err("calibration.shape 必须是 rect / rounded / circle / ellipse")
        if (calibration.boolValue("previewConfirmed") == null) {
            r.err("calibration.previewConfirmed 必须是布尔")
        }
        val diameter = calibration.finiteNumber("diameterPx")
        if (diameter == null || diameter <= 0) r.err("calibration.diameterPx 必须 > 0")

        val padding = calibration.objectValue("paddingPercents")
        if (padding == null) {
            r.err("calibration.paddingPercents 缺失")
        } else {
            for (key in listOf("h", "top", "bottom")) {
                val value = padding.intValue(key)
                if (value == null || value !in 0..30) r.err("calibration.paddingPercents.$key 必须在 0..30")
            }
        }

        val bounds = calibration.objectValue("bounds")?.let { boxFrom(it) }
        if (bounds == null) {
            r.err("calibration.bounds 四边必须是非负整数")
            return
        }
        if (physW <= 0 || physH <= 0) return // 物理尺寸本身就非法，上面已经报过，不重复推导

        // §1.2 第 1 条：每条边 < 对应物理边长；可视宽高 ≥ 1。
        if (bounds.left >= physW) r.err("calibration.bounds.left 必须小于物理宽度")
        if (bounds.right >= physW) r.err("calibration.bounds.right 必须小于物理宽度")
        if (bounds.top >= physH) r.err("calibration.bounds.top 必须小于物理高度")
        if (bounds.bottom >= physH) r.err("calibration.bounds.bottom 必须小于物理高度")
        val w = physW - bounds.left - bounds.right
        val h = physH - bounds.top - bounds.bottom
        if (w < 1 || h < 1) {
            r.err("可视区域宽高必须 ≥ 1（实际 ${w}x$h）")
            return
        }
        // §1.2 第 2 条：不得小于物理的一半；低于 70% 客户端自己就不该出现。
        if (w * 2 < physW || h * 2 < physH) {
            r.err("可视区域不得小于物理的一半（实际 ${w}x$h / ${physW}x$physH）")
        } else if (w * 100 < physW * MIN_VISIBLE_PERCENT || h * 100 < physH * MIN_VISIBLE_PERCENT) {
            r.err("可视区域低于 $MIN_VISIBLE_PERCENT%（实际 ${w}x$h / ${physW}x$physH）")
        }

        // §1.2 第 3 条：恰好 4 个半径，每个 0..min(w,h)/2。
        val radii = calibration.arrayValue("radii")
        if (radii == null || radii.length() != 4) {
            r.err("calibration.radii 必须恰好 4 个")
        } else {
            val maxRadius = min(w, h) / 2
            for (i in 0 until 4) {
                val radius = radii.intAt(i)
                if (radius == null || radius < 0 || radius > maxRadius) {
                    r.err("calibration.radii[$i] 必须在 0..$maxRadius")
                    break
                }
            }
            // §1.2 第 4 条：rect 却有非零圆角 → 只标记，不拒绝。
            if (shape == "rect") {
                for (i in 0 until 4) {
                    val radius = radii.intAt(i) ?: 0
                    if (radius != 0) {
                        r.warn("shape_mismatch：形状是 rect 但存在非零圆角")
                        break
                    }
                }
            }
        }
        // §1.2 第 4 条：circle 但宽高差超过 2 → 只标记。
        if (shape == "circle" && abs(w - h) > 2) {
            r.warn("shape_mismatch：形状是 circle 但可视宽高相差 ${abs(w - h)}")
        }

        // §1.2 第 5 条：圆心落在物理屏幕矩形内；半轴不超过物理半边长。
        val center = calibration.objectValue("center")
        if (center == null) {
            r.err("calibration.center 缺失")
        } else {
            val cx = center.finiteNumber("x")
            val cy = center.finiteNumber("y")
            if (cx == null || cy == null) {
                r.err("calibration.center.x / y 必须是有限数值")
            } else if (cx < 0 || cx > physW || cy < 0 || cy > physH) {
                r.err("calibration.center 必须落在物理屏幕矩形内")
            } else if (shape == "circle" || shape == "ellipse") {
                // §1.2 第 6 条：偏心屏真实存在，只标记。
                val dx = abs(cx - (bounds.left + w / 2.0))
                val dy = abs(cy - (bounds.top + h / 2.0))
                if (dx > physW * 0.02 || dy > physH * 0.02) {
                    r.warn("eccentric：圆心偏离可视区中心（${dx.toInt()}, ${dy.toInt()}）")
                }
            }
        }
        val semiAxes = calibration.objectValue("semiAxes")
        if (semiAxes == null) {
            r.err("calibration.semiAxes 缺失")
        } else {
            val a = semiAxes.finiteNumber("a")
            val b = semiAxes.finiteNumber("b")
            if (a == null || b == null || a <= 0 || b <= 0) {
                r.err("calibration.semiAxes.a / b 必须 > 0")
            } else if (a > physW / 2.0 || b > physH / 2.0) {
                r.err("calibration.semiAxes 不得超过物理半边长")
            }
        }

        // §1.2 第 7 条：与自动识别逐边比较，差超过 25% 只标记。
        val autoRaw = calibration.opt("autoDetected")
        if (autoRaw != null && autoRaw !== JSONObject.NULL) {
            val auto = calibration.objectValue("autoDetected")
            if (auto == null) {
                r.err("calibration.autoDetected 必须是对象或 null")
                return
            }
            val autoShape = auto.stringValue("shape")
            if (autoShape == null || autoShape !in SHAPES) r.err("calibration.autoDetected.shape 非法")
            val autoBounds = auto.objectValue("bounds")?.let { boxFrom(it) }
            if (autoBounds == null) {
                r.err("calibration.autoDetected.bounds 四边必须是非负整数")
            } else {
                val limitX = physW * 0.25
                val limitY = physH * 0.25
                if (abs(bounds.left - autoBounds.left) > limitX ||
                    abs(bounds.right - autoBounds.right) > limitX ||
                    abs(bounds.top - autoBounds.top) > limitY ||
                    abs(bounds.bottom - autoBounds.bottom) > limitY
                ) {
                    r.warn("auto_mismatch：校准与自动识别某一边相差超过 25%")
                }
            }
            val autoRadii = auto.arrayValue("radii")
            if (autoRadii == null || autoRadii.length() != 4) {
                r.err("calibration.autoDetected.radii 必须恰好 4 个")
            }
        }
    }
}
