package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.TranslatePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * [IndexTranslateApi] 纯逻辑单测：正文提取、术语表解析、Prompt 构造、请求载荷、响应解析与 think 剥离。
 */
class IndexTranslateApiTest {

    @Test
    fun extractTranslatableText_stripsTopPrefixOnlyWhenIsTop() {
        assertEquals("hello", IndexTranslateApi.extractTranslatableText("[置顶] hello ", true))
        assertEquals("[置顶] hello", IndexTranslateApi.extractTranslatableText("[置顶] hello ", false))
        assertEquals("", IndexTranslateApi.extractTranslatableText(null, true))
        assertEquals("", IndexTranslateApi.extractTranslatableText("   ", false))
    }

    @Test
    fun parseGlossaryTerms_supportsJsonDelimitersAndFallback() {
        assertTrue(IndexTranslateApi.parseGlossaryTerms("  ").isEmpty())

        val jsonTerms = IndexTranslateApi.parseGlossaryTerms("""{"carbon fiber": "碳纤维", "crack": "裂缝"}""")
        assertEquals(setOf("carbon fiber→碳纤维", "crack→裂缝"), jsonTerms.toSet())
        assertEquals(2, jsonTerms.size)

        val sepTerms = IndexTranslateApi.parseGlossaryTerms("A:甲，B：乙\nC->丙, D→丁, E")
        assertEquals(listOf("A→甲", "B→乙", "C→丙", "D→丁", "E"), sepTerms)

        val badJsonTerms = IndexTranslateApi.parseGlossaryTerms("{a:b, c}")
        assertEquals(listOf("{a→b", "c}"), badJsonTerms)
    }

    @Test
    fun buildPrompt_withoutConstraints_handlesAutoAndExplicitSource() {
        val autoPrompt = IndexTranslateApi.buildPrompt("  Hello world  ", "zh", "auto")
        assertEquals(
            "请将以下文本翻译为中文，直接输出翻译结果，不要进行任何解释。\n\nHello world",
            autoPrompt
        )

        val jaPrompt = IndexTranslateApi.buildPrompt("こんにちは", "zh", "ja")
        assertEquals(
            "请将以下日语文本翻译为中文，直接输出翻译结果，不要进行任何解释。\n\nこんにちは",
            jaPrompt
        )
    }

    @Test
    fun buildPrompt_withConstraintsAndGlossary_formatsProperly() {
        val prompt = IndexTranslateApi.buildPrompt(
            text = "Test content",
            targetLang = "zh",
            sourceLang = "en",
            instruction = "1. 保持口语风格\n2. 【硬性要求】保留专有名词",
            glossary = "Bilibili:哔哩哔哩"
        )
        assertTrue(prompt.contains("请将以下英语文本翻译成中文，并且严格遵循所有约束要求。"))
        assertTrue(prompt.contains("1. 【硬性要求】专名/术语对照: Bilibili→哔哩哔哩"))
        assertTrue(prompt.contains("2. 【注意】保持口语风格"))
        assertTrue(prompt.contains("3. 【硬性要求】保留专有名词"))
        assertTrue(prompt.endsWith("只输出译文，不要有任何额外说明。"))
    }

    @Test
    fun buildPrompt_withJsonInstruction_usesJsonSuffix() {
        val prompt = IndexTranslateApi.buildPrompt(
            text = """{"greeting": "hello"}""",
            targetLang = "zh",
            instruction = "严格保留合法 JSON 语法格式"
        )
        assertTrue(prompt.endsWith("请以相同的 JSON 格式输出翻译结果，key 保持不变，value 为对应译文。只输出 JSON，不要有任何额外说明。"))
    }

    @Test
    fun buildPrompt_unknownTarget_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            IndexTranslateApi.buildPrompt("hello", "unknown_lang")
        }
    }

    @Test
    fun buildRequestPayload_matchesOpenAiChatSchema() {
        val cfg = TranslatePrefs.Config(
            engine = TranslatePrefs.ENGINE_INDEX,
            model = "Index-Translate-9B",
            sourceLang = "ja",
            targetLang = "zh",
            instruction = "",
            glossary = "",
            maxTokens = 2048,
            temperature = 0.3f
        )
        val payload = IndexTranslateApi.buildRequestPayload("おはよう", cfg)
        assertEquals("Index-Translate-9B", payload.getString("model"))
        assertEquals(2048, payload.getInt("max_tokens"))
        assertEquals(0.3, payload.getDouble("temperature"), 0.0001)
        assertFalse(payload.getBoolean("stream"))
        assertFalse(payload.getJSONObject("chat_template_kwargs").getBoolean("enable_thinking"))
        val msg = payload.getJSONArray("messages").getJSONObject(0)
        assertEquals("user", msg.getString("role"))
        assertTrue(msg.getString("content").contains("日语文本翻译为中文"))
    }

    @Test
    fun stripThink_removesThinkBlocks() {
        assertEquals("你好", IndexTranslateApi.stripThink("<think>思考过程</think>\n你好"))
        assertEquals("你好", IndexTranslateApi.stripThink("<think>你好"))
        assertEquals("你好", IndexTranslateApi.stripThink("  你好  "))
    }

    @Test
    fun parseResponse_handlesSuccessEmptyAndErrors() {
        val okJson = """{"choices":[{"message":{"role":"assistant","content":"<think>x</think>世界"}}]}"""
        assertEquals("世界", IndexTranslateApi.parseResponse(okJson))

        val emptyJson = """{"choices":[{"message":{"role":"assistant","content":"   "}}]}"""
        assertNull(IndexTranslateApi.parseResponse(emptyJson))

        val errObjJson = """{"error":{"message":"rate limit"}}"""
        val err1 = assertThrows(IOException::class.java) {
            IndexTranslateApi.parseResponse(errObjJson)
        }
        assertTrue(err1.message!!.contains("rate limit"))

        val errStrJson = """{"error":"bad request"}"""
        val err2 = assertThrows(IOException::class.java) {
            IndexTranslateApi.parseResponse(errStrJson)
        }
        assertTrue(err2.message!!.contains("bad request"))
    }
}
