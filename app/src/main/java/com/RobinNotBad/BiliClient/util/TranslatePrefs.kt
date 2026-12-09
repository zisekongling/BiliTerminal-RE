package com.RobinNotBad.BiliClient.util

import java.util.Locale

/**
 * 评论区翻译配置与纯校验逻辑。
 *
 * <p>集中管理翻译开关、双引擎切换（Index-Translate / 旧 gRPC）、语种列表、模型列表、
 * 高级参数校验与默认值回退。<b>本文件禁止引用 Context 或 R.string</b>，保证可在纯 JVM 单测中运行。
 */
object TranslatePrefs {

    const val ENGINE_INDEX = "index"
    const val ENGINE_GRPC = "grpc"
    const val DEFAULT_ENGINE = ENGINE_INDEX

    const val DEFAULT_MODEL = "Index-Translate-35B-A3B"
    val MODELS: List<String> = listOf(
        "Index-Translate-35B-A3B",
        "Index-Translate-9B",
        "Index-Translate-2B"
    )

    const val SOURCE_AUTO = "auto"
    const val DEFAULT_TARGET_LANG = "zh"
    const val DEFAULT_REPLY_TRANSLATE_ENABLED = true

    const val DEFAULT_MAX_TOKENS = 4096
    const val MIN_MAX_TOKENS = 1
    const val MAX_MAX_TOKENS = 32768

    const val DEFAULT_TEMPERATURE = 0.0f
    const val MIN_TEMPERATURE = 0.0f
    const val MAX_TEMPERATURE = 2.0f

    /** 可选语言条目（代码与中文名对照）。 */
    data class LangOption(val code: String, val name: String)

    /** 全部 32 种支持语言：常用语言（中英日韩）置顶以便手表列表快速选择，其余保持完整支持。 */
    val LANGUAGES: List<LangOption> = listOf(
        LangOption("zh", "中文"),
        LangOption("en", "英语"),
        LangOption("ja", "日语"),
        LangOption("ko", "韩语"),
        LangOption("de", "德语"),
        LangOption("fr", "法语"),
        LangOption("es", "西班牙语"),
        LangOption("pt", "葡萄牙语"),
        LangOption("ru", "俄语"),
        LangOption("ar", "阿拉伯语"),
        LangOption("it", "意大利语"),
        LangOption("nl", "荷兰语"),
        LangOption("pl", "波兰语"),
        LangOption("ro", "罗马尼亚语"),
        LangOption("sv", "瑞典语"),
        LangOption("tr", "土耳其语"),
        LangOption("hi", "印地语"),
        LangOption("vi", "越南语"),
        LangOption("th", "泰语"),
        LangOption("id", "印尼语"),
        LangOption("ms", "马来语"),
        LangOption("fil", "菲律宾语"),
        LangOption("ukr_cyrl", "乌克兰语"),
        LangOption("fas_arab", "波斯语"),
        LangOption("ces_latn", "捷克语"),
        LangOption("ell_grek", "希腊语"),
        LangOption("dan_latn", "丹麦语"),
        LangOption("hun_latn", "匈牙利语"),
        LangOption("fin_latn", "芬兰语"),
        LangOption("nob_latn", "书面挪威语"),
        LangOption("slk_latn", "斯洛伐克语"),
        LangOption("bul_cyrl", "保加利亚语")
    )

    /** 语言代码（小写）到中文展示名的映射表。 */
    val LANG_NAME_MAP: Map<String, String> = LANGUAGES.associate { it.code.lowercase(Locale.ROOT) to it.name }

    private val GRPC_SCRIPT_CODE_MAP: Map<String, String> = mapOf(
        "ukr_cyrl" to "uk",
        "fas_arab" to "fa",
        "ces_latn" to "cs",
        "ell_grek" to "el",
        "dan_latn" to "da",
        "hun_latn" to "hu",
        "fin_latn" to "fi",
        "nob_latn" to "nb",
        "slk_latn" to "sk",
        "bul_cyrl" to "bg"
    )

    /** 一次翻译调用所需的完整配置快照。 */
    data class Config(
        val engine: String,
        val model: String,
        val sourceLang: String,
        val targetLang: String,
        val instruction: String,
        val glossary: String,
        val maxTokens: Int,
        val temperature: Float
    )

    /** 是否在评论操作行显示翻译按钮（默认开启）。 */
    fun isReplyTranslateEnabled(): Boolean {
        return SharedPreferencesUtil.getBoolean(
            SettingsKeys.REPLY_TRANSLATE_ENABLE,
            DEFAULT_REPLY_TRANSLATE_ENABLED
        )
    }

    /** 当前选择的翻译引擎，非法值回退默认 [DEFAULT_ENGINE]。 */
    fun engine(): String {
        val raw = SharedPreferencesUtil.getString(SettingsKeys.TRANSLATE_ENGINE, DEFAULT_ENGINE)
        return when (raw) {
            ENGINE_INDEX, ENGINE_GRPC -> raw
            else -> DEFAULT_ENGINE
        }
    }

    /** 当前选择的模型，不在候选列表中时回退 [DEFAULT_MODEL]。 */
    fun model(): String {
        val raw = SharedPreferencesUtil.getString(SettingsKeys.TRANSLATE_MODEL, DEFAULT_MODEL)
        return if (raw in MODELS) raw else DEFAULT_MODEL
    }

    /** 当前源语言代码（`"auto"` 或受支持语言码），非法值回退 [SOURCE_AUTO]。 */
    fun sourceLang(): String {
        val raw = SharedPreferencesUtil.getString(SettingsKeys.TRANSLATE_SOURCE_LANG, SOURCE_AUTO)
            ?.trim()
            ?.lowercase(Locale.ROOT)
        if (raw.isNullOrEmpty() || raw == SOURCE_AUTO) return SOURCE_AUTO
        return if (LANG_NAME_MAP.containsKey(raw)) raw else SOURCE_AUTO
    }

    /** 当前目标语言代码，不在受支持列表中时回退 [DEFAULT_TARGET_LANG]。 */
    fun targetLang(): String {
        val raw = SharedPreferencesUtil.getString(SettingsKeys.TRANSLATE_TARGET_LANG, DEFAULT_TARGET_LANG)
            ?.trim()
            ?.lowercase(Locale.ROOT)
        return if (!raw.isNullOrEmpty() && LANG_NAME_MAP.containsKey(raw)) raw else DEFAULT_TARGET_LANG
    }

    /** 自定义指令约束文本。 */
    fun instruction(): String {
        return SharedPreferencesUtil.getString(SettingsKeys.TRANSLATE_INSTRUCTION, "") ?: ""
    }

    /** 自定义术语表文本。 */
    fun glossary(): String {
        return SharedPreferencesUtil.getString(SettingsKeys.TRANSLATE_GLOSSARY, "") ?: ""
    }

    /** 当前 `max_tokens`：非正数回退 [DEFAULT_MAX_TOKENS]，超过上限钳制到 [MAX_MAX_TOKENS]。 */
    fun maxTokens(): Int {
        val raw = SharedPreferencesUtil.getInt(SettingsKeys.TRANSLATE_MAX_TOKENS, DEFAULT_MAX_TOKENS)
        if (raw < MIN_MAX_TOKENS) return DEFAULT_MAX_TOKENS
        return raw.coerceAtMost(MAX_MAX_TOKENS)
    }

    /** 当前 `temperature`：非有限值回退 [DEFAULT_TEMPERATURE]，其余钳制在 `0.0..2.0`。 */
    fun temperature(): Float {
        val raw = SharedPreferencesUtil.getFloat(SettingsKeys.TRANSLATE_TEMPERATURE, DEFAULT_TEMPERATURE)
        if (!raw.isFinite()) return DEFAULT_TEMPERATURE
        return raw.coerceIn(MIN_TEMPERATURE, MAX_TEMPERATURE)
    }

    /** 读取完整配置快照。 */
    fun currentConfig(): Config = Config(
        engine = engine(),
        model = model(),
        sourceLang = sourceLang(),
        targetLang = targetLang(),
        instruction = instruction(),
        glossary = glossary(),
        maxTokens = maxTokens(),
        temperature = temperature()
    )

    /** 校验设置页输入的 `max_tokens` 字符串；合法（1..32768）返回整数，否则返回 null。 */
    fun normalizeMaxTokens(raw: String): Int? {
        val parsed = raw.trim().toIntOrNull() ?: return null
        return if (parsed in MIN_MAX_TOKENS..MAX_MAX_TOKENS) parsed else null
    }

    /** 校验设置页输入的 `temperature` 字符串；合法（0.0..2.0 有限浮点）返回浮点数，否则返回 null。 */
    fun normalizeTemperature(raw: String): Float? {
        val parsed = raw.trim().toFloatOrNull() ?: return null
        if (!parsed.isFinite()) return null
        return if (parsed in MIN_TEMPERATURE..MAX_TEMPERATURE) parsed else null
    }

    /**
     * 将目标语言代码转换为 gRPC `ReplyTranslateApi.buildLocaleHeader` 使用的 [Locale]。
     *
     * <p>带脚本后缀的代码（如 `ukr_cyrl`）映射为对应 ISO 639-1 语言码；非法或空值回退简体中文。
     */
    fun toGrpcLocale(targetCode: String): Locale {
        val normalized = targetCode.trim().lowercase(Locale.ROOT)
        if (!LANG_NAME_MAP.containsKey(normalized)) {
            return Locale.SIMPLIFIED_CHINESE
        }
        val mapped = GRPC_SCRIPT_CODE_MAP[normalized] ?: normalized
        val locale = Locale.forLanguageTag(mapped)
        return if (locale.language.isEmpty()) Locale.SIMPLIFIED_CHINESE else locale
    }

    /** 将翻译参数重置为默认值（不改动评论区翻译总开关）。 */
    fun resetToDefaults() {
        if (SharedPreferencesUtil.sharedPreferences == null) return
        SharedPreferencesUtil.edit { editor ->
            editor.remove(SettingsKeys.TRANSLATE_ENGINE)
            editor.remove(SettingsKeys.TRANSLATE_MODEL)
            editor.remove(SettingsKeys.TRANSLATE_SOURCE_LANG)
            editor.remove(SettingsKeys.TRANSLATE_TARGET_LANG)
            editor.remove(SettingsKeys.TRANSLATE_INSTRUCTION)
            editor.remove(SettingsKeys.TRANSLATE_GLOSSARY)
            editor.remove(SettingsKeys.TRANSLATE_MAX_TOKENS)
            editor.remove(SettingsKeys.TRANSLATE_TEMPERATURE)
        }
    }
}
