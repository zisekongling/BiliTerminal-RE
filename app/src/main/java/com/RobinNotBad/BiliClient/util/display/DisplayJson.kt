package com.RobinNotBad.BiliClient.util.display

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

/**
 * 屏幕样本报文用到的**小工具**（纯函数，不碰 android.*，可单测）。
 *
 * 这里只放「读 JSON 的严格取值」与「四边盒子的读写」：
 * 契约（`docs/display-samples.md` §1.2 第 8 条）要求「数值一律有限（拒绝 NaN / Infinity / 字符串数字）、
 * 布尔必须是 JSON 布尔」，而 `org.json` 的 `optInt` / `optString` 会把字符串数字、布尔值都悄悄
 * 强转过去——用它做本地自校验等于没校验。所以下面这几个取值函数一律先判类型再取值。
 */

/** 四边盒子：系统栏 Insets、屏幕缺口、校准边界都用它（像素，四边非负）。 */
data class InsetsBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** 本地自校验结论：[ok] 为 false 时**不许上传**，[errors] 是给用户看的可读原因。 */
data class Validation(
    val ok: Boolean,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    /** 把错误拼成一句人话（弹窗与状态行用）。 */
    val reason: String get() = errors.joinToString("；")

    companion object {
        fun failed(message: String) = Validation(false, listOf(message), emptyList())
    }
}

/** 校验过程用的收集器：区分「拒绝」与「只标记异常」。 */
internal class Report {
    private val errors = ArrayList<String>()
    private val warnings = ArrayList<String>()

    fun err(message: String) {
        errors += message
    }

    fun warn(message: String) {
        warnings += message
    }

    fun build() = Validation(errors.isEmpty(), errors.toList(), warnings.toList())
}

/** 有限数值（拒绝缺失、null、字符串数字、NaN、Infinity）。 */
internal fun JSONObject.finiteNumber(key: String): Double? {
    val raw = opt(key) ?: return null
    if (raw === JSONObject.NULL) return null
    if (raw !is Number) return null
    val value = raw.toDouble()
    return if (value.isFinite()) value else null
}

/** 整数值（必须有限且没有小数部分）。 */
internal fun JSONObject.intValue(key: String): Int? {
    val value = finiteNumber(key) ?: return null
    if (value != floor(value)) return null
    if (value < Int.MIN_VALUE.toDouble() || value > Int.MAX_VALUE.toDouble()) return null
    return value.toInt()
}

/** 真布尔（字符串 "true" 不算）。 */
internal fun JSONObject.boolValue(key: String): Boolean? = opt(key) as? Boolean

/** 字符串（缺失与 JSON null 都返回 null，调用方自己区分「必填」与「可选」）。 */
internal fun JSONObject.stringValue(key: String): String? {
    val raw = opt(key) ?: return null
    if (raw === JSONObject.NULL) return null
    return raw as? String
}

internal fun JSONObject.objectValue(key: String): JSONObject? = opt(key) as? JSONObject

internal fun JSONObject.arrayValue(key: String): JSONArray? = opt(key) as? JSONArray

/** 数组第 [index] 项的整数值；不是有限整数返回 null。 */
internal fun JSONArray.intAt(index: Int): Int? {
    val raw = opt(index) ?: return null
    if (raw === JSONObject.NULL || raw !is Number) return null
    val value = raw.toDouble()
    if (!value.isFinite() || value != floor(value)) return null
    if (value < Int.MIN_VALUE.toDouble() || value > Int.MAX_VALUE.toDouble()) return null
    return value.toInt()
}

/** 读一个四边盒子；四边必须都是非负整数，否则 null。 */
internal fun boxFrom(o: JSONObject): InsetsBox? {
    val left = o.intValue("left") ?: return null
    val top = o.intValue("top") ?: return null
    val right = o.intValue("right") ?: return null
    val bottom = o.intValue("bottom") ?: return null
    if (left < 0 || top < 0 || right < 0 || bottom < 0) return null
    return InsetsBox(left, top, right, bottom)
}

internal fun boxJson(box: InsetsBox): JSONObject = JSONObject()
    .put("left", box.left)
    .put("top", box.top)
    .put("right", box.right)
    .put("bottom", box.bottom)

/** 字符串里有没有控制字符（契约 §0.6 要求去掉；本地自校验按「含控制字符即非法」处理）。 */
internal fun hasControlChars(text: String): Boolean {
    for (c in text) {
        val code = c.code
        if (code < 0x20 || code == 0x7F) return true
    }
    return false
}

/** 去掉控制字符（契约 §0.6）。 */
internal fun stripControlChars(raw: String?): String {
    if (raw.isNullOrEmpty()) return ""
    val sb = StringBuilder(raw.length)
    for (c in raw) {
        val code = c.code
        if (code >= 0x20 && code != 0x7F) sb.append(c)
    }
    return sb.toString()
}

/** 文本的 UTF-8 字节数（体积上限按字节算，契约 §0.5）。 */
internal fun utf8Size(text: String): Int = text.toByteArray(Charsets.UTF_8).size
