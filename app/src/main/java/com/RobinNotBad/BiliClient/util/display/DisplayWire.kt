package com.RobinNotBad.BiliClient.util.display

import org.json.JSONObject

/** 一条云端预设（`GET /display/presets` 的元素）。本阶段服务端不下发，解析只为容错。 */
data class PresetProfile(
    val brand: String?,
    val model: String?,
    val shape: String,
    val bounds: InsetsBox,
    val radii: List<Int>,
    val sdkInt: Int?
)

/** 预设查询结果：[available] 为 false 时 [presets] 一定是空的，调用方不得因此影响本地校准。 */
data class PresetsResult(
    val available: Boolean,
    val presets: List<PresetProfile>,
    val note: String = ""
)

/**
 * 屏幕数据接口的**线上协议层**（纯函数，不碰 android.*，可单测）。
 *
 * - [buildHeaders]：自组请求头，**不带 Cookie、不带 `X-Install-Id`、不带 `Device-Info`**。
 *   现有 `TerminalApi.headers()` 会加安装标识，`AppInfoApi.customHeaders` 里还有一份设备信息，
 *   两个都不能用（契约 §0.3 禁止收集清单）。
 * - [parseUpload]：HTTP 恒 200，**按 body 的 `code` 判断**。
 * - [parsePresets]：本阶段固定 `available:false`，取不到 / 解析失败都只是「没有预设」。
 */
object DisplayWire {

    const val PATH_SAMPLE = "/display/sample"
    const val PATH_FEEDBACK = "/display/feedback"
    const val PATH_PRESETS = "/display/presets"

    const val CODE_OK = 0
    const val CODE_INVALID = 400
    const val CODE_TOO_LARGE = 413
    const val CODE_RATE_LIMITED = 429

    /** 上传结果。[retryable] 决定这条是留在队列里等退避重试，还是直接丢弃。 */
    data class UploadOutcome(
        val code: Int,
        val ok: Boolean,
        val duplicate: Boolean,
        val sampleId: String?,
        val message: String,
        val retryable: Boolean
    )

    /**
     * 自组请求头：一对「键, 值」平铺的列表（`NetWorkUtil` 的老约定）。
     *
     * 只有 `User-Agent` 与 `App-Info`（版本信息）。**刻意不加** `Cookie` / `X-Install-Id` /
     * `X-Mid` / `Device-Info`：前两个是长期标识，第三个是 UID，第四个带机型——机型由报文里的
     * `device` 段按用户开关决定，带不带都在正文里说清楚。
     */
    fun buildHeaders(userAgent: String, appInfoJson: String): ArrayList<String> = arrayListOf(
        "User-Agent", userAgent,
        "App-Info", appInfoJson
    )

    /** 解析上传响应。永不抛异常。 */
    fun parseUpload(body: String?): UploadOutcome {
        if (body.isNullOrBlank()) {
            return UploadOutcome(-1, false, false, null, "响应为空", true)
        }
        val root = try {
            JSONObject(body)
        } catch (e: Exception) {
            return UploadOutcome(-1, false, false, null, "响应不是合法 JSON", true)
        }
        val code = (root.opt("code") as? Number)?.toInt() ?: -1
        val msg = (root.opt("msg") as? String).orEmpty()
        val sampleId = (root.opt("sampleId") as? String)?.takeIf { it.isNotBlank() }
        val duplicate = root.opt("duplicate") == true
        return when (code) {
            // 幂等命中（duplicate=true）不算失败。
            CODE_OK -> UploadOutcome(CODE_OK, true, duplicate, sampleId, msg, false)
            // 字段 / 几何非法：重试多少次都一样，直接丢。
            CODE_INVALID -> UploadOutcome(code, false, false, null, msg.ifBlank { "字段或几何非法" }, false)
            // 体积超限：本地已经拦过 64 KiB，走到这说明服务端口径变了，重试也没用。
            CODE_TOO_LARGE -> UploadOutcome(code, false, false, null, msg.ifBlank { "体积超限" }, false)
            // 限流：等退避时间到了再试。
            CODE_RATE_LIMITED -> UploadOutcome(code, false, false, null, msg.ifBlank { "被限流" }, true)
            // 未知 code（含服务端没部署、返回了别的东西）：按可重试处理，别把用户的数据丢了。
            else -> UploadOutcome(code, false, false, null, msg.ifBlank { "未知错误（code=$code）" }, true)
        }
    }

    /**
     * 解析预设响应。**任何**异常形态（空、坏 JSON、`available:false`、`presets` 不是数组、
     * 元素缺字段）都只是「没有预设」，绝不抛异常——契约 §3 要求取不到预设不影响本地校准。
     */
    fun parsePresets(body: String?): PresetsResult {
        if (body.isNullOrBlank()) return PresetsResult(false, emptyList(), "响应为空")
        val root = try {
            JSONObject(body)
        } catch (e: Exception) {
            return PresetsResult(false, emptyList(), "响应不是合法 JSON")
        }
        val code = (root.opt("code") as? Number)?.toInt() ?: -1
        if (code != CODE_OK) return PresetsResult(false, emptyList(), "code=$code")
        if (root.opt("available") != true) return PresetsResult(false, emptyList(), "服务端未开放预设")
        val array = root.opt("presets") as? org.json.JSONArray
            ?: return PresetsResult(false, emptyList(), "presets 不是数组")
        val out = ArrayList<PresetProfile>()
        for (i in 0 until array.length()) {
            val item = array.opt(i) as? JSONObject ?: continue
            val shape = item.stringValue("shape") ?: continue
            if (shape !in DisplaySamplePayload.SHAPES) continue
            val bounds = item.objectValue("bounds")?.let { boxFrom(it) } ?: continue
            val radiiArray = item.arrayValue("radii") ?: continue
            if (radiiArray.length() != 4) continue
            val radii = ArrayList<Int>(4)
            var bad = false
            for (k in 0 until 4) {
                val radius = radiiArray.intAt(k)
                if (radius == null || radius < 0) {
                    bad = true
                    break
                }
                radii += radius
            }
            if (bad) continue
            out += PresetProfile(
                brand = item.stringValue("brand"),
                model = item.stringValue("model"),
                shape = shape,
                bounds = bounds,
                radii = radii,
                sdkInt = item.intValue("sdkInt")
            )
        }
        return PresetsResult(true, out)
    }
}
