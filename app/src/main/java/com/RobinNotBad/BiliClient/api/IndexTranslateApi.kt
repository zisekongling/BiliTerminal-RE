package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.TranslatePrefs
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * B 站 Index-Translate 文本翻译客户端（OpenAI 兼容 `/v1/chat/completions` 接口）。
 *
 * <p>免登录 HTTPS POST，支持模型选择、源/目标语言、指令约束、术语表、max_tokens 与 temperature。
 * 全部方法同步阻塞，调用方应放进 {@code CenterThreadPool.run { }} 中执行。
 */
object IndexTranslateApi {

    const val API_URL = "https://index-translate.bilibili.com/v1/chat/completions"
    const val USER_AGENT = "Index-Translate-Client/1.0"

    private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
    private val JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8")

    /**
     * 共享主客户端连接池与 Android 4.4 TLS 兼容配置，同时单独拉长读写超时以适应大模型生成耗时。
     */
    private val httpClient: OkHttpClient by lazy {
        NetWorkUtil.getOkHttpInstance().newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 从评论展示正文提取可发送给翻译模型的纯文本。
     *
     * <p>置顶评论在构造 [com.RobinNotBad.BiliClient.model.Reply] 时会在正文前拼上
     * [ReplyApi.TOP_TIP]（`[置顶]`）；仅当 {@code isTop == true} 时剥掉该前缀，
     * 避免把普通评论里用户自己打的 `[置顶]` 误删。
     */
    @JvmStatic
    fun extractTranslatableText(raw: CharSequence?, isTop: Boolean): String {
        if (raw == null) return ""
        var text = raw.toString()
        if (isTop && text.startsWith(ReplyApi.TOP_TIP)) {
            text = text.substring(ReplyApi.TOP_TIP.length)
        }
        return text.trim()
    }

    /**
     * 解析术语表输入，输出标准化的 `源词→目标词` 列表。
     *
     * <p>支持：
     * - 内联 JSON 对象：`{"term":"target"}`
     * - 逗号（全角/半角）或换行分隔，键值对分隔符支持 `->`、`→`、`:`、`：`
     */
    @JvmStatic
    fun parseGlossaryTerms(glossaryInput: String): List<String> {
        val trimmed = glossaryInput.trim()
        if (trimmed.isEmpty()) return emptyList()

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                val obj = JSONObject(trimmed)
                val terms = ArrayList<String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next().trim()
                    if (key.isEmpty()) continue
                    val value = obj.optString(key, "").trim()
                    terms.add("${key}→${value}")
                }
                return terms
            } catch (_: Exception) {
                // 非合法 JSON 时回退到按分隔符解析
            }
        }

        val normalized = trimmed
            .replace("\r\n", ",")
            .replace("\n", ",")
            .replace("，", ",")
        val pairs = ArrayList<String>()
        val separators = arrayOf("->", "→", ":", "：")
        for (rawItem in normalized.split(",")) {
            val item = rawItem.trim()
            if (item.isEmpty()) continue
            var matched = false
            for (sep in separators) {
                val idx = item.indexOf(sep)
                if (idx >= 0) {
                    val k = item.substring(0, idx).trim()
                    val v = item.substring(idx + sep.length).trim()
                    pairs.add("${k}→${v}")
                    matched = true
                    break
                }
            }
            if (!matched) {
                pairs.add(item)
            }
        }
        return pairs
    }

    /**
     * 按 Index-Translate 提示词模板拼装用户消息。
     *
     * @throws IllegalArgumentException [targetLang] 不在支持语种列表中
     */
    @JvmStatic
    @JvmOverloads
    fun buildPrompt(
        text: String,
        targetLang: String,
        sourceLang: String = TranslatePrefs.SOURCE_AUTO,
        instruction: String = "",
        glossary: String = "",
        genre: String = "文本"
    ): String {
        val tgtName = TranslatePrefs.LANG_NAME_MAP[targetLang.trim().lowercase(Locale.ROOT)]
            ?: throw IllegalArgumentException("unknown target language code: $targetLang")

        val trimmedSource = sourceLang.trim()
        val hasSource = trimmedSource.isNotEmpty() && !trimmedSource.equals(TranslatePrefs.SOURCE_AUTO, ignoreCase = true)
        val srcName = if (hasSource) {
            TranslatePrefs.LANG_NAME_MAP[trimmedSource.lowercase(Locale.ROOT)] ?: trimmedSource
        } else {
            ""
        }

        val constraints = ArrayList<String>()
        if (glossary.isNotBlank()) {
            val terms = parseGlossaryTerms(glossary)
            if (terms.isNotEmpty()) {
                constraints.add("【硬性要求】专名/术语对照: ${terms.joinToString("、")}")
            }
        }

        if (instruction.isNotBlank()) {
            for (rawLine in instruction.trim().lines()) {
                val line = rawLine.trim().trimStart { it.isDigit() || it == '.' || it == ' ' }
                if (line.isEmpty()) continue
                if (line.startsWith("【硬性要求】") || line.startsWith("【注意】") || line.startsWith("【软性要求】")) {
                    constraints.add(line)
                } else {
                    constraints.add("【注意】$line")
                }
            }
        }

        val stripped = text.trim()
        if (constraints.isNotEmpty()) {
            val headerSrc = if (srcName.isNotEmpty()) "$srcName$genre" else genre
            val header = "请将以下${headerSrc}翻译成${tgtName}，并且严格遵循所有约束要求。"
            val reqLines = constraints.mapIndexed { index, constraint -> "${index + 1}. $constraint" }

            val isJson = if (stripped.startsWith("{") && stripped.endsWith("}")) {
                try {
                    JSONObject(stripped)
                    true
                } catch (_: Exception) {
                    false
                }
            } else {
                false
            }

            val suffix = if (isJson && constraints.any { it.contains("json", ignoreCase = true) }) {
                "请以相同的 JSON 格式输出翻译结果，key 保持不变，value 为对应译文。只输出 JSON，不要有任何额外说明。"
            } else {
                "只输出译文，不要有任何额外说明。"
            }

            return "$header\n\n【源文】\n$stripped\n\n【约束要求】\n${reqLines.joinToString("\n")}\n\n$suffix"
        }

        return if (srcName.isNotEmpty()) {
            "请将以下${srcName}文本翻译为${tgtName}，直接输出翻译结果，不要进行任何解释。\n\n$stripped"
        } else {
            "请将以下文本翻译为${tgtName}，直接输出翻译结果，不要进行任何解释。\n\n$stripped"
        }
    }

    /** 构造 `/v1/chat/completions` 请求 JSON 载荷。 */
    @JvmStatic
    fun buildRequestPayload(text: String, config: TranslatePrefs.Config): JSONObject {
        val prompt = buildPrompt(
            text = text,
            targetLang = config.targetLang,
            sourceLang = config.sourceLang,
            instruction = config.instruction,
            glossary = config.glossary
        )
        val userMsg = JSONObject()
            .put("role", "user")
            .put("content", prompt)
        val messages = JSONArray().put(userMsg)
        val chatTemplateKwargs = JSONObject().put("enable_thinking", false)

        return JSONObject()
            .put("model", config.model)
            .put("messages", messages)
            .put("temperature", config.temperature.toString().toDouble())
            .put("max_tokens", config.maxTokens)
            .put("stream", false)
            .put("chat_template_kwargs", chatTemplateKwargs)
    }

    /** 剥除模型输出中可能残留的 `<think>...</think>` 思考块。 */
    @JvmStatic
    fun stripThink(text: String): String {
        val afterClose = if (text.contains("</think>")) {
            text.substringAfter("</think>")
        } else {
            text
        }
        return afterClose.trim().removePrefix("<think>").trim()
    }

    /**
     * 解析 `/v1/chat/completions` 响应体。
     *
     * @return 清洗后的译文；若模型返回空内容则返回 null
     * @throws IOException 服务端返回 `error` 字段或响应结构非预期 JSON
     */
    @JvmStatic
    @Throws(IOException::class)
    fun parseResponse(rawJson: String): String? {
        val root = try {
            JSONObject(rawJson)
        } catch (e: Exception) {
            throw IOException("解析翻译响应失败", e)
        }

        if (root.has("error") && !root.isNull("error")) {
            val errObj = root.optJSONObject("error")
            val errMsg = errObj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("error", "unknown error")
            throw IOException("Index-Translate 错误: $errMsg")
        }

        val choices = root.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val firstChoice = choices.optJSONObject(0) ?: return null
        val message = firstChoice.optJSONObject("message") ?: return null
        if (message.isNull("content")) return null
        val content = message.optString("content", "")
        val cleaned = stripThink(content)
        return cleaned.ifEmpty { null }
    }

    /**
     * 调用 Index-Translate 翻译文本（同步阻塞）。
     *
     * <p>使用不带登录态的 tag builder（仅保留账号代际标签，不附带 B 站 Cookie），
     * HTTP 非 2xx 或 JSON 错误抛 [IOException]；输入为空或译文为空时返回 null。
     */
    @JvmStatic
    @JvmOverloads
    @Throws(IOException::class)
    fun translate(text: String, config: TranslatePrefs.Config = TranslatePrefs.currentConfig()): String? {
        if (text.isBlank()) return null

        val payloadBytes = buildRequestPayload(text, config)
            .toString()
            .toByteArray(StandardCharsets.UTF_8)
        val requestBody = RequestBody.create(JSON_MEDIA_TYPE, payloadBytes)
        val request = NetWorkUtil.newTaggedRequestBuilder()
            .url(API_URL)
            .post(requestBody)
            .header("User-Agent", USER_AGENT)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyBytes = response.body()?.bytes() ?: ByteArray(0)
            if (bodyBytes.size > MAX_RESPONSE_BYTES) {
                throw IOException("翻译响应异常：body 长度 ${bodyBytes.size} 字节，超过预期上限")
            }
            val rawText = String(bodyBytes, StandardCharsets.UTF_8)
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code()}: $rawText")
            }
            return parseResponse(rawText)
        }
    }
}
